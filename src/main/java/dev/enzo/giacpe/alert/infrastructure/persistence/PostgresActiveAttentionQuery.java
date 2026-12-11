package dev.enzo.giacpe.alert.infrastructure.persistence;

import dev.enzo.giacpe.alert.application.ActiveAttentionEntry;
import dev.enzo.giacpe.alert.application.port.ActiveAttentionQuery;
import dev.enzo.giacpe.alert.domain.model.Alert;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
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
    public List<ActiveAttentionEntry> list(Optional<UUID> officerScope) {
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
                ORDER BY CASE max_priority WHEN 'HIGH' THEN 0 WHEN 'MEDIUM' THEN 1 ELSE 2 END,
                         detected_at, type, id
                """)
                .param("officer", officerScope.orElse(null))
                .query((row, index) -> new ActiveAttentionEntry(
                        row.getObject("id", UUID.class),
                        ActiveAttentionEntry.Type.valueOf(row.getString("type")),
                        ActiveAttentionEntry.Status.valueOf(row.getString("status")),
                        Alert.Priority.valueOf(row.getString("max_priority")),
                        row.getObject("detected_at", OffsetDateTime.class).toInstant(),
                        row.getObject("camera_id", UUID.class),
                        row.getObject("zone_id", UUID.class),
                        row.getObject("responsible_officer_id", UUID.class)))
                .list();
    }
}
