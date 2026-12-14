package dev.enzo.giacpe.alert.access.port;

import java.util.Optional;
import java.util.UUID;

public interface ActiveGlobalAdministratorLookup {

    Optional<UUID> currentId();
}
