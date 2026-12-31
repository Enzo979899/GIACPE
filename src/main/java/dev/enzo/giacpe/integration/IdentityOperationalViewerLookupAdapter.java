package dev.enzo.giacpe.integration;

import dev.enzo.giacpe.identity.application.ActiveCentralOperatorLookupService;
import dev.enzo.giacpe.identity.application.ActiveFieldOfficerLookupService;
import dev.enzo.giacpe.operations.application.port.OperationalViewerLookup;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

@Component
class IdentityOperationalViewerLookupAdapter implements OperationalViewerLookup {

    private final ActiveCentralOperatorLookupService operators;
    private final ActiveFieldOfficerLookupService officers;

    IdentityOperationalViewerLookupAdapter(ActiveCentralOperatorLookupService operators,
                                          ActiveFieldOfficerLookupService officers) {
        this.operators = operators;
        this.officers = officers;
    }

    @Override
    public Optional<UUID> currentCentralOperatorId() {
        return operators.currentId();
    }

    @Override
    public Optional<UUID> currentFieldOfficerId() {
        return officers.currentActiveId();
    }
}
