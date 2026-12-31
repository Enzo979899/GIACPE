package dev.enzo.giacpe.identity.application;

import dev.enzo.giacpe.identity.domain.model.ActivationStatus;
import dev.enzo.giacpe.identity.domain.model.User;
import dev.enzo.giacpe.identity.domain.model.UserRole;
import dev.enzo.giacpe.identity.domain.repository.UserRepository;
import dev.enzo.giacpe.shared.application.CurrentActor;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

@Component
public class ActiveCentralOperatorLookupService {

    private final UserRepository users;
    private final CurrentActor actor;

    public ActiveCentralOperatorLookupService(UserRepository users, CurrentActor actor) {
        this.users = users;
        this.actor = actor;
    }

    public Optional<UUID> currentId() {
        return users.findByEmail(actor.name())
                .filter(user -> user.isEnabled() && user.getActivationStatus() == ActivationStatus.ACTIVATED)
                .filter(user -> user.getUserRole() == UserRole.GLOBAL_ADMIN || user.getUserRole() == UserRole.MANAGER)
                .map(User::getUserId);
    }
}
