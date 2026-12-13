package dev.enzo.giacpe.operations.infrastructure.persistence;

import dev.enzo.giacpe.operations.application.ActiveAttentionEntry.Priority;
import dev.enzo.giacpe.operations.application.ActiveAttentionEntry;
import dev.enzo.giacpe.operations.application.ActiveAttentionFilter;
import dev.enzo.giacpe.operations.application.port.ActiveAttentionQuery;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
class PostgresActiveAttentionQuery implements ActiveAttentionQuery {

    private final JdbcClient jdbc;

    PostgresActiveAttentionQuery(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<ActiveAttentionEntry> list(Optional<UUID> officerScope, ActiveAttentionFilter filter) {
        return jdbc.sql("""
                SELECT id, type, status, max_priority, detected_at, camera_id, zone_id, responsible_officer_id
                FROM (
                    SELECT a.id, 'ALERT' AS type, a.status, a.max_priority, a.detected_at,
                           a.camera_id, a.zone_id, NULL::uuid AS responsible_officer_id
                    FROM alerts a
                    WHERE a.status = 'PENDING' AND CAST(:officer AS uuid) IS NULL
                    UNION ALL
                    SELECT i.id, 'INCIDENT', i.status, i.max_priority, a.detected_at,
                           i.camera_id, i.zone_id, i.responsible_officer_id
                    FROM incidents i JOIN alerts a ON a.id = i.alert_id
                    WHERE i.status IN ('OPEN', 'IN_PROGRESS')
                      AND (CAST(:officer AS uuid) IS NULL OR i.responsible_officer_id = :officer)
                ) active
                WHERE (CAST(:type AS text) IS NULL OR type = :type)
                  AND (CAST(:priority AS text) IS NULL OR max_priority = :priority)
                  AND (CAST(:status AS text) IS NULL OR status = :status)
                  AND (CAST(:zone AS uuid) IS NULL OR zone_id = :zone)
                  AND (CAST(:camera AS uuid) IS NULL OR camera_id = :camera)
                  AND (CAST(:from AS timestamptz) IS NULL OR detected_at >= :from)
                  AND (CAST(:to AS timestamptz) IS NULL OR detected_at < :to)
                ORDER BY CASE max_priority WHEN 'HIGH' THEN 0 WHEN 'MEDIUM' THEN 1 ELSE 2 END,
                         detected_at, type, id
                """)
                .param("officer", officerScope.orElse(null))
                .param("type", name(filter.type()))
                .param("priority", name(filter.maxPriority()))
                .param("status", name(filter.status()))
                .param("zone", filter.zoneId())
                .param("camera", filter.cameraId())
                .param("from", timestamp(filter.from()))
                .param("to", timestamp(filter.to()))
                .query((row, index) -> new ActiveAttentionEntry(
                        row.getObject("id", UUID.class),
                        ActiveAttentionEntry.Type.valueOf(row.getString("type")),
                        ActiveAttentionEntry.Status.valueOf(row.getString("status")),
                        Priority.valueOf(row.getString("max_priority")),
                        row.getObject("detected_at", OffsetDateTime.class).toInstant(),
                        row.getObject("camera_id", UUID.class),
                        row.getObject("zone_id", UUID.class),
                        row.getObject("responsible_officer_id", UUID.class)))
                .list();
    }

    @Override
    public List<PendingReport> pendingReports() {
        return jdbc.sql("""
                SELECT i.id, i.alert_id, i.camera_id, i.zone_id, a.detected_at
                FROM incidents i JOIN alerts a ON a.id = i.alert_id
                WHERE i.status = 'RESOLVED'
                  AND NOT EXISTS (SELECT 1 FROM incident_reports r WHERE r.incident_id = i.id)
                ORDER BY a.detected_at, i.id
                """).query((row, index) -> new PendingReport(
                        row.getObject("id", UUID.class),
                        row.getObject("alert_id", UUID.class),
                        row.getObject("camera_id", UUID.class),
                        row.getObject("zone_id", UUID.class),
                        row.getObject("detected_at", OffsetDateTime.class).toInstant()))
                .list();
    }

    private static String name(Enum<?> value) {
        return value == null ? null : value.name();
    }

    private static OffsetDateTime timestamp(Instant value) {
        return value == null ? null : value.atOffset(ZoneOffset.UTC);
    }
}
