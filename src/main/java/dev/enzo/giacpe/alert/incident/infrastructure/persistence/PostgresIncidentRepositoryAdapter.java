package dev.enzo.giacpe.alert.incident.infrastructure.persistence;

import dev.enzo.giacpe.alert.incident.activation.application.port.IncidentActivationRepository;
import dev.enzo.giacpe.alert.incident.assignment.application.port.IncidentAssignmentRepository;
import dev.enzo.giacpe.alert.incident.application.port.IncidentQuery;
import dev.enzo.giacpe.alert.incident.resolution.application.port.IncidentResolutionRepository;
import dev.enzo.giacpe.alert.incident.report.application.IncidentReport.Status;
import dev.enzo.giacpe.alert.incident.domain.model.Incident;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static dev.enzo.giacpe.alert.incident.infrastructure.persistence.PostgresIncidentRowMapper.INCIDENT;

@Repository
public class PostgresIncidentRepositoryAdapter implements IncidentActivationRepository, IncidentAssignmentRepository,
        IncidentQuery, IncidentResolutionRepository {

    private static final String SELECT_VIEW = """
            SELECT i.*, a.ai_report,
                   EXISTS (SELECT 1 FROM incident_reports r WHERE r.incident_id = i.id) AS has_report
            FROM incidents i JOIN alerts a ON a.id = i.alert_id
            """;

    private static final RowMapper<View> VIEW = (row, index) -> {
        Incident incident = INCIDENT.mapRow(row, index);
        Status reportStatus = null;
        if (incident.status() == Incident.Status.RESOLVED) {
            reportStatus = row.getBoolean("has_report") ? Status.COMPLETED : Status.PENDING;
        }
        return new View(incident, reportStatus, row.getString("ai_report"));
    };

    private final JdbcClient jdbc;

    public PostgresIncidentRepositoryAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Incident> lock(UUID incidentId) {
        return jdbc.sql("""
                SELECT id, alert_id, camera_id, max_priority, status, responsible_officer_id
                FROM incidents WHERE id = :id FOR UPDATE
                """).param("id", incidentId).query(INCIDENT).optional();
    }

    @Override
    public Incident recordActivation(Incident incident, UUID actorId) {
        Incident activated = jdbc.sql("""
                UPDATE incidents SET status = :newStatus
                WHERE id = :id AND status = :previousStatus
                RETURNING id, alert_id, camera_id, max_priority, status, responsible_officer_id
                """).param("id", incident.id())
                .param("newStatus", Incident.Status.IN_PROGRESS.name())
                .param("previousStatus", incident.status().name())
                .query(INCIDENT).single();
        jdbc.sql("""
                INSERT INTO audit_events (event_type, actor_user_id, subject_incident_id, details)
                VALUES ('INCIDENT_ACTIVATED', :actorId, :incidentId, jsonb_build_object(
                    'previousStatus', CAST(:previousStatus AS text), 'newStatus', CAST(:newStatus AS text)))
                """).param("actorId", actorId).param("incidentId", incident.id())
                .param("previousStatus", incident.status().name()).param("newStatus", activated.status().name())
                .update();
        return activated;
    }

    @Override
    public List<Incident> lockActiveAssignments(UUID officerId) {
        return jdbc.sql("""
                SELECT id, alert_id, camera_id, max_priority, status, responsible_officer_id
                FROM incidents WHERE responsible_officer_id = :officerId AND status IN ('OPEN', 'IN_PROGRESS')
                ORDER BY id FOR UPDATE
                """).param("officerId", officerId).query(INCIDENT).list();
    }

    @Override
    public Incident recordAssignment(Incident incident, UUID officerId, UUID actorId) {
        Incident assigned = jdbc.sql("""
                UPDATE incidents SET responsible_officer_id = :officerId
                WHERE id = :id
                RETURNING id, alert_id, camera_id, max_priority, status, responsible_officer_id
                """).param("id", incident.id()).param("officerId", officerId).query(INCIDENT).single();
        String eventType = "INCIDENT_OFFICER_ASSIGNED";
        if (officerId == null) {
            eventType = "INCIDENT_OFFICER_REMOVED";
        } else if (incident.responsibleOfficerId() != null) {
            eventType = "INCIDENT_OFFICER_REASSIGNED";
        }
        jdbc.sql("""
                INSERT INTO audit_events (event_type, actor_user_id, subject_incident_id, details)
                VALUES (:eventType, :actorId, :incidentId, jsonb_build_object(
                    'previousResponsibleOfficerId', CAST(:previousOfficerId AS text),
                    'responsibleOfficerId', CAST(:officerId AS text)))
                """).param("eventType", eventType).param("actorId", actorId).param("incidentId", incident.id())
                .param("previousOfficerId", incident.responsibleOfficerId())
                .param("officerId", officerId).update();
        return assigned;
    }

    @Override
    public boolean hasExceptionalClosurePermission(UUID actorId) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM exceptional_incident_closure_grants WHERE user_id = :actor)
                """).param("actor", actorId).query(Boolean.class).single();
    }

    @Override
    public void recordResolution(Incident incident, UUID actorId, UUID approvedRequestId, String exceptionalReason) {
        jdbc.sql("""
                WITH resolved AS (
                    UPDATE incidents SET status = 'RESOLVED'
                    WHERE id = :id AND status = :previousStatus
                    RETURNING id
                )
                INSERT INTO audit_events (event_type, actor_user_id, subject_incident_id, details)
                SELECT 'INCIDENT_RESOLVED', :actor, id, jsonb_build_object(
                    'previousStatus', CAST(:previousStatus AS text), 'newStatus', 'RESOLVED',
                    'mode', CAST(:mode AS text), 'reason', CAST(:reason AS text),
                    'resolutionRequestId', CAST(:requestId AS uuid), 'humanReportStatus', 'PENDING')
                FROM resolved
                """).param("id", incident.id()).param("previousStatus", incident.status().name())
                .param("actor", actorId).param("mode", approvedRequestId == null ? "EXCEPTIONAL" : "NORMAL")
                .param("requestId", approvedRequestId).param("reason", exceptionalReason).update();
    }

    @Override
    public List<View> list(Optional<UUID> officerScope, boolean archived) {
        return jdbc.sql(SELECT_VIEW + """
                WHERE (a.archived_at IS NOT NULL) = :archived
                  AND (CAST(:officerId AS uuid) IS NULL OR i.responsible_officer_id = :officerId)
                ORDER BY a.archived_at DESC, i.id
                """).param("archived", archived).param("officerId", officerScope.orElse(null)).query(VIEW).list();
    }

    @Override
    public Optional<View> find(UUID incidentId, Optional<UUID> officerScope) {
        return jdbc.sql(SELECT_VIEW + """
                WHERE i.id = :id
                AND (CAST(:officerId AS uuid) IS NULL OR i.responsible_officer_id = :officerId)
                """).param("id", incidentId).param("officerId", officerScope.orElse(null)).query(VIEW).optional();
    }
}
