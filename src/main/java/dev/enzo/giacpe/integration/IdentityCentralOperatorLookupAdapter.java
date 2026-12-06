package dev.enzo.giacpe.integration;

import dev.enzo.giacpe.alert.application.port.ActiveCentralOperatorLookup;
import dev.enzo.giacpe.identity.application.ActiveCentralOperatorLookupService;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

@Component
public class IdentityCentralOperatorLookupAdapter implements ActiveCentralOperatorLookup {

    private final ActiveCentralOperatorLookupService operators;

    public IdentityCentralOperatorLookupAdapter(ActiveCentralOperatorLookupService operators) {
        this.operators = operators;
    }

    @Override
    public Optional<UUID> currentId() {
        return operators.currentId();
    }
}
