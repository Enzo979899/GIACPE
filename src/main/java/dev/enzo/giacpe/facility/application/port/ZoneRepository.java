package dev.enzo.giacpe.facility.application.port;

import dev.enzo.giacpe.facility.domain.model.Zone;

import java.util.Optional;
import java.util.UUID;

public interface ZoneRepository {

    Optional<Zone> findByIdForUpdate(UUID id);
}
