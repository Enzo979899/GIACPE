package dev.enzo.giacpe.alert.application;

import dev.enzo.giacpe.alert.application.port.ActiveAttentionQuery;
import dev.enzo.giacpe.alert.application.port.ActiveAttentionQuery.PendingReport;
import dev.enzo.giacpe.alert.application.port.ActiveCentralOperatorLookup;
import dev.enzo.giacpe.alert.application.port.FieldOfficerLookup;
import dev.enzo.giacpe.alert.domain.model.Alert.Priority;
import dev.enzo.giacpe.shared.application.ApplicationException;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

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

    public List<ActiveAttentionEntry> list(ActiveAttentionFilter filter) {
        if (operators.currentId().isPresent()) {
            return attention.list(Optional.empty(), filter);
        }
        UUID officerId = officers.currentActiveId()
                .orElseThrow(() -> new ApplicationException(FORBIDDEN, "Active operational viewer required"));
        return attention.list(Optional.of(officerId), filter);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Summary summary() {
        operators.currentId()
                .orElseThrow(() -> new ApplicationException(FORBIDDEN, "Active central operator required"));
        var active = attention.list(Optional.empty(), ActiveAttentionFilter.ALL);
        long pendingAlerts = active.stream().filter(entry -> entry.type() == ActiveAttentionEntry.Type.ALERT).count();
        return new Summary(pendingAlerts, active.size() - pendingAlerts, attention.pendingReports());
    }

    public List<CameraMarker> markers() {
        return list(ActiveAttentionFilter.ALL).stream()
                .collect(Collectors.groupingBy(ActiveAttentionEntry::cameraId, LinkedHashMap::new, Collectors.toList()))
                .entrySet().stream()
                .map(group -> new CameraMarker(group.getKey(), group.getValue().getFirst().maxPriority(),
                        List.copyOf(group.getValue())))
                .toList();
    }

    public record Summary(long pendingAlerts, long activeIncidents, List<PendingReport> reports) {}

    public record CameraMarker(UUID cameraId, Priority maxPriority, List<ActiveAttentionEntry> members) {}
}
