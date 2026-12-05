package dev.enzo.giacpe.facility.application;

import dev.enzo.giacpe.identity.domain.model.User;
import dev.enzo.giacpe.identity.domain.repository.UserRepository;
import dev.enzo.giacpe.shared.application.CurrentActor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
class FacilityAdministrator {

    private final UserRepository users;
    private final CurrentActor currentActor;

    FacilityAdministrator(UserRepository users, CurrentActor currentActor) {
        this.users = users;
        this.currentActor = currentActor;
    }

    UUID currentId() {
        String email = currentActor.name();
        return users.findByEmail(email)
                .filter(User::isActiveGlobalAdmin)
                .map(User::getUserId)
                .orElseThrow(() -> new AccessDeniedException("An active global administrator is required"));
    }
}
