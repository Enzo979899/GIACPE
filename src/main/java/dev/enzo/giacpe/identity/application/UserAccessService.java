package dev.enzo.giacpe.identity.application;

import dev.enzo.giacpe.identity.application.port.FloorAssignmentLookup;
import dev.enzo.giacpe.identity.application.port.UserAccessRepository;
import dev.enzo.giacpe.identity.application.port.UserSessionRevocation;
import dev.enzo.giacpe.identity.domain.model.ActivationStatus;
import dev.enzo.giacpe.identity.domain.model.User;
import dev.enzo.giacpe.identity.domain.model.UserRole;
import dev.enzo.giacpe.identity.domain.repository.UserRepository;
import dev.enzo.giacpe.shared.application.ApplicationException;
import dev.enzo.giacpe.shared.application.ApplicationException.Kind;
import dev.enzo.giacpe.shared.application.CurrentActor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class UserAccessService {

    private final UserRepository users;
    private final UserAccessRepository access;
    private final UserSessionRevocation sessions;
    private final FloorAssignmentLookup floors;
    private final CurrentActor currentActor;
    private final ApplicationEventPublisher publisher;

    public UserAccessService(UserRepository users, UserAccessRepository access,
                             UserSessionRevocation sessions, FloorAssignmentLookup floors, CurrentActor currentActor,
                             ApplicationEventPublisher publisher) {
        this.users = users;
        this.access = access;
        this.sessions = sessions;
        this.floors = floors;
        this.currentActor = currentActor;
        this.publisher = publisher;
    }

    @PreAuthorize("hasRole('GLOBAL_ADMIN')")
    @Transactional(readOnly = true)
    public List<User> listUsers() {
        return users.findAll();
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    @Transactional(readOnly = true)
    public List<UserAccessRepository.FieldOfficerOption> listActiveFieldOfficers() {
        return access.findActiveFieldOfficers();
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    @Transactional(readOnly = true)
    public UUID getFloor(UUID userId) {
        return requireFieldOfficer(userId).floorId();
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void changeFloor(UUID userId, UUID floorId) {
        access.lockAccessChanges();

        String actorEmail = currentActor.name();
        User actor = users.findByEmail(actorEmail)
                .filter(user -> user.isActiveGlobalAdmin() || (user.getUserRole() == UserRole.MANAGER
                        && user.getActivationStatus() == ActivationStatus.ACTIVATED && user.isEnabled()))
                .orElseThrow(() -> new AccessDeniedException("An active administrator or manager is required"));

        var assignment = requireFieldOfficer(userId);
        if (floorId != null) {
            if (!assignment.active()) {
                throw new ApplicationException(Kind.CONFLICT, "Only active field officers can be assigned to a floor");
            }
            if (!floors.lockAndExists(floorId)) {
                throw new ApplicationException(Kind.NOT_FOUND, "Floor not found");
            }
        }
        access.changeFloor(actor.getUserId(), userId, assignment.floorId(), floorId);
    }

    private UserAccessRepository.FloorAssignment requireFieldOfficer(UUID userId) {
        var assignment = access.findFloorAssignment(userId)
                .orElseThrow(() -> new ApplicationException(Kind.NOT_FOUND, "User not found"));
        if (assignment.role() != UserRole.FIELD_OFFICER) {
            throw new ApplicationException(Kind.CONFLICT, "Only field officers can be assigned to a floor");
        }
        return assignment;
    }

    @PreAuthorize("hasRole('GLOBAL_ADMIN')")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ChangeResult changeAccess(UUID userId, UserRole role, boolean enabled) {
        access.lockAccessChanges();

        User actor = requireAdministrator();

        var target = users.findById(userId);
        if (target.isEmpty()) {
            return ChangeResult.USER_NOT_FOUND;
        }

        User user = target.get();
        if (user.getActivationStatus() != ActivationStatus.ACTIVATED) {
            return ChangeResult.USER_PENDING;
        }
        if (user.getUserRole() == role && user.isEnabled() == enabled) {
            return ChangeResult.SUCCESS;
        }

        Instant changedAt = Instant.now();
        User updated = user.changeAccess(role, enabled, changedAt);
        if (user.isActiveGlobalAdmin() && !updated.isActiveGlobalAdmin()
                && !access.hasAnotherActiveGlobalAdmin(userId)) {
            access.appendAuditEvent("LAST_GLOBAL_ADMIN_CHANGE_REJECTED", actor.getUserId(), user, updated);
            return ChangeResult.LAST_ACTIVE_GLOBAL_ADMIN;
        }

        boolean officerAccessRemoved = user.getUserRole() == UserRole.FIELD_OFFICER
                && (role != UserRole.FIELD_OFFICER || !enabled);
        if (officerAccessRemoved) {
            var assignment = requireFieldOfficer(userId);
            access.changeFloor(actor.getUserId(), userId, assignment.floorId(), null);
        }
        users.save(updated);
        String eventType = user.isEnabled() && !updated.isEnabled()
                ? "USER_DEACTIVATED"
                : "USER_ACCESS_CHANGED";
        access.appendAuditEvent(eventType, actor.getUserId(), user, updated);
        if (officerAccessRemoved) {
            publisher.publishEvent(new FieldOfficerAccessRemoved(userId, actor.getUserId(), changedAt));
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                sessions.revokeAllSessions(user.getEmail());
            }
        });
        return ChangeResult.SUCCESS;
    }

    @PreAuthorize("hasRole('GLOBAL_ADMIN')")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ChangeResult archive(UUID userId) {
        access.lockAccessChanges();
        User actor = requireAdministrator();
        var target = users.findById(userId);
        if (target.isEmpty()) {
            return ChangeResult.USER_NOT_FOUND;
        }

        User user = target.get();
        if (user.isEnabled()) {
            ChangeResult result = changeAccess(userId, user.getUserRole(), false);
            if (result != ChangeResult.SUCCESS) {
                return result;
            }
        }
        access.archive(userId);
        access.appendAuditEvent("USER_ARCHIVED", actor.getUserId(), user,
                user.isEnabled() ? user.changeAccess(user.getUserRole(), false, Instant.now()) : user);
        return ChangeResult.SUCCESS;
    }

    private User requireAdministrator() {
        return users.findByEmail(currentActor.name())
                .filter(User::isActiveGlobalAdmin)
                .orElseThrow(() -> new AccessDeniedException("An active global administrator is required"));
    }

    public enum ChangeResult {
        SUCCESS,
        USER_NOT_FOUND,
        USER_PENDING,
        LAST_ACTIVE_GLOBAL_ADMIN
    }
}
