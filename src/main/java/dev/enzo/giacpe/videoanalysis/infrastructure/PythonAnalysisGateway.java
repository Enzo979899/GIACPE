package dev.enzo.giacpe.videoanalysis.infrastructure;

import dev.enzo.giacpe.videoanalysis.application.port.AnalysisJobGateway;
import dev.enzo.giacpe.videoanalysis.domain.model.AnalysisJob;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

@Component
public class PythonAnalysisGateway implements AnalysisJobGateway {

    private final RestClient client;
    private final JsonMapper json;
    private final String downloadBaseUrl;

    public PythonAnalysisGateway(RestClient.Builder builder, JsonMapper json,
                                 @Value("${giacpe.ai.base-url:http://localhost:8090}") String baseUrl,
                                 @Value("${giacpe.video-analysis.download-base-url:http://host.docker.internal:8080}")
                                 String downloadBaseUrl) {
        this.client = builder.baseUrl(baseUrl).build();
        this.json = json;
        this.downloadBaseUrl = downloadBaseUrl.replaceAll("/$", "");
    }

    @Override
    public void submit(AnalysisJob job) {
        // The worker reads a length-delimited JSON envelope, not the video itself.
        byte[] payload = json.writeValueAsBytes(Map.of(
                "schemaVersion", "1",
                "jobId", job.id(),
                "cameraId", job.cameraId(),
                "videoId", job.videoId(),
                "videoDownloadUrl", downloadBaseUrl + "/api/video-analysis/jobs/" + job.id() + "/video",
                "videoToken", job.downloadToken(),
                "requestedModels", List.of("yolo11m", "roboflow", "qwen3-vl-2b-instruct")
        ));
        client.post().uri("/api/analysis-jobs").contentType(MediaType.APPLICATION_JSON)
                .contentLength(payload.length).body(payload).retrieve().toBodilessEntity();
    }
}
