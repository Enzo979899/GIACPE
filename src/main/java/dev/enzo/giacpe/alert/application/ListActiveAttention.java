package dev.enzo.giacpe.alert.application;

import dev.enzo.giacpe.alert.application.port.ActiveAttentionQuery;
import dev.enzo.giacpe.alert.application.port.ActiveCentralOperatorLookup;
import dev.enzo.giacpe.alert.application.port.FieldOfficerLookup;
import dev.enzo.giacpe.shared.application.ApplicationException;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.FORBIDDEN;

public class ListActiveAttention {

    private final ActiveAttentionQuery attention;
    private final ActiveCentralOperatorLookup operators;
    private final FieldOfficerLookup officers;

    public ListActiveAttention(ActiveAttentionQuery attention, ActiveCentralOperatorLookup operators,
                               FieldOfficerLookup officers) {
        this.attention = attention;
        this.operators = operators;
        this.officers = officers;
    }

    public List<ActiveAttentionEntry> list() {
        if (operators.currentId().isPresent()) {
            return attention.list(Optional.empty());
        }
        UUID officerId = officers.currentActiveId()
                .orElseThrow(() -> new ApplicationException(FORBIDDEN, "Active operational viewer required"));
        return attention.list(Optional.of(officerId));
    }
}
