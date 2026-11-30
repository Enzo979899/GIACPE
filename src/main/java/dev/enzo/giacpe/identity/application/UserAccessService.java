package dev.enzo.giacpe.identity.application;

import dev.enzo.giacpe.identity.domain.model.ActivationStatus;
import dev.enzo.giacpe.identity.domain.model.User;
import dev.enzo.giacpe.identity.domain.model.UserRole;
import dev.enzo.giacpe.identity.domain.repository.UserRepository;
import dev.enzo.giacpe.identity.infrastructure.persistence.UserAccessRepository;
import dev.enzo.giacpe.identity.infrastructure.security.UserSessionRevocationService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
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
    private final UserSessionRevocationService sessions;

    public UserAccessService(UserRepository users, UserAccessRepository access,
                             UserSessionRevocationService sessions) {
        this.users = users;
        this.access = access;
        this.sessions = sessions;
    }

    @PreAuthorize("hasRole('GLOBAL_ADMIN')")
    @Transactional(readOnly = true)
    public List<User> listUsers() {
        return users.findAll();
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
