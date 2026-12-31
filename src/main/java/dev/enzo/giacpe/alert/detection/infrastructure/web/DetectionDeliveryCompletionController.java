package dev.enzo.giacpe.alert.detection.infrastructure.web;

import dev.enzo.giacpe.videoanalysis.application.VideoAnalysisService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import java.util.UUID;

@RestController
class DetectionDeliveryCompletionController {
    static final String PATH = "/api/detection-events/jobs/{jobId}/completion";
    static final String RECOVERY_PATH = "/api/detection-events/jobs/{jobId}/recovery";
    private final DetectionCredentials credentials;
    private final VideoAnalysisService jobs;

    DetectionDeliveryCompletionController(DetectionCredentials credentials, VideoAnalysisService jobs) {
        this.credentials = credentials;
        this.jobs = jobs;
    }

    @PostMapping(path = PATH, consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Void> complete(@PathVariable UUID jobId,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestBody JsonNode result) {
        var cameraId = credentials.authenticateForJob(authorization, jobId);
        if (cameraId.isEmpty()) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        if (result == null || !result.isObject()) return ResponseEntity.badRequest().build();
        jobs.completeDelivery(jobId, cameraId.get(), result.toString());
        return ResponseEntity.noContent().build();
    }

    @PostMapping(RECOVERY_PATH)
    ResponseEntity<VideoAnalysisService.RecoveryToken> recover(@PathVariable UUID jobId,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        var cameraId = credentials.authenticateForJob(authorization, jobId);
        if (cameraId.isEmpty()) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(jobs.recover(jobId, cameraId.get()));
    }
}
