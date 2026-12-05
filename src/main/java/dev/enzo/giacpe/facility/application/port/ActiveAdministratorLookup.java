package dev.enzo.giacpe.facility.application.port;

import java.util.Optional;
import java.util.UUID;

@FunctionalInterface
public interface ActiveAdministratorLookup {

    Optional<UUID> currentId();
}
