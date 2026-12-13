package dev.enzo.giacpe.alert.infrastructure.persistence;

import dev.enzo.giacpe.alert.application.port.IncidentActivationRepository;
import dev.enzo.giacpe.alert.application.port.IncidentAssignmentRepository;
import dev.enzo.giacpe.alert.application.port.IncidentQuery;
import dev.enzo.giacpe.alert.application.port.IncidentResolutionRepository;
import dev.enzo.giacpe.alert.application.IncidentReport.Status;
import dev.enzo.giacpe.alert.domain.model.Alert;
import dev.enzo.giacpe.alert.domain.model.Incident;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class PostgresIncidentRepositoryAdapter implements IncidentActivationRepository, IncidentAssignmentRepository,
        IncidentQuery, IncidentResolutionRepository {

    static final RowMapper<Incident> INCIDENT = (rs, rowNum) -> new Incident(
            rs.getObject("id", UUID.class),
            rs.getObject("alert_id", UUID.class),
            rs.getObject("camera_id", UUID.class),
            rs.getObject("zone_id", UUID.class),
            Alert.Priority.valueOf(rs.getString("max_priority")),
            Incident.Status.valueOf(rs.getString("status")),
            rs.getObject("responsible_officer_id", UUID.class));

    private static final String SELECT_VIEW = """
            SELECT i.*, EXISTS (SELECT 1 FROM incident_reports r WHERE r.incident_id = i.id) AS has_report
            FROM incidents i
            """;

    private static final RowMapper<View> VIEW = (row, index) -> {
        Incident incident = INCIDENT.mapRow(row, index);
        Status reportStatus = null;
        if (incident.status() == Incident.Status.RESOLVED) {
            reportStatus = row.getBoolean("has_report") ? Status.COMPLETED : Status.PENDING;
        }
        return new View(incident, reportStatus);
    };

    private final JdbcClient jdbc;

    public PostgresIncidentRepositoryAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Incident> lock(UUID incidentId) {
        return jdbc.sql("""
                SELECT id, alert_id, camera_id, zone_id, max_priority, status, responsible_officer_id
                FROM incidents WHERE id = :id FOR UPDATE
                """).param("id", incidentId).query(INCIDENT).optional();
    }

    @Override
    public Incident recordActivation(Incident incident, UUID actorId) {
        Incident activated = jdbc.sql("""
                UPDATE incidents SET status = :newStatus
                WHERE id = :id AND status = :previousStatus
                RETURNING id, alert_id, camera_id, zone_id, max_priority, status, responsible_officer_id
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
                SELECT id, alert_id, camera_id, zone_id, max_priority, status, responsible_officer_id
                FROM incidents WHERE responsible_officer_id = :officerId AND status IN ('OPEN', 'IN_PROGRESS')
                ORDER BY id FOR UPDATE
                """).param("officerId", officerId).query(INCIDENT).list();
    }

    @Override
    public Incident recordAssignment(Incident incident, UUID officerId, UUID actorId) {
        Incident assigned = jdbc.sql("""
                UPDATE incidents SET responsible_officer_id = :officerId
                WHERE id = :id
                RETURNING id, alert_id, camera_id, zone_id, max_priority, status, responsible_officer_id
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
                JOIN alerts a ON a.id = i.alert_id
                WHERE (a.archived_at IS NOT NULL) = :archived
                  AND (CAST(:officerId AS uuid) IS NULL OR i.responsible_officer_id = :officerId)
                ORDER BY a.archived_at DESC, i.id
                """).param("archived", archived).param("officerId", officerScope.orElse(null)).query(VIEW).list();
    }

    @Override
    public Optional<View> find(UUID incidentId, Optional<UUID> officerScope) {
        return jdbc.sql(SELECT_VIEW + """
                WHERE id = :id
                AND (CAST(:officerId AS uuid) IS NULL OR responsible_officer_id = :officerId)
                """).param("id", incidentId).param("officerId", officerScope.orElse(null)).query(VIEW).optional();
    }
}
