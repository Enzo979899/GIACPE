package dev.enzo.giacpe.identity.application.port;

import dev.enzo.giacpe.identity.domain.model.User;
import dev.enzo.giacpe.identity.domain.model.UserRole;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserAccessRepository {

    void lockAccessChanges();

    boolean hasAnotherActiveGlobalAdmin(UUID userId);

    List<FieldOfficerOption> findActiveFieldOfficers();

    Optional<PrimaryZone> findPrimaryZone(UUID userId);

    void changePrimaryZone(UUID actorId, UUID userId, UUID previousZoneId, UUID zoneId);

    void appendAuditEvent(String eventType, UUID actorId, User before, User requested);

    record FieldOfficerOption(UUID id, String name, UUID primaryZoneId) {}

    record PrimaryZone(UserRole role, UUID zoneId, boolean active) {}
}
