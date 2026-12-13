package dev.enzo.giacpe.alert.evidence.application.port;

import dev.enzo.giacpe.alert.evidence.domain.model.DetectionEvidence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EvidenceRepository {

    void save(DetectionEvidence evidence);

    Optional<DetectionEvidence> findByEventAndType(UUID eventId, DetectionEvidence.Type type);

    void suppress(UUID alertId, DetectionEvidence evidence, UUID actorId, String reason);

    List<DetectionEvidence> findByAlert(UUID alertId);

    Optional<DetectionEvidence> findByAlertAndId(UUID alertId, UUID evidenceId);
}
