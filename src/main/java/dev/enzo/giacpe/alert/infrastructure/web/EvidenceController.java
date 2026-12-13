package dev.enzo.giacpe.alert.infrastructure.web;

import dev.enzo.giacpe.alert.application.EvidenceQueryService;
import dev.enzo.giacpe.alert.application.EvidenceQueryService.Content;
import dev.enzo.giacpe.alert.domain.model.InitialEvidence;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
class EvidenceController {

    private static final String ALERT_EVIDENCE = "/api/alerts/{alertId}/evidence";
    private static final String INCIDENT_EVIDENCE = "/api/incidents/{incidentId}/evidence";
    private static final String CONTENT = "/{evidenceId}/content";

    private final EvidenceQueryService evidence;

    EvidenceController(EvidenceQueryService evidence) {
        this.evidence = evidence;
    }

    @GetMapping(ALERT_EVIDENCE)
    ResponseEntity<List<EvidenceResponse>> forAlert(@PathVariable UUID alertId) {
        return metadata(ALERT_EVIDENCE.replace("{alertId}", alertId.toString()), evidence.forAlert(alertId));
    }

    @GetMapping(ALERT_EVIDENCE + CONTENT)
    ResponseEntity<byte[]> alertContent(@PathVariable UUID alertId, @PathVariable UUID evidenceId) {
        return image(evidence.alertContent(alertId, evidenceId));
    }

    @GetMapping(INCIDENT_EVIDENCE)
    ResponseEntity<List<EvidenceResponse>> forIncident(@PathVariable UUID incidentId) {
        return metadata(INCIDENT_EVIDENCE.replace("{incidentId}", incidentId.toString()),
                evidence.forIncident(incidentId));
    }

    @GetMapping(INCIDENT_EVIDENCE + CONTENT)
    ResponseEntity<byte[]> incidentContent(@PathVariable UUID incidentId, @PathVariable UUID evidenceId) {
        return image(evidence.incidentContent(incidentId, evidenceId));
    }

    private ResponseEntity<List<EvidenceResponse>> metadata(String path, List<InitialEvidence> entries) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(entries.stream().map(entry -> EvidenceResponse.from(path, entry)).toList());
    }

    private ResponseEntity<byte[]> image(Content content) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(content.mediaType()))
                .contentLength(content.bytes().length).body(content.bytes());
    }

    record EvidenceResponse(UUID id, InitialEvidence.Type type, UUID eventId, UUID situationId, UUID cameraId,
                            Instant capturedAt, String mediaType, Integer sizeBytes, InitialEvidence.Failure failure,
                            String contentUrl) {

        static EvidenceResponse from(String path, InitialEvidence evidence) {
            String contentUrl = evidence.failure() == null ? path + "/" + evidence.id() + "/content" : null;
            return new EvidenceResponse(evidence.id(), evidence.type(), evidence.eventId(), evidence.situationId(),
                    evidence.cameraId(), evidence.capturedAt(), evidence.mediaType(), evidence.sizeBytes(),
                    evidence.failure(), contentUrl);
        }
    }
}
