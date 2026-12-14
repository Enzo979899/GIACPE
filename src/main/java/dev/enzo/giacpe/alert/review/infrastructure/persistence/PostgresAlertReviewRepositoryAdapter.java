package dev.enzo.giacpe.alert.review.infrastructure.persistence;

import dev.enzo.giacpe.alert.review.application.port.AlertReviewRepository;
import dev.enzo.giacpe.alert.domain.model.Alert;
import dev.enzo.giacpe.alert.incident.domain.model.Incident;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class PostgresAlertReviewRepositoryAdapter implements AlertReviewRepository {

    private static final String SELECT_ALERT = """
            SELECT id, camera_id, zone_id, detected_at, detection_type, max_priority, status, evidence_available
            FROM alerts
            """;

    private static final RowMapper<Alert> ALERT = (rs, rowNum) -> new Alert(
            rs.getObject("id", UUID.class),
            rs.getObject("camera_id", UUID.class),
            rs.getObject("zone_id", UUID.class),
            rs.getObject("detected_at", OffsetDateTime.class).toInstant(),
            rs.getString("detection_type"),
            Alert.Priority.valueOf(rs.getString("max_priority")),
            Alert.Status.valueOf(rs.getString("status")),
            rs.getBoolean("evidence_available"));

    private final JdbcClient jdbc;

    public PostgresAlertReviewRepositoryAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Alert> findPending() {
        return jdbc.sql(SELECT_ALERT + "WHERE status = 'PENDING' ORDER BY detected_at DESC, id")
                .query(ALERT).list();
    }

    @Override
    public List<Alert> findArchived() {
        return jdbc.sql(SELECT_ALERT + "WHERE archived_at IS NOT NULL ORDER BY archived_at DESC, id")
                .query(ALERT).list();
    }

    @Override
    public Optional<Alert> find(UUID id) {
        return jdbc.sql(SELECT_ALERT + "WHERE id = :id").param("id", id).query(ALERT).optional();
    }

    @Override
    public Optional<Alert> lock(UUID id) {
        return jdbc.sql(SELECT_ALERT + "WHERE id = :id FOR UPDATE").param("id", id).query(ALERT).optional();
    }

    @Override
    public List<Alert.HistoryEntry> history(UUID id) {
        return jdbc.sql("""
                SELECT occurred_at, description FROM alert_history
                WHERE alert_id = :id ORDER BY occurred_at, id
                """).param("id", id)
                .query((rs, rowNum) -> new Alert.HistoryEntry(
                        rs.getObject("occurred_at", OffsetDateTime.class).toInstant(), rs.getString("description")))
                .list();
    }

    @Override
    public void recordDecision(UUID alertId, Alert.Status status, UUID reviewerId, boolean evidenceAvailable,
                               String justification) {
        jdbc.sql("UPDATE alerts SET status = :status WHERE id = :id")
                .param("status", status.name()).param("id", alertId).update();
        jdbc.sql("""
                INSERT INTO audit_events (event_type, actor_user_id, subject_alert_id, details)
                VALUES (:eventType, :actorId, :alertId, jsonb_build_object(
                    'evidenceAvailable', CAST(:evidenceAvailable AS boolean),
                    'justification', CAST(:justification AS text),
                    'previousStatus', 'PENDING', 'newStatus', CAST(:status AS text)))
                """).param("eventType", "ALERT_" + status.name()).param("actorId", reviewerId)
                .param("alertId", alertId).param("status", status.name()).param("evidenceAvailable", evidenceAvailable)
                .param("justification", justification).update();
    }

    @Override
    public void openIncident(Incident incident, UUID reviewerId) {
        jdbc.sql("""
                INSERT INTO incidents (id, alert_id, camera_id, zone_id, max_priority, status)
                VALUES (:id, :alertId, :cameraId, :zoneId, :maxPriority, :status)
                """).param("id", incident.id()).param("alertId", incident.alertId())
                .param("cameraId", incident.cameraId()).param("zoneId", incident.zoneId())
                .param("maxPriority", incident.maxPriority().name()).param("status", incident.status().name())
                .update();
        jdbc.sql("""
                INSERT INTO audit_events (event_type, actor_user_id, subject_incident_id, details)
                VALUES ('INCIDENT_OPENED', :actorId, :incidentId, jsonb_build_object('newStatus', 'OPEN'))
                """).param("actorId", reviewerId).param("incidentId", incident.id()).update();
    }
}
