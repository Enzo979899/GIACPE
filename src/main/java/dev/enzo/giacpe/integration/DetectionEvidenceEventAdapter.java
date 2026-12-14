package dev.enzo.giacpe.integration;

import dev.enzo.giacpe.alert.detection.ingestion.application.port.DetectionEventRepository;
import dev.enzo.giacpe.alert.evidence.application.EvidenceOrigin;
import dev.enzo.giacpe.alert.evidence.application.port.EvidenceEventAccess;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

@Component
class DetectionEvidenceEventAdapter implements EvidenceEventAccess {

    private final DetectionEventRepository events;

    DetectionEvidenceEventAdapter(DetectionEventRepository events) {
        this.events = events;
    }

    @Override
    public Optional<SourceEvent> findByEventId(UUID eventId) {
        return events.findByEventId(eventId).map(accepted -> {
            var event = accepted.event();
            Kind kind = switch (event.kind()) {
                case INICIO -> Kind.START;
                case ACTUALIZACION -> Kind.UPDATE;
                case FIN_SEGUIMIENTO -> Kind.END;
            };
            var origin = new EvidenceOrigin(event.eventId(), event.situationId(), event.cameraId(), event.detectedAt());
            return new SourceEvent(origin, accepted.alertId(), kind);
        });
    }

    @Override
    public void markEvidenceAvailable(UUID alertId) {
        events.markEvidenceAvailable(alertId);
    }
}
