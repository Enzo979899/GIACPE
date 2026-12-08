package dev.enzo.giacpe.integration;

import dev.enzo.giacpe.facility.application.port.ActiveAdministratorLookup;
import dev.enzo.giacpe.identity.application.ActiveGlobalAdministratorLookup;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

@Component
public class IdentityAdministratorLookupAdapter implements ActiveAdministratorLookup,
        dev.enzo.giacpe.alert.application.port.ActiveGlobalAdministratorLookup {

    private final ActiveGlobalAdministratorLookup administrators;

    public IdentityAdministratorLookupAdapter(ActiveGlobalAdministratorLookup administrators) {
        this.administrators = administrators;
    }

    @Override
    public Optional<UUID> currentId() {
        return administrators.currentId();
    }
}
