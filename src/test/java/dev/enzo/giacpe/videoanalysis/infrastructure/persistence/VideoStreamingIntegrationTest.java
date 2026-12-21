package dev.enzo.giacpe.videoanalysis.infrastructure.persistence;

import dev.enzo.giacpe.TestcontainersConfiguration;
import dev.enzo.giacpe.videoanalysis.domain.model.AnalysisJob;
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
    @Autowired private JdbcClient jdbc;
    @Autowired private MockMvc mvc;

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
