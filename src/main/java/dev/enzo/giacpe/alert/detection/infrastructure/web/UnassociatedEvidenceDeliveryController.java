package dev.enzo.giacpe.alert.detection.infrastructure.web;

import dev.enzo.giacpe.videoanalysis.application.UnassociatedEvidenceService;
import dev.enzo.giacpe.videoanalysis.application.port.UnassociatedEvidenceRepository.Entry;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import java.util.Base64;
import java.util.UUID;

@RestController
class UnassociatedEvidenceDeliveryController {
    static final String PATH = "/api/detection-events/jobs/{jobId}/unassociated-evidence/{evidenceId}";
    private static final int MAX_ENCODED = ((8 * 1024 * 1024 + 2) / 3) * 4;
    private final DetectionCredentials credentials;
    private final UnassociatedEvidenceService evidence;
    UnassociatedEvidenceDeliveryController(DetectionCredentials credentials, UnassociatedEvidenceService evidence) {
        this.credentials = credentials;
        this.evidence = evidence;
    }

    @PutMapping(path = PATH, consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Void> deliver(@PathVariable UUID jobId, @PathVariable UUID evidenceId,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestBody Request request) {
        var cameraId = credentials.authenticateForJob(authorization, jobId);
        if (cameraId.isEmpty()) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        if (request.contentBase64() == null || request.contentBase64().length() > MAX_ENCODED
                || (request.observation() != null && !request.observation().isNull()
                    && (!request.observation().isObject() || request.observation().toString().length() > 8192))) {
            return ResponseEntity.badRequest().build();
        }
        byte[] content;
        try { content = Base64.getDecoder().decode(request.contentBase64()); }
        catch (IllegalArgumentException error) { return ResponseEntity.badRequest().build(); }
        String observation = request.observation() == null || request.observation().isNull()
                ? null : request.observation().toString();
        evidence.store(cameraId.get(), new Entry(evidenceId, jobId, cameraId.get(), request.kind(),
                request.mediaType(), request.source(), observation, content));
        return ResponseEntity.noContent().build();
    }

    record Request(String kind, String mediaType, String source, JsonNode observation, String contentBase64) {}
}
