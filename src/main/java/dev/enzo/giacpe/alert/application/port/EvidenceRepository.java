package dev.enzo.giacpe.alert.application.port;

import dev.enzo.giacpe.alert.domain.model.InitialEvidence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EvidenceRepository {

    void save(InitialEvidence evidence);

    List<InitialEvidence> findByAlert(UUID alertId);

    Optional<InitialEvidence> findByAlertAndId(UUID alertId, UUID evidenceId);
}
