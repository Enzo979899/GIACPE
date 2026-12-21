package dev.enzo.giacpe.alert.evidence.infrastructure.web;

import dev.enzo.giacpe.alert.evidence.application.EvidenceQueryService;
import dev.enzo.giacpe.alert.evidence.application.EvidenceWriteService;
import dev.enzo.giacpe.alert.evidence.application.EvidenceQueryService.Content;
import dev.enzo.giacpe.alert.evidence.domain.model.DetectionEvidence;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
public class EvidenceController {

    private static final String ALERT_EVIDENCE = "/api/alerts/{alertId}/evidence";
    private static final String INCIDENT_EVIDENCE = "/api/incidents/{incidentId}/evidence";
    private static final String CONTENT = "/{evidenceId}/content";

    private final EvidenceQueryService evidence;

    private final EvidenceWriteService writes;

    EvidenceController(EvidenceQueryService evidence, EvidenceWriteService writes) {
        this.evidence = evidence;
        this.writes = writes;
    }

    @PostMapping(ALERT_EVIDENCE + "/{evidenceId}/suppression")
    ResponseEntity<Void> suppress(@PathVariable UUID alertId, @PathVariable UUID evidenceId,
                                  @RequestBody SuppressionRequest request) {
        writes.suppress(alertId, evidenceId, request.reason());
        return ResponseEntity.noContent().build();
    }

    record SuppressionRequest(String reason) {}

    @DeleteMapping(INCIDENT_EVIDENCE + "/{evidenceId}")
    ResponseEntity<Void> deleteIncidentEvidence(@PathVariable UUID incidentId, @PathVariable UUID evidenceId) {
        writes.deleteForIncident(incidentId, evidenceId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping(ALERT_EVIDENCE)
    ResponseEntity<List<EvidenceResponse>> forAlert(@PathVariable UUID alertId) {
        return metadata(ALERT_EVIDENCE.replace("{alertId}", alertId.toString()), evidence.forAlert(alertId));
    }

    @GetMapping(ALERT_EVIDENCE + CONTENT)
    ResponseEntity<Resource> alertContent(@PathVariable UUID alertId, @PathVariable UUID evidenceId) {
        return binary(evidence.alertContent(alertId, evidenceId));
    }

    @GetMapping(INCIDENT_EVIDENCE)
    ResponseEntity<List<EvidenceResponse>> forIncident(@PathVariable UUID incidentId) {
        return metadata(INCIDENT_EVIDENCE.replace("{incidentId}", incidentId.toString()),
                evidence.forIncident(incidentId));
    }

    @GetMapping(INCIDENT_EVIDENCE + CONTENT)
    ResponseEntity<Resource> incidentContent(@PathVariable UUID incidentId, @PathVariable UUID evidenceId) {
        return binary(evidence.incidentContent(incidentId, evidenceId));
    }

    private ResponseEntity<List<EvidenceResponse>> metadata(String path, List<DetectionEvidence> entries) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(entries.stream().map(entry -> EvidenceResponse.from(path, entry)).toList());
    }

    private ResponseEntity<Resource> binary(Content content) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(content.mediaType()))
                .body(new ByteArrayResource(content.bytes()));
    }

    record EvidenceResponse(UUID id, DetectionEvidence.Type type, UUID eventId, UUID situationId, UUID cameraId,
                            Instant capturedAt, String mediaType, Integer sizeBytes, DetectionEvidence.Failure failure,
                            Instant suppressedAt, String contentUrl) {

        static EvidenceResponse from(String path, DetectionEvidence evidence) {
            String contentUrl = evidence.available() ? path + "/" + evidence.id() + "/content" : null;
            return new EvidenceResponse(evidence.id(), evidence.type(), evidence.eventId(), evidence.situationId(),
                    evidence.cameraId(), evidence.capturedAt(), evidence.mediaType(), evidence.sizeBytes(),
                    evidence.failure(), evidence.suppressedAt(), contentUrl);
        }
    }
}
