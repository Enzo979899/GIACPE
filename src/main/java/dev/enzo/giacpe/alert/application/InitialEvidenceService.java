package dev.enzo.giacpe.alert.application;

import dev.enzo.giacpe.alert.application.port.DetectionEventRepository.AcceptedEvent;
import dev.enzo.giacpe.alert.application.port.DetectionIngestion.Capture;
import dev.enzo.giacpe.alert.application.port.EvidenceMediaStore;
import dev.enzo.giacpe.alert.application.port.EvidenceRepository;
import dev.enzo.giacpe.alert.domain.model.InitialEvidence;
import dev.enzo.giacpe.alert.domain.model.InitialEvidence.Failure;

import java.util.UUID;

public class InitialEvidenceService {

    private final EvidenceRepository evidence;
    private final EvidenceMediaStore media;

    public InitialEvidenceService(EvidenceRepository evidence, EvidenceMediaStore media) {
        this.evidence = evidence;
        this.media = media;
    }

    public boolean record(AcceptedEvent accepted, Capture capture) {
        var event = accepted.event();
        UUID evidenceId = UUID.randomUUID();
        Failure failure = switch (capture) {
            case null -> Failure.NOT_PROVIDED;
            case Capture.Failed failed -> failed.reason();
            case Capture.Image image -> media.store(evidenceId, event.eventId(), image.bytes())
                    ? null : Failure.STORAGE_FAILED;
        };
        String mediaType = null;
        Integer size = null;
        if (failure == null && capture instanceof Capture.Image image) {
            mediaType = image.mediaType();
            size = image.bytes().length;
        }
        evidence.save(new InitialEvidence(evidenceId, event.eventId(), event.situationId(), event.cameraId(),
                event.detectedAt(), mediaType, size, failure));
        return failure == null;
    }
}
