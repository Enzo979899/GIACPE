package dev.enzo.giacpe.alert.detection.infrastructure.web;

import dev.enzo.giacpe.alert.detection.ingestion.application.port.DetectionIngestion;
import dev.enzo.giacpe.alert.domain.model.Alert;
import dev.enzo.giacpe.alert.detection.ingestion.domain.model.DetectionEvent;
import dev.enzo.giacpe.shared.application.ApplicationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.UUID;
import java.util.regex.Pattern;

import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.INVALID_INPUT;

@RestController
class DetectionIngestionController {

    static final String PATH = "/api/detection-events";

    private static final Pattern DETECTION_TIMESTAMP = Pattern.compile(
            "[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-5][0-9](?:\\.[0-9]{1,6})?(?:Z|[+-][0-9]{2}:[0-9]{2})");

    private final DetectionIngestion ingestion;
    private final DetectionCredentials credentials;

    DetectionIngestionController(DetectionIngestion ingestion, DetectionCredentials credentials) {
        this.ingestion = ingestion;
        this.credentials = credentials;
    }

    @PostMapping(path = PATH, consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<ReceiptResponse> ingest(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false)
                                           String authorization,
                                           @RequestHeader(value = "X-GIACPE-Analysis-Job", required = false)
                                           String analysisJob,
                                           @RequestBody EventRequest request) {
        UUID jobId = request.jobId();
        if (jobId == null && analysisJob != null && !analysisJob.isBlank()) {
            try { jobId = UUID.fromString(analysisJob); }
            catch (IllegalArgumentException ignored) { }
        }
        var cameraId = credentials.authenticateForJob(authorization, jobId);
        if (cameraId.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer").build();
        }
        var eventRequest = request.toEvent();
        if ((present(request.initialCapture()) && eventRequest.kind() != DetectionEvent.Kind.INICIO)
                || (present(request.updateCapture()) && eventRequest.kind() != DetectionEvent.Kind.ACTUALIZACION)) {
            throw new ApplicationException(INVALID_INPUT, "Capture field does not match the event kind");
        }
        var capture = present(request.updateCapture()) ? request.updateCapture() : request.initialCapture();
        var receipt = ingestion.ingest(eventRequest, cameraId.get(), CaptureRequest.parse(capture));
        var accepted = receipt.accepted();
        var event = accepted.event();
        return ResponseEntity.status(receipt.replay() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(new ReceiptResponse(event.eventId(), event.situationId(), event.sequence(),
                        accepted.alertId(), event.detectedAt(), accepted.receivedAt()));
    }

    @ExceptionHandler(DetectionIngestion.UnexpectedSequence.class)
    ProblemDetail unexpectedSequence(DetectionIngestion.UnexpectedSequence exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "The event sequence does not match the next sequence for this situation");
        problem.setProperty("expectedSequence", exception.expectedSequence());
        return problem;
    }

    private static boolean present(JsonNode capture) {
        return capture != null && !capture.isNull();
    }

    record EventRequest(UUID jobId, UUID eventId, UUID situationId, String kind, JsonNode sequence,
                        UUID cameraId, JsonNode detectionType, String priority, JsonNode detectedAt,
                        JsonNode endReason, JsonNode recovered, JsonNode aiReport,
                        JsonNode initialCapture, JsonNode updateCapture) {

        DetectionEvent toEvent() {
            if (sequence == null || !sequence.isIntegralNumber() || !sequence.canConvertToLong()) {
                throw new ApplicationException(INVALID_INPUT, "Sequence must be an integer");
            }
            if (detectionType == null || !detectionType.isTextual()) {
                throw new ApplicationException(INVALID_INPUT, "Detection type must be text");
            }
            if (endReason != null && !endReason.isNull() && !endReason.isTextual()) {
                throw new ApplicationException(INVALID_INPUT, "End reason must be text");
            }
            if (recovered != null && !recovered.isNull() && !recovered.isBoolean()) {
                throw new ApplicationException(INVALID_INPUT, "Recovered must be a boolean");
            }
            if (aiReport != null && !aiReport.isNull() && !aiReport.isTextual()) {
                throw new ApplicationException(INVALID_INPUT, "AI report must be text");
            }
            return new DetectionEvent(eventId, situationId, parseEnum(DetectionEvent.Kind.class, kind, "kind"),
                    sequence.longValue(), cameraId, detectionType.asText(),
                    priority == null ? null : parseEnum(Alert.Priority.class, priority, "priority"),
                    parseDetectedAt(), endReason == null || endReason.isNull() ? null : endReason.asText(),
                    recovered != null && recovered.asBoolean(),
                    aiReport == null || aiReport.isNull() ? null : aiReport.asText());
        }

        private static <T extends Enum<T>> T parseEnum(Class<T> type, String value, String field) {
            if (value != null) {
                try {
                    return Enum.valueOf(type, value);
                } catch (IllegalArgumentException exception) {
                    throw new ApplicationException(INVALID_INPUT, "Invalid " + field);
                }
            }
            throw new ApplicationException(INVALID_INPUT, "Missing " + field);
        }

        private Instant parseDetectedAt() {
            if (detectedAt != null && detectedAt.isTextual()
                    && DETECTION_TIMESTAMP.matcher(detectedAt.asText()).matches()) {
                try {
                    return Instant.parse(detectedAt.asText());
                } catch (DateTimeParseException exception) {
                    throw new ApplicationException(INVALID_INPUT, "Invalid detection timestamp");
                }
            }
            throw new ApplicationException(INVALID_INPUT,
                    "Detection timestamp must be ISO 8601 with an offset and at most six fractional digits");
        }
    }

    record ReceiptResponse(UUID eventId, UUID situationId, long sequence, UUID alertId,
                           Instant detectedAt, Instant receivedAt) {}
}
