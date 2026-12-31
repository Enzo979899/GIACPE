package dev.enzo.giacpe.alert.detection.infrastructure.web;

import dev.enzo.giacpe.alert.evidence.application.EvidenceWriteService;
import dev.enzo.giacpe.alert.evidence.domain.model.DetectionEvidence.Type;
import dev.enzo.giacpe.shared.application.ApplicationException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.UUID;

import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.INVALID_INPUT;

@RestController
class EvidenceDeliveryController {

    static final String PATH = DetectionIngestionController.PATH + "/{eventId}/evidence/{type}";

    private final DetectionCredentials credentials;
    private final EvidenceWriteService evidence;

    EvidenceDeliveryController(DetectionCredentials credentials, EvidenceWriteService evidence) {
        this.credentials = credentials;
        this.evidence = evidence;
    }

    @PutMapping(path = PATH, consumes = {"image/jpeg", "image/png", "video/mp4"})
    ResponseEntity<DeliveryResponse> deliver(@PathVariable UUID eventId, @PathVariable Type type,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(value = "X-GIACPE-Analysis-Job", required = false) String analysisJob,
            @RequestHeader(HttpHeaders.CONTENT_TYPE) MediaType contentType, HttpServletRequest request) throws IOException {
        UUID jobId = null;
        try { if (analysisJob != null && !analysisJob.isBlank()) jobId = UUID.fromString(analysisJob); }
        catch (IllegalArgumentException ignored) { }
        var cameraId = credentials.authenticateForJob(authorization, jobId);
        if (cameraId.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer").build();
        }
        boolean clip = type == Type.SELECTED_CLIP;
        int maxBytes = clip ? ShortMp4.MAX_BYTES : CaptureRequest.MAX_BYTES;
        if (request.getContentLengthLong() > maxBytes) {
            return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).build();
        }
        byte[] bytes = request.getInputStream().readNBytes(maxBytes + 1);
        if (bytes.length > maxBytes) {
            return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).build();
        }
        String mediaType = contentType.getType() + "/" + contentType.getSubtype();
        boolean valid = clip ? "video/mp4".equals(mediaType) && ShortMp4.valid(bytes)
                : CaptureRequest.validImage(mediaType, bytes);
        if (!valid) {
            throw new ApplicationException(INVALID_INPUT, "Invalid or unsupported evidence content");
        }
        var result = evidence.deliver(cameraId.get(), eventId, type, mediaType, bytes);
        return ResponseEntity.status(result.replay() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(new DeliveryResponse(result.evidenceId(), eventId, type));
    }

    record DeliveryResponse(UUID id, UUID eventId, Type type) {}
}
