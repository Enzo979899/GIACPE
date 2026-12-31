package dev.enzo.giacpe.operations.application.port;

import java.util.Optional;
import java.util.UUID;

public interface OperationalViewerLookup {

    Optional<UUID> currentCentralOperatorId();

    Optional<UUID> currentFieldOfficerId();
}
