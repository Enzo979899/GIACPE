package dev.enzo.giacpe.integration;

import dev.enzo.giacpe.alert.application.port.FieldOfficerLookup;
import dev.enzo.giacpe.identity.application.ActiveFieldOfficerLookupService;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

@Component
public class IdentityFieldOfficerLookupAdapter implements FieldOfficerLookup {

    private final ActiveFieldOfficerLookupService officers;

    public IdentityFieldOfficerLookupAdapter(ActiveFieldOfficerLookupService officers) {
        this.officers = officers;
    }

    @Override
    public Optional<UUID> currentActiveId() {
        return officers.currentActiveId();
    }

    @Override
    public boolean lockAndIsActive(UUID officerId) {
        return officers.lockAndIsActive(officerId);
    }
}
