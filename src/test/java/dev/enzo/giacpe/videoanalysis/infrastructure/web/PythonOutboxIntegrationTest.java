package dev.enzo.giacpe.videoanalysis.infrastructure.web;

import dev.enzo.giacpe.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperties;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@EnabledIfSystemProperties({
        @EnabledIfSystemProperty(named = "giacpe.python.test.path", matches = ".+"),
        @EnabledIfSystemProperty(named = "giacpe.python.test.cwd", matches = ".+")
})
class PythonOutboxIntegrationTest {
    private static final UUID CAMERA = UUID.randomUUID();
    private static final String TOKEN = "A".repeat(43);
    @Autowired private JdbcClient jdbc;
    @LocalServerPort private int port;
    @TempDir Path temp;

    @DynamicPropertySource
    static void credentials(DynamicPropertyRegistry registry) {
        registry.add("giacpe.detection-ingestion.camera-token-hashes." + CAMERA, () -> {
            try {
                return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                        .digest(TOKEN.getBytes(StandardCharsets.US_ASCII)));
            } catch (Exception error) { throw new IllegalStateException(error); }
        });
    }

    @Test
    void lostAcknowledgementIsReplayedAndJobCompletedOnce() throws Exception {
        UUID job = UUID.randomUUID();
        UUID event = UUID.randomUUID();
        UUID unassociated = UUID.randomUUID();
        jdbc.sql("INSERT INTO cameras (id, technical_reference, status) VALUES (:id, 'outbox-test', 'ACTIVE') ON CONFLICT (id) DO NOTHING")
                .param("id", CAMERA).update();
        jdbc.sql("""
                INSERT INTO video_analysis.jobs (id, video_id, camera_id, file_name, media_type, size_bytes,
                    content, download_token_hash, status)
                VALUES (:id, :video, :camera, 'sample.mp4', 'video/mp4', 1, :content, :token, 'RUNNING')
                """).param("id", job).param("video", UUID.randomUUID()).param("camera", CAMERA)
                .param("content", new byte[]{1}).param("token", new byte[]{1}).update();

        String script = """
                import os
                import base64
                from datetime import datetime, timezone
                from pathlib import Path
                from uuid import UUID, uuid4
                from giacpe_ai.outbox import PendingEventStore
                from giacpe_ai.infrastructure import SpringHttpGateway
                job, camera = UUID(os.environ['TEST_JOB']), UUID(os.environ['TEST_CAMERA'])
                capture = {'failure': 'GENERATION_FAILED'}
                if os.environ.get('TEST_VIDEO'):
                    from giacpe_ai.adapters.video_evidence import initial_capture
                    capture = initial_capture(Path(os.environ['TEST_VIDEO']), 10.0)
                    assert capture.get('mediaType') == 'image/jpeg', capture
                event = {'eventId': os.environ['TEST_EVENT'], 'situationId': str(uuid4()), 'kind': 'INICIO',
                         'sequence': 1, 'cameraId': str(camera), 'detectionType': 'GUN',
                         'detectedAt': datetime.now(timezone.utc).isoformat().replace('+00:00','Z'),
                         'initialCapture': capture}
                store = PendingEventStore(Path(os.environ['TEST_DB']))
                clip = {'_evidence': {'eventId': event['eventId'], 'kind': 'SELECTED_CLIP', 'mediaType': 'video/mp4',
                                     'contentBase64': base64.b64encode(Path(os.environ['TEST_CLIP']).read_bytes()).decode('ascii')}}
                loose = {'_unassociated': {'jobId': str(job), 'evidenceId': os.environ['TEST_UNASSOCIATED'],
                    'kind':'INITIAL_CAPTURE', 'mediaType':'image/jpeg', 'observation':None,
                    'contentBase64':base64.b64encode(b'unassociated bytes').decode('ascii')}}
                store.enqueue(job, camera, [event, clip, loose], {'status': 'ALERT_SENT'})
                class LostResponse(SpringHttpGateway):
                    def send_detection_event(self, payload):
                        super().send_detection_event(payload)
                        raise TimeoutError('simulated lost response')
                try:
                    store.deliver(job, LostResponse(os.environ['TEST_BASE'], os.environ['TEST_TOKEN']))
                    raise AssertionError('expected lost response')
                except TimeoutError:
                    pass
                store = PendingEventStore(Path(os.environ['TEST_DB']))
                class LostCompletion(SpringHttpGateway):
                    def complete_delivery(self, job_id, result):
                        super().complete_delivery(job_id, result)
                        raise TimeoutError('simulated lost completion response')
                try:
                    store.deliver(job, LostCompletion(os.environ['TEST_BASE'], os.environ['TEST_TOKEN']))
                    raise AssertionError('expected lost completion response')
                except TimeoutError:
                    pass
                store = PendingEventStore(Path(os.environ['TEST_DB']))
                store.deliver(job, SpringHttpGateway(os.environ['TEST_BASE'], os.environ['TEST_TOKEN']))
                assert not store.pending()
                """;
        var processBuilder = new ProcessBuilder(System.getProperty("giacpe.python.test.path"), "-B", "-c", script)
                .directory(Path.of(System.getProperty("giacpe.python.test.cwd")).toFile())
                .redirectErrorStream(true);
        processBuilder.environment().put("TEST_JOB", job.toString());
        processBuilder.environment().put("TEST_CAMERA", CAMERA.toString());
        processBuilder.environment().put("TEST_EVENT", event.toString());
        processBuilder.environment().put("TEST_UNASSOCIATED", unassociated.toString());
        processBuilder.environment().put("TEST_TOKEN", TOKEN);
        processBuilder.environment().put("TEST_DB", temp.resolve("pending.sqlite3").toString());
        processBuilder.environment().put("TEST_BASE", "http://127.0.0.1:" + port);
        processBuilder.environment().put("TEST_CLIP", Path.of("src/test/resources/evidence/selected-clip.mp4").toAbsolutePath().toString());
        String video = System.getProperty("giacpe.video.test.path");
        if (video != null) processBuilder.environment().put("TEST_VIDEO", video);
        var process = processBuilder.start();
        assertTrue(process.waitFor(45, TimeUnit.SECONDS), "Python test timed out");
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, process.exitValue(), output);
        assertEquals(1, jdbc.sql("SELECT count(*) FROM detection_events WHERE event_id=:id")
                .param("id", event).query(Integer.class).single());
        assertEquals("SUCCEEDED", jdbc.sql("SELECT status FROM video_analysis.jobs WHERE id=:id")
                .param("id", job).query(String.class).single());
        assertEquals(1, jdbc.sql("SELECT count(*) FROM detection_evidence WHERE event_id=:id AND evidence_type='SELECTED_CLIP' AND failure IS NULL")
                .param("id", event).query(Integer.class).single());
        assertArrayEquals("unassociated bytes".getBytes(StandardCharsets.UTF_8), jdbc.sql("""
                SELECT content FROM evidence_media.unassociated_video_evidence WHERE id=:id AND job_id=:job
                """).param("id", unassociated).param("job", job).query(byte[].class).single());
        if (video != null) {
            assertEquals(1, jdbc.sql("SELECT count(*) FROM detection_evidence WHERE event_id=:id AND media_type='image/jpeg' AND failure IS NULL")
                    .param("id", event).query(Integer.class).single());
        }
    }

    @Test
    void acceptedJobSurvivesProcessExitBeforeEventsAreCreated() throws Exception {
        UUID job = UUID.randomUUID();
        String oldToken = "old-private-video-token";
        jdbc.sql("INSERT INTO cameras (id, technical_reference, status) VALUES (:id, 'outbox-test', 'ACTIVE') ON CONFLICT (id) DO NOTHING")
                .param("id", CAMERA).update();
        int previousEvents = jdbc.sql("SELECT count(*) FROM detection_events WHERE camera_id=:id")
                .param("id", CAMERA).query(Integer.class).single();
        jdbc.sql("""
                INSERT INTO video_analysis.jobs (id, video_id, camera_id, file_name, media_type, size_bytes,
                    content, download_token_hash, status)
                VALUES (:id, :video, :camera, 'sample.mp4', 'video/mp4', 1, :content, :token, 'RUNNING')
                """).param("id", job).param("video", UUID.randomUUID()).param("camera", CAMERA)
                .param("content", new byte[]{1}).param("token", MessageDigest.getInstance("SHA-256")
                        .digest(oldToken.getBytes(StandardCharsets.US_ASCII))).update();
        String save = """
                import os
                from pathlib import Path
                from uuid import uuid4
                from giacpe_ai.outbox import PendingEventStore
                payload={'schemaVersion':'1','jobId':os.environ['TEST_JOB'],'cameraId':os.environ['TEST_CAMERA'],
                    'videoId':str(uuid4()), 'videoDownloadUrl':os.environ['TEST_BASE']+'/api/video-analysis/jobs/'+os.environ['TEST_JOB']+'/video',
                    'videoToken':os.environ['TEST_OLD_TOKEN']}
                PendingEventStore(Path(os.environ['TEST_DB'])).remember_job(payload)
                assert os.environ['TEST_OLD_TOKEN'].encode() not in Path(os.environ['TEST_DB']).read_bytes()
                """;
        String resume = """
                import os, time
                from pathlib import Path
                from giacpe_ai.domain import ModelResult, Signal
                import giacpe_ai.worker as worker
                from giacpe_ai.outbox import PendingEventStore
                from giacpe_ai.http import JobRunner
                class Detector:
                    model_id='fake-detector'
                    def analyze(self, path, job):
                        assert path.read_bytes() == bytes([1])
                        return ModelResult(self.model_id, signals=(Signal('GUN', .9, self.model_id),))
                worker.configured_analyzers=lambda: [Detector()]
                store=PendingEventStore(Path(os.environ['TEST_DB']))
                JobRunner(store).recover_once()
                deadline=time.monotonic()+15
                while store.accepted_jobs() and time.monotonic()<deadline:
                    time.sleep(.05)
                assert not store.accepted_jobs()
                assert not store.pending()
                """;
        for (String script : new String[]{save, resume}) {
            var builder = new ProcessBuilder(System.getProperty("giacpe.python.test.path"), "-B", "-c", script)
                    .directory(Path.of(System.getProperty("giacpe.python.test.cwd")).toFile())
                    .redirectErrorStream(true);
            builder.environment().put("TEST_JOB", job.toString());
            builder.environment().put("TEST_CAMERA", CAMERA.toString());
            builder.environment().put("TEST_OLD_TOKEN", oldToken);
            builder.environment().put("TEST_DB", temp.resolve("recovery.sqlite3").toString());
            builder.environment().put("TEST_BASE", "http://127.0.0.1:" + port);
            builder.environment().put("SPRING_BASE_URL", "http://127.0.0.1:" + port);
            builder.environment().put("SPRING_CAMERA_TOKEN", TOKEN);
            builder.environment().put("GIACPE_PENDING_DB", temp.resolve("recovery.sqlite3").toString());
            var process = builder.start();
            assertTrue(process.waitFor(45, TimeUnit.SECONDS), "Python recovery test timed out");
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(0, process.exitValue(), output);
        }
        assertEquals("SUCCEEDED", jdbc.sql("SELECT status FROM video_analysis.jobs WHERE id=:id")
                .param("id", job).query(String.class).single());
        assertEquals(previousEvents + 1, jdbc.sql("SELECT count(*) FROM detection_events WHERE camera_id=:id")
                .param("id", CAMERA).query(Integer.class).single());
    }
}
