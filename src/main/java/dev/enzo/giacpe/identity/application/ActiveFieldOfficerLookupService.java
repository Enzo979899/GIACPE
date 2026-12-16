package dev.enzo.giacpe.identity.application;

import dev.enzo.giacpe.identity.application.port.UserAccessRepository;
import dev.enzo.giacpe.identity.domain.model.ActivationStatus;
import dev.enzo.giacpe.identity.domain.model.User;
import dev.enzo.giacpe.identity.domain.model.UserRole;
import dev.enzo.giacpe.identity.domain.repository.UserRepository;
import dev.enzo.giacpe.shared.application.CurrentActor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
public class ActiveFieldOfficerLookupService {

    private final UserRepository users;
    private final UserAccessRepository access;
    private final CurrentActor actor;

    public ActiveFieldOfficerLookupService(UserRepository users, UserAccessRepository access, CurrentActor actor) {
        this.users = users;
        this.access = access;
        this.actor = actor;
    }

    public Optional<UUID> currentActiveId() {
        return users.findByEmail(actor.name())
                .filter(user -> user.getUserRole() == UserRole.FIELD_OFFICER
                        && user.isEnabled() && user.getActivationStatus() == ActivationStatus.ACTIVATED)
                .map(User::getUserId);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean lockAndIsActive(UUID officerId) {
        access.lockAccessChanges();
        return access.findFloorAssignment(officerId)
                .filter(user -> user.role() == UserRole.FIELD_OFFICER && user.active())
                .isPresent();
    }
}
