package dev.enzo.giacpe.identity.application;

import dev.enzo.giacpe.facility.infrastructure.persistence.ZoneRepository;
import dev.enzo.giacpe.identity.domain.model.ActivationStatus;
import dev.enzo.giacpe.identity.domain.model.User;
import dev.enzo.giacpe.identity.domain.model.UserRole;
import dev.enzo.giacpe.identity.domain.repository.UserRepository;
import dev.enzo.giacpe.identity.infrastructure.persistence.UserAccessRepository;
import dev.enzo.giacpe.identity.infrastructure.security.UserSessionRevocationService;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class UserAccessService {

    private final UserRepository users;
    private final UserAccessRepository access;
    private final UserSessionRevocationService sessions;
    private final ZoneRepository zones;

    public UserAccessService(UserRepository users, UserAccessRepository access,
                             UserSessionRevocationService sessions, ZoneRepository zones) {
        this.users = users;
        this.access = access;
        this.sessions = sessions;
        this.zones = zones;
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
    public UUID getPrimaryZone(UUID userId) {
        return requireFieldOfficer(userId).zoneId();
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void changePrimaryZone(UUID userId, UUID zoneId) {
        access.lockAccessChanges();

        String actorEmail = SecurityContextHolder.getContext().getAuthentication().getName();
        User actor = users.findByEmail(actorEmail)
                .filter(user -> user.isActiveGlobalAdmin() || (user.getUserRole() == UserRole.MANAGER
                        && user.getActivationStatus() == ActivationStatus.ACTIVATED && user.isEnabled()))
                .orElseThrow(() -> new AccessDeniedException("An active administrator or manager is required"));

        var assignment = requireFieldOfficer(userId);
        if (zoneId != null) {
            if (!assignment.active()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Only active field officers can be assigned a primary zone");
            }
            if (zones.findById(zoneId).isEmpty()) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Zone not found");
            }
        }
        access.changePrimaryZone(actor.getUserId(), userId, assignment.zoneId(), zoneId);
    }

    private UserAccessRepository.PrimaryZone requireFieldOfficer(UUID userId) {
        var assignment = access.findPrimaryZone(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        if (assignment.role() != UserRole.FIELD_OFFICER) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only field officers have a primary zone");
        }
        return assignment;
    }

    @PreAuthorize("hasRole('GLOBAL_ADMIN')")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ChangeResult changeAccess(UUID userId, UserRole role, boolean enabled) {
        access.lockAccessChanges();

        String actorEmail = SecurityContextHolder.getContext().getAuthentication().getName();
        User actor = users.findByEmail(actorEmail)
                .filter(User::isActiveGlobalAdmin)
                .orElseThrow(() -> new AccessDeniedException("An active global administrator is required"));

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

        User updated = user.changeAccess(role, enabled, Instant.now());
        if (user.isActiveGlobalAdmin() && !updated.isActiveGlobalAdmin()
                && !access.hasAnotherActiveGlobalAdmin(userId)) {
            access.appendAuditEvent("LAST_GLOBAL_ADMIN_CHANGE_REJECTED", actor.getUserId(), user, updated);
            return ChangeResult.LAST_ACTIVE_GLOBAL_ADMIN;
        }

        if (user.getUserRole() == UserRole.FIELD_OFFICER && (role != UserRole.FIELD_OFFICER || !enabled)) {
            var assignment = requireFieldOfficer(userId);
            access.changePrimaryZone(actor.getUserId(), userId, assignment.zoneId(), null);
        }
        users.save(updated);
        String eventType = user.isEnabled() && !updated.isEnabled()
                ? "USER_DEACTIVATED"
                : "USER_ACCESS_CHANGED";
        access.appendAuditEvent(eventType, actor.getUserId(), user, updated);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                sessions.revokeAllSessions(user.getEmail());
            }
        });
        return ChangeResult.SUCCESS;
    }

    public enum ChangeResult {
        SUCCESS,
        USER_NOT_FOUND,
        USER_PENDING,
        LAST_ACTIVE_GLOBAL_ADMIN
    }
}
