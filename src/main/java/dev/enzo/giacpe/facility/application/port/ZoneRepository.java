package dev.enzo.giacpe.facility.application.port;

import dev.enzo.giacpe.facility.domain.model.Zone;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ZoneRepository {

    List<Zone> findAll();

    Optional<Zone> findById(UUID id);

    Optional<Zone> findByIdForUpdate(UUID id);

    void insert(Zone zone);

    void update(Zone zone);

    void appendAuditEvent(String eventType, UUID actorId, Zone before, Zone after);
}
