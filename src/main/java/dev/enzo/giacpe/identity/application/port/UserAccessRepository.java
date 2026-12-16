package dev.enzo.giacpe.identity.application.port;

import dev.enzo.giacpe.identity.domain.model.User;
import dev.enzo.giacpe.identity.domain.model.UserRole;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserAccessRepository {

    void lockAccessChanges();

    void archive(UUID userId);

    boolean hasAnotherActiveGlobalAdmin(UUID userId);

    List<FieldOfficerOption> findActiveFieldOfficers();

    Optional<FloorAssignment> findFloorAssignment(UUID userId);

    void changeFloor(UUID actorId, UUID userId, UUID previousFloorId, UUID floorId);

    void appendAuditEvent(String eventType, UUID actorId, User before, User requested);

    record FieldOfficerOption(UUID id, String name, UUID floorId) {}

    record FloorAssignment(UserRole role, UUID floorId, boolean active) {}
}
