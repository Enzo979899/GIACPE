package dev.enzo.giacpe.facility.application;

import dev.enzo.giacpe.identity.domain.model.User;
import dev.enzo.giacpe.identity.domain.repository.UserRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
class FacilityAdministrator {

    private final UserRepository users;

    FacilityAdministrator(UserRepository users) {
        this.users = users;
    }

    UUID currentId() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        return users.findByEmail(email)
                .filter(User::isActiveGlobalAdmin)
                .map(User::getUserId)
                .orElseThrow(() -> new AccessDeniedException("An active global administrator is required"));
    }
}
