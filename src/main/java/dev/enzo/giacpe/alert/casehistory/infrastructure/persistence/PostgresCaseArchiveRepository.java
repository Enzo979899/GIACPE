package dev.enzo.giacpe.alert.casehistory.infrastructure.persistence;

import dev.enzo.giacpe.alert.casehistory.application.ArchiveCase;
import dev.enzo.giacpe.alert.casehistory.application.ArchiveCaseFilter;
import dev.enzo.giacpe.alert.casehistory.application.port.CaseArchiveRepository;
import dev.enzo.giacpe.alert.domain.model.Alert.Priority;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
class PostgresCaseArchiveRepository implements CaseArchiveRepository {

    private final JdbcClient jdbc;

    PostgresCaseArchiveRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<ArchiveCase> list(boolean archived, Optional<UUID> officerScope, ArchiveCaseFilter filter) {
        return jdbc.sql("""
                SELECT * FROM (
                    SELECT COALESCE(i.id, a.id) AS id, a.id AS alert_id,
                           CASE WHEN i.id IS NULL THEN 'ALERT' ELSE 'INCIDENT' END AS type,
                           COALESCE(i.status, a.status) AS status, a.detected_at, a.detection_type,
                           COALESCE(i.max_priority, a.max_priority) AS max_priority, a.archived_at
                    FROM alerts a LEFT JOIN incidents i ON i.alert_id = a.id
                    WHERE (a.archived_at IS NOT NULL) = :archived
                      AND (CAST(:officer AS uuid) IS NULL OR i.responsible_officer_id = :officer)
                      AND (i.status = 'RESOLVED' OR (i.id IS NULL AND a.status = 'DISCARDED'))
                ) cases
                WHERE (CAST(:type AS text) IS NULL OR type = :type)
                  AND (CAST(:status AS text) IS NULL OR status = :status)
                  AND (CAST(:detectionType AS text) IS NULL OR detection_type = :detectionType)
                  AND (CAST(:priority AS text) IS NULL OR max_priority = :priority)
                  AND (CAST(:from AS timestamptz) IS NULL OR detected_at >= :from)
                  AND (CAST(:to AS timestamptz) IS NULL OR detected_at < :to)
                ORDER BY detected_at DESC, type, id
                """).param("archived", archived)
                .param("officer", officerScope.orElse(null))
                .param("type", name(filter.type()))
                .param("status", name(filter.status()))
                .param("detectionType", filter.detectionType())
                .param("priority", name(filter.priority()))
                .param("from", timestamp(filter.from()))
                .param("to", timestamp(filter.to()))
                .query((row, index) -> {
                    var archivedAt = row.getObject("archived_at", OffsetDateTime.class);
                    return new ArchiveCase(row.getObject("id", UUID.class), row.getObject("alert_id", UUID.class),
                            ArchiveCase.Type.valueOf(row.getString("type")),
                            ArchiveCase.Status.valueOf(row.getString("status")),
                            row.getObject("detected_at", OffsetDateTime.class).toInstant(),
                            row.getString("detection_type"), Priority.valueOf(row.getString("max_priority")),
                            archivedAt == null ? null : archivedAt.toInstant());
                }).list();
    }

    private static String name(Enum<?> value) {
        return value == null ? null : value.name();
    }

    private static OffsetDateTime timestamp(Instant value) {
        return value == null ? null : value.atOffset(ZoneOffset.UTC);
    }

    @Override
    public boolean hasResolvedIncident(UUID alertId) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM incidents WHERE alert_id = :alertId AND status = 'RESOLVED')
                """).param("alertId", alertId).query(Boolean.class).single();
    }

    @Override
    public void recordArchive(UUID alertId, UUID actorId) {
        jdbc.sql("""
                WITH archived AS (
                    UPDATE alerts SET archived_at = clock_timestamp()
                    WHERE id = :alertId AND archived_at IS NULL
                    RETURNING id, status, archived_at
                )
                INSERT INTO audit_events (event_type, actor_user_id, subject_alert_id, occurred_at, details)
                SELECT 'CASE_ARCHIVED', :actorId, a.id, a.archived_at,
                       jsonb_build_object('alertStatus', a.status, 'incidentId', i.id, 'incidentStatus', i.status)
                FROM archived a LEFT JOIN incidents i ON i.alert_id = a.id
                """).param("alertId", alertId).param("actorId", actorId).update();
    }
}
