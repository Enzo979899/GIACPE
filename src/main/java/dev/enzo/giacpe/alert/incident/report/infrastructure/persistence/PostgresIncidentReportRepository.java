package dev.enzo.giacpe.alert.incident.report.infrastructure.persistence;

import dev.enzo.giacpe.alert.incident.report.application.IncidentReport;
import dev.enzo.giacpe.alert.incident.report.application.port.IncidentReportRepository;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

@Repository
public class PostgresIncidentReportRepository implements IncidentReportRepository {

    private static final RowMapper<IncidentReport> REPORT = (row, index) -> new IncidentReport(
            row.getObject("incident_id", UUID.class), row.getObject("author_id", UUID.class),
            row.getString("content"), row.getObject("completed_at", OffsetDateTime.class).toInstant());

    private final JdbcClient jdbc;

    public PostgresIncidentReportRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<IncidentReport> find(UUID incidentId) {
        return jdbc.sql("""
                SELECT incident_id, author_id, content, completed_at FROM incident_reports
                WHERE incident_id = :incidentId
                """).param("incidentId", incidentId).query(REPORT).optional();
    }

    @Override
    public IncidentReport complete(UUID incidentId, UUID authorId, String content) {
        return jdbc.sql("""
                WITH completed AS (
                    INSERT INTO incident_reports (incident_id, author_id, content)
                    VALUES (:incidentId, :authorId, :content)
                    RETURNING incident_id, author_id, content, completed_at
                ), audited AS (
                    INSERT INTO audit_events (event_type, actor_user_id, subject_incident_id, occurred_at, details)
                    SELECT 'INCIDENT_REPORT_COMPLETED', author_id, incident_id, completed_at,
                           jsonb_build_object('previousStatus', 'PENDING', 'newStatus', 'COMPLETED')
                    FROM completed
                )
                SELECT incident_id, author_id, content, completed_at FROM completed
                """).param("incidentId", incidentId).param("authorId", authorId).param("content", content)
                .query(REPORT).single();
    }
}
