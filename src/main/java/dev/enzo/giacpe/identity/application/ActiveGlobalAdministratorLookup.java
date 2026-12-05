package dev.enzo.giacpe.identity.application;

import dev.enzo.giacpe.identity.domain.model.User;
import dev.enzo.giacpe.identity.domain.repository.UserRepository;
import dev.enzo.giacpe.shared.application.CurrentActor;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

@Component
public class ActiveGlobalAdministratorLookup {

    private final UserRepository users;
    private final CurrentActor currentActor;

    public ActiveGlobalAdministratorLookup(UserRepository users, CurrentActor currentActor) {
        this.users = users;
        this.currentActor = currentActor;
    }

    public Optional<UUID> currentId() {
        return users.findByEmail(currentActor.name())
                .filter(User::isActiveGlobalAdmin)
                .map(User::getUserId);
    }
}
