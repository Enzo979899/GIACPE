package dev.enzo.giacpe.operations.application;

import dev.enzo.giacpe.operations.application.ActiveAttentionEntry.Priority;
import dev.enzo.giacpe.operations.application.port.ActiveAttentionQuery.PendingReport;
import dev.enzo.giacpe.operations.application.port.ActiveAttentionQuery;
import dev.enzo.giacpe.operations.application.port.OperationalViewerLookup;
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
    private final OperationalViewerLookup viewers;

    public ListActiveAttention(ActiveAttentionQuery attention, OperationalViewerLookup viewers) {
        this.attention = attention;
        this.viewers = viewers;
    }

    public List<ActiveAttentionEntry> list(ActiveAttentionFilter filter) {
        if (viewers.currentCentralOperatorId().isPresent()) {
            return attention.list(Optional.empty(), filter);
        }
        UUID officerId = viewers.currentFieldOfficerId()
                .orElseThrow(() -> new ApplicationException(FORBIDDEN, "Active operational viewer required"));
        return attention.list(Optional.of(officerId), filter);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Summary summary() {
        viewers.currentCentralOperatorId()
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
