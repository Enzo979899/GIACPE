package dev.enzo.giacpe.alert.casehistory.infrastructure.persistence;

import dev.enzo.giacpe.alert.casehistory.application.port.CaseArchiveRepository;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
class PostgresCaseArchiveRepository implements CaseArchiveRepository {

    private final JdbcClient jdbc;

    PostgresCaseArchiveRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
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
