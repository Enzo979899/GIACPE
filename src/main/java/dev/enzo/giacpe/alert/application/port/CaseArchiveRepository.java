package dev.enzo.giacpe.alert.application.port;

import java.util.UUID;

public interface CaseArchiveRepository {

    boolean hasResolvedIncident(UUID alertId);

    void recordArchive(UUID alertId, UUID actorId);
}
