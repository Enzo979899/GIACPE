package dev.enzo.giacpe.facility.application;

import dev.enzo.giacpe.facility.application.port.ActiveAdministratorLookup;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
class FacilityAdministrator {

    private final ActiveAdministratorLookup administrators;

    FacilityAdministrator(ActiveAdministratorLookup administrators) {
        this.administrators = administrators;
    }

    UUID currentId() {
        return administrators.currentId()
                .orElseThrow(() -> new AccessDeniedException("An active global administrator is required"));
    }
}
