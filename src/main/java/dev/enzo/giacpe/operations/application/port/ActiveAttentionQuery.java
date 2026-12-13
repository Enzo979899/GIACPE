package dev.enzo.giacpe.operations.application.port;

import dev.enzo.giacpe.operations.application.ActiveAttentionEntry;
import dev.enzo.giacpe.operations.application.ActiveAttentionFilter;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ActiveAttentionQuery {

    List<ActiveAttentionEntry> list(Optional<UUID> officerScope, ActiveAttentionFilter filter);

    List<PendingReport> pendingReports();

    record PendingReport(UUID incidentId, UUID alertId, UUID cameraId, UUID zoneId, Instant detectedAt) {}
}
