package dev.enzo.giacpe.shared.infrastructure.security;

import dev.enzo.giacpe.shared.application.CurrentActor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class SpringSecurityCurrentActor implements CurrentActor {

    @Override
    public String name() {
        return SecurityContextHolder.getContext().getAuthentication().getName();
    }
}
