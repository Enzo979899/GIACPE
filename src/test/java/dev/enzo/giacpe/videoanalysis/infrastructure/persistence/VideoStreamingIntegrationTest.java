package dev.enzo.giacpe.videoanalysis.infrastructure.persistence;

import dev.enzo.giacpe.TestcontainersConfiguration;
import dev.enzo.giacpe.identity.domain.model.ActivationStatus;
import dev.enzo.giacpe.identity.domain.model.User;
import dev.enzo.giacpe.identity.domain.model.UserRole;
import dev.enzo.giacpe.identity.domain.repository.UserRepository;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.json.JsonMapper;
import java.time.Instant;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import dev.enzo.giacpe.videoanalysis.domain.model.AnalysisJob;
import dev.enzo.giacpe.videoanalysis.application.VideoAnalysisService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.UUID;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
class VideoStreamingIntegrationTest {
    @Autowired private PostgresAnalysisJobRepository repository;
    @Autowired private VideoAnalysisService service;
    @Autowired private JdbcClient jdbc;
    @Autowired private MockMvc mvc;

    @Autowired private UserRepository users;
    @Autowired private UserDetailsService principals;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void playbackAndVisualDetectionsRespectSessionAndJobToken() throws Exception {
        UUID cameraId = UUID.randomUUID();
        jdbc.sql("INSERT INTO cameras (id, technical_reference, status) VALUES (:id, 'visual-test', 'ACTIVE')")
                .param("id", cameraId).update();
        String token = "visual-token";
        byte[] content = "sample-video-content".getBytes(StandardCharsets.UTF_8);
        var job = new AnalysisJob(UUID.randomUUID(), UUID.randomUUID(), cameraId, "sample.mp4", "video/mp4",
                content.length, null, AnalysisJob.Status.QUEUED, null, null, null, null);
        repository.save(job, new ByteArrayInputStream(content),
                MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII)));
        try {
        var manager = viewer(UserRole.MANAGER);
        String base = "/api/video-analysis/jobs/" + job.id();
        mvc.perform(get(base + "/playback")).andExpect(status().isUnauthorized());
        mvc.perform(get(base + "/playback").with(viewer(UserRole.FIELD_OFFICER)))
                .andExpect(status().isForbidden());
        mvc.perform(get(base + "/detections").with(manager)).andExpect(status().isOk())
                .andExpect(content().json("[]"));
        mvc.perform(get(base + "/detections/status").with(manager)).andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false));
        String batch = "[{\"second\":0.1,\"type\":\"GUN\",\"model\":\"yolo11m\",\"confidence\":0.8,\"box\":[0.1,0.2,0.3,0.4]}]";
        mvc.perform(put(base + "/detections/0").header("Authorization", "Bearer bad")
                .contentType("application/json").content(batch)).andExpect(status().isForbidden());
        mvc.perform(put(base + "/detections/1").header("Authorization", "Bearer " + token)
                .contentType("application/json").content(batch.replace("0.1,0.2,0.3,0.4", "0.9,0.2,0.3,0.4")))
                .andExpect(status().isBadRequest());
        mvc.perform(put(base + "/detections/0").header("Authorization", "Bearer " + token)
                .contentType("application/json").content(batch)).andExpect(status().isNoContent());
        mvc.perform(put(base + "/detections/0").header("Authorization", "Bearer " + token)
                .contentType("application/json").content(batch)).andExpect(status().isNoContent());
        mvc.perform(get(base + "/detections").with(manager)).andExpect(status().isOk())
                .andExpect(content().json(batch));
        mvc.perform(get(base + "/detections?fromMs=200&toMs=400").with(manager))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(get(base + "/events")).andExpect(status().isUnauthorized());
        mvc.perform(get(base + "/events").with(viewer(UserRole.FIELD_OFFICER)))
                .andExpect(status().isForbidden());
        repository.markDispatched(job.id());
        assertTrue(repository.markStatus(job.id(),
                MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII)),
                AnalysisJob.Status.RUNNING, null, null));
        String progress = "{\"sequence\":0,\"model\":\"yolo11m\",\"phase\":\"RUNNING\",\"processedSecond\":1.0}";
        mvc.perform(put(base + "/progress").header("Authorization", "Bearer bad")
                .contentType("application/json").content(progress)).andExpect(status().isForbidden());
        mvc.perform(put(base + "/progress").header("Authorization", "Bearer " + token)
                .contentType("application/json").content(progress)).andExpect(status().isNoContent());
        mvc.perform(put(base + "/progress").header("Authorization", "Bearer " + token)
                .contentType("application/json").content(progress)).andExpect(status().isNoContent());
        mvc.perform(put(base + "/progress").header("Authorization", "Bearer " + token)
                .contentType("application/json").content(progress.replace("1.0", "2.0")))
                .andExpect(status().isConflict());
        assertEquals(1, jdbc.sql("SELECT count(*) FROM video_analysis.visual_progress_events WHERE job_id = :id")
                .param("id", job.id()).query(Integer.class).single());
        var pending = mvc.perform(get(base + "/playback").with(manager).header("Range", "bytes=7-11"))
                .andExpect(request().asyncStarted()).andReturn();
        mvc.perform(asyncDispatch(pending)).andExpect(status().isPartialContent())
                .andExpect(header().string("Content-Range", "bytes 7-11/" + content.length))
                .andExpect(content().bytes(java.util.Arrays.copyOfRange(content, 7, 12)));
        assertTrue(repository.completeForCamera(job.id(), cameraId, "{}"));
        mvc.perform(get(base + "/detections/status").with(manager)).andExpect(status().isOk())
                .andExpect(jsonPath("$.complete").value(true));
        var stream = mvc.perform(get(base + "/events").with(manager))
                .andExpect(request().asyncStarted()).andReturn();
        String streamed = mvc.perform(asyncDispatch(stream)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(streamed.contains("event:progress"));
        assertTrue(streamed.contains("event:complete"));
        long eventId = jdbc.sql("SELECT id FROM video_analysis.visual_progress_events WHERE job_id = :id")
                .param("id", job.id()).query(Long.class).single();
        var replay = mvc.perform(get(base + "/events").with(manager)
                .header("Last-Event-ID", Long.toString(eventId)))
                .andExpect(request().asyncStarted()).andReturn();
        String resumed = mvc.perform(asyncDispatch(replay)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertFalse(resumed.contains("event:progress"));
        assertTrue(resumed.contains("event:complete"));
        } finally {
            jdbc.sql("DELETE FROM video_analysis.jobs WHERE id = :id").param("id", job.id()).update();
            jdbc.sql("DELETE FROM cameras WHERE id = :id").param("id", cameraId).update();
        }
    }

    private RequestPostProcessor viewer(UserRole role) {
        UUID id = UUID.randomUUID();
        String email = id + "@example.com";
        Instant now = Instant.now();
        users.save(new User(id, "Viewer", email, "unused", role, ActivationStatus.ACTIVATED, true, now, now));
        return user(principals.loadUserByUsername(email));
    }

    @Test
    void jobInboxMatchesDetailAsProcessingAdvances() throws Exception {
        var manager = viewer(UserRole.MANAGER);
        String path = "/api/video-analysis/jobs";
        UUID cameraId = UUID.randomUUID();
        jdbc.sql("INSERT INTO cameras (id, technical_reference, status) VALUES (:id, 'inbox-test', 'ACTIVE')")
                .param("id", cameraId).update();
        var job = new AnalysisJob(UUID.randomUUID(), UUID.randomUUID(), cameraId, "sample.mp4", "video/mp4",
                1, null, AnalysisJob.Status.QUEUED, null, null, null, null);
        byte[] token = {1};
        repository.save(job, new ByteArrayInputStream(new byte[]{1}), token);
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).with(viewer(UserRole.FIELD_OFFICER))).andExpect(status().isForbidden());
        mvc.perform(multipart(path).file("video", new byte[]{1}).param("cameraId", cameraId.toString())
                .with(csrf()).with(manager)).andExpect(status().isForbidden());
        String result = "{\"alertDecision\":\"PENDING_HUMAN_REVIEW\"}";
        for (var state : java.util.List.of("QUEUED", "DISPATCHED", "RUNNING", "SUCCEEDED")) {
            switch (state) {
                case "DISPATCHED" -> repository.markDispatched(job.id());
                case "RUNNING" -> assertTrue(repository.markStatus(job.id(), token, AnalysisJob.Status.RUNNING, null, null));
                case "SUCCEEDED" -> assertTrue(repository.completeForCamera(job.id(), cameraId, result));
            }
            var json = new JsonMapper();
            var detail = json.readTree(mvc.perform(get(path + "/{id}", job.id()).with(manager))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            var listed = json.readTree(mvc.perform(get(path).with(manager))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            assertEquals(detail, listed.get(0));
            assertEquals(state, detail.get("status").asString());
            assertEquals(job.id().toString(), detail.get("id").asString());
            assertEquals(job.videoId().toString(), detail.get("videoId").asString());
            assertEquals(cameraId.toString(), detail.get("cameraId").asString());
            assertEquals("sample.mp4", detail.get("fileName").asString());
            assertTrue(detail.get("error").isNull());
            assertFalse(Instant.parse(detail.get("updatedAt").asString())
                    .isBefore(Instant.parse(detail.get("createdAt").asString())));
            if ("SUCCEEDED".equals(state)) assertEquals(json.readTree(result), json.readTree(detail.get("result").asString()));
            else assertTrue(detail.get("result").isNull());
        }
    }

    @Test
    void storesAndStreamsMultipleChunksAndRejectsWrongToken() throws Exception {
        UUID cameraId = UUID.randomUUID();
        jdbc.sql("INSERT INTO cameras (id, technical_reference, status) VALUES (:id, 'stream-test', 'ACTIVE')")
                .param("id", cameraId).update();
        byte[] content = new byte[2 * 1024 * 1024 + 37];
        for (int i = 0; i < content.length; i++) content[i] = (byte) (i % 251);
        byte[] token = new byte[]{1, 2, 3};
        var job = new AnalysisJob(UUID.randomUUID(), UUID.randomUUID(), cameraId, "sample.mp4", "video/mp4",
                content.length, null, AnalysisJob.Status.QUEUED, null, null, null, null);
        repository.save(job, new ByteArrayInputStream(content), token);
        var output = new ByteArrayOutputStream();
        assertTrue(repository.streamContent(job.id(), token, output));
        assertArrayEquals(content, output.toByteArray());
        assertFalse(repository.streamContent(job.id(), new byte[]{9}, new ByteArrayOutputStream()));
        assertTrue(repository.markStatus(job.id(), token, AnalysisJob.Status.RUNNING, null, null));
        assertFalse(repository.markStatus(job.id(), token, AnalysisJob.Status.RUNNING, null, null));
        repository.markDispatchFailed(job.id(), "late response");
        assertEquals(AnalysisJob.Status.RUNNING, repository.findById(job.id()).orElseThrow().status());
        assertFalse(repository.completeForCamera(job.id(), UUID.randomUUID(), "{\"ok\":true}"));
        assertTrue(repository.completeForCamera(job.id(), cameraId, "{\"ok\":true}"));
        assertTrue(repository.completeForCamera(job.id(), cameraId, "{\"ok\":true}"));
        assertFalse(repository.completeForCamera(job.id(), cameraId, "{\"ok\":false}"));
        assertFalse(repository.markStatus(job.id(), token, AnalysisJob.Status.FAILED, null, "late error"));
    }

    @Test
    void dispatchFailureRecoveryRotatesTokenAndInvalidatesPreviousToken() throws Exception {
        UUID cameraId = UUID.randomUUID();
        jdbc.sql("INSERT INTO cameras (id, technical_reference, status) VALUES (:id, 'recovery-test', 'ACTIVE')")
                .param("id", cameraId).update();
        String oldToken = "old-video-token";
        byte[] oldHash = MessageDigest.getInstance("SHA-256")
                .digest(oldToken.getBytes(StandardCharsets.US_ASCII));
        var job = new AnalysisJob(UUID.randomUUID(), UUID.randomUUID(), cameraId, "sample.mp4", "video/mp4",
                1, null, AnalysisJob.Status.QUEUED, null, null, null, null);
        repository.save(job, new ByteArrayInputStream(new byte[]{1}), oldHash);
        repository.markDispatchFailed(job.id(), "response lost");
        assertEquals(AnalysisJob.Status.FAILED, repository.findById(job.id()).orElseThrow().status());

        var recovery = service.recover(job.id(), cameraId);

        assertEquals("READY", recovery.status());
        assertEquals(64, recovery.videoToken().length());
        assertEquals(AnalysisJob.Status.DISPATCHED, repository.findById(job.id()).orElseThrow().status());
        assertNull(repository.findById(job.id()).orElseThrow().errorMessage());
        assertFalse(repository.hasValidDownloadToken(job.id(), oldHash));
        byte[] freshHash = MessageDigest.getInstance("SHA-256")
                .digest(recovery.videoToken().getBytes(StandardCharsets.US_ASCII));
        assertTrue(repository.hasValidDownloadToken(job.id(), freshHash));
        assertFalse(repository.rotateForRecovery(job.id(), UUID.randomUUID(), oldHash));
    }

    @Test
    @EnabledIfSystemProperty(named = "giacpe.video.test.path", matches = ".+")
    void streamsProvidedVideoWithoutChangingItsContent() throws Exception {
        var path = Path.of(System.getProperty("giacpe.video.test.path"));
        UUID cameraId = UUID.randomUUID();
        jdbc.sql("INSERT INTO cameras (id, technical_reference, status) VALUES (:id, 'video-sample-test', 'ACTIVE')")
                .param("id", cameraId).update();
        byte[] token = new byte[]{4, 5, 6};
        var job = new AnalysisJob(UUID.randomUUID(), UUID.randomUUID(), cameraId, "sample.mp4", "video/mp4",
                Math.toIntExact(Files.size(path)), null, AnalysisJob.Status.QUEUED, null, null, null, null);
        try (var input = Files.newInputStream(path)) {
            repository.save(job, input, token);
        }
        var output = new ByteArrayOutputStream();
        assertTrue(repository.streamContent(job.id(), token, output));
        assertArrayEquals(Files.readAllBytes(path), output.toByteArray());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void authorizedHttpDownloadStreamsContentAndRejectsBadToken() throws Exception {
        UUID cameraId = UUID.randomUUID();
        UUID jobId = UUID.randomUUID();
        String token = "a".repeat(64);
        byte[] content = "video-content".getBytes(StandardCharsets.UTF_8);
        jdbc.sql("INSERT INTO cameras (id, technical_reference, status) VALUES (:id, 'http-stream-test', 'ACTIVE')")
                .param("id", cameraId).update();
        try {
            var job = new AnalysisJob(jobId, UUID.randomUUID(), cameraId, "sample.mp4", "video/mp4",
                    content.length, null, AnalysisJob.Status.QUEUED, null, null, null, null);
            repository.save(job, new ByteArrayInputStream(content),
                    MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII)));
            mvc.perform(get("/api/video-analysis/jobs/{id}/video", jobId)
                    .header("Authorization", "Bearer bad"))
                    .andExpect(status().isForbidden());
            var pending = mvc.perform(get("/api/video-analysis/jobs/{id}/video", jobId)
                    .header("Authorization", "Bearer " + token))
                    .andExpect(request().asyncStarted()).andReturn();
            mvc.perform(asyncDispatch(pending)).andExpect(status().isOk()).andExpect(content().bytes(content));
        } finally {
            jdbc.sql("DELETE FROM video_analysis.jobs WHERE id = :id").param("id", jobId).update();
            jdbc.sql("DELETE FROM cameras WHERE id = :id").param("id", cameraId).update();
        }
    }
}
