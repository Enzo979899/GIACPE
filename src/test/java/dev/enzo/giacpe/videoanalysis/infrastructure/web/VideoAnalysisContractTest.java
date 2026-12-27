package dev.enzo.giacpe.videoanalysis.infrastructure.web;

import com.sun.net.httpserver.HttpServer;
import dev.enzo.giacpe.videoanalysis.domain.model.AnalysisJob;
import dev.enzo.giacpe.videoanalysis.infrastructure.PythonAnalysisGateway;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetSocketAddress;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class VideoAnalysisContractTest {
    private final JsonMapper json = new JsonMapper();

    @Test
    void failedJobsExposeOnlyOperatorMessages() {
        for (String diagnostic : java.util.List.of("DISPATCH_FAILED: internal URL", "Traceback: private token")) {
            var job = new AnalysisJob(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "test.mp4",
                    "video/mp4", 1, null, AnalysisJob.Status.FAILED, null, diagnostic, null, null);
            var expected = diagnostic.startsWith("DISPATCH_FAILED:")
                    ? "Could not send the video for analysis." : "Video analysis failed.";
            assertEquals(expected, VideoAnalysisController.JobResponse.from(job).error());
        }
    }

    @Test
    void sendsLengthDelimitedJobWithWorkerModelIds() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var length = new AtomicReference<String>();
        var body = new AtomicReference<byte[]>();
        server.createContext("/api/analysis-jobs", exchange -> {
            try (exchange) {
                length.set(exchange.getRequestHeaders().getFirst("Content-Length"));
                body.set(exchange.getRequestBody().readAllBytes());
                exchange.sendResponseHeaders(202, -1);
            }
        });
        server.start();
        try {
            var gateway = new PythonAnalysisGateway(RestClient.builder(), json,
                    "http://127.0.0.1:" + server.getAddress().getPort(), "http://spring:8080/");
            var job = new AnalysisJob(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                    "test.mp4", "video/mp4", 100, "test-token", AnalysisJob.Status.QUEUED,
                    null, null, null, null);

            gateway.submit(job);

            assertEquals(Integer.toString(body.get().length), length.get());
            var payload = json.readTree(body.get());
            assertEquals("http://spring:8080/api/video-analysis/jobs/" + job.id() + "/video",
                    payload.get("videoDownloadUrl").asText());
            assertEquals("test-token", payload.get("videoToken").asText());
            assertEquals(json.readTree("[\"yolo11m\",\"roboflow\",\"qwen3-vl-2b-instruct\"]"),
                    payload.get("requestedModels"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void acceptsWorkerResultObjectAndStatusWithoutResult() {
        var completed = json.readValue("""
                {"status":"SUCCEEDED","result":{"status":"ALERT_SENT","contextDocuments":[]}}
                """, VideoAnalysisController.StatusRequest.class);
        var running = json.readValue("""
                {"status":"RUNNING"}
                """, VideoAnalysisController.StatusRequest.class);

        assertEquals(completed.result(), json.readTree(completed.toUpdate().result()));
        assertNull(running.toUpdate().result());
    }
}
