package dev.enzo.giacpe.alert.casehistory.application.port;

import dev.enzo.giacpe.alert.casehistory.application.ArchiveCase;
import dev.enzo.giacpe.alert.casehistory.application.ArchiveCaseFilter;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CaseArchiveRepository {

    List<ArchiveCase> list(boolean archived, Optional<UUID> officerScope, ArchiveCaseFilter filter);

    boolean hasResolvedIncident(UUID alertId);

    void recordArchive(UUID alertId, UUID actorId);
}
