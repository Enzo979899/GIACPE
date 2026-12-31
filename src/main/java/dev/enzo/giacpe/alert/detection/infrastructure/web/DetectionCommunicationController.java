package dev.enzo.giacpe.alert.detection.infrastructure.web;

import dev.enzo.giacpe.alert.detection.communication.application.port.DetectionCommunication;
import dev.enzo.giacpe.shared.application.ApplicationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

import java.util.UUID;

@RestController
class DetectionCommunicationController {

    static final String HEARTBEAT_PATH = "/api/detection-communication/heartbeat";
    static final String FAILURE_PATH = "/api/detection-communication/failures";

    private final DetectionCommunication communication;
    private final DetectionCredentials credentials;

    DetectionCommunicationController(DetectionCommunication communication, DetectionCredentials credentials) {
        this.communication = communication;
        this.credentials = credentials;
    }

    @PostMapping(HEARTBEAT_PATH)
    ResponseEntity<Void> heartbeat(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false)
                                   String authorization) {
        var cameraId = credentials.authenticate(authorization);
        if (cameraId.isEmpty()) {
            return unauthorized();
        }
        communication.heartbeat(cameraId.get());
        return ResponseEntity.noContent().build();
    }

    @PostMapping(path = FAILURE_PATH, consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Void> reportFailure(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false)
                                       String authorization, @RequestBody FailureRequest request) {
        var cameraId = credentials.authenticate(authorization);
        if (cameraId.isEmpty()) {
            return unauthorized();
        }
        communication.reportFailure(cameraId.get(), request.failureId(), request.causeText());
        return ResponseEntity.noContent().build();
    }

    private ResponseEntity<Void> unauthorized() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer").build();
    }

    record FailureRequest(UUID failureId, JsonNode cause) {
        String causeText() {
            if (cause == null || cause.isNull()) {
                return null;
            }
            if (!cause.isTextual()) {
                throw new ApplicationException(ApplicationException.Kind.INVALID_INPUT, "Cause must be text");
            }
            return cause.asText();
        }
    }
}
