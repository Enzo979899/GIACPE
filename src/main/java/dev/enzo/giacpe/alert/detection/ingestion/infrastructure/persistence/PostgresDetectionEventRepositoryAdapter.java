package dev.enzo.giacpe.alert.detection.ingestion.infrastructure.persistence;

import dev.enzo.giacpe.alert.detection.ingestion.application.port.DetectionEventRepository;
import dev.enzo.giacpe.alert.domain.model.Alert;
import dev.enzo.giacpe.alert.incident.domain.model.Incident;
import dev.enzo.giacpe.alert.detection.ingestion.domain.model.DetectionEvent;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static dev.enzo.giacpe.alert.incident.infrastructure.persistence.PostgresIncidentRowMapper.INCIDENT;

@Repository
public class PostgresDetectionEventRepositoryAdapter implements DetectionEventRepository {

    private static final int EVENT_LOCK_NAMESPACE = 1;
    private static final int SITUATION_LOCK_NAMESPACE = 2;

    private static final String SELECT_EVENT = """
            SELECT event_id, situation_id, kind, sequence, alert_id, camera_id,
                     detection_type, priority, detected_at, received_at, official_priority, end_reason, recovered,
                     previous_max_priority, ai_report, ai_report_fingerprint
            FROM detection_events
            """;

    private static final RowMapper<AcceptedEvent> ACCEPTED_EVENT = (row, number) ->
            new AcceptedEvent(new DetectionEvent(
                    row.getObject("event_id", UUID.class),
                    row.getObject("situation_id", UUID.class),
                    DetectionEvent.Kind.valueOf(row.getString("kind")),
                    row.getLong("sequence"),
                    row.getObject("camera_id", UUID.class),
                    row.getString("detection_type"),
                    readPriority(row.getString("priority")),
                    row.getObject("detected_at", OffsetDateTime.class).toInstant(),
                    row.getString("end_reason"), row.getBoolean("recovered"), row.getString("ai_report")),
                    row.getObject("alert_id", UUID.class),
                    row.getObject("received_at", OffsetDateTime.class).toInstant(),
                    readPriority(row.getString("official_priority")),
                    readPriority(row.getString("previous_max_priority")),
                    row.getString("ai_report_fingerprint"));

    private final JdbcClient jdbc;

    public PostgresDetectionEventRepositoryAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void lockEventAndSituation(UUID eventId, UUID situationId) {
        lock(EVENT_LOCK_NAMESPACE, eventId);
        lock(SITUATION_LOCK_NAMESPACE, situationId);
    }

    private void lock(int namespace, UUID id) {
        jdbc.sql("SELECT pg_advisory_xact_lock(:namespace, hashtext(:id))")
                .param("namespace", namespace).param("id", id.toString())
                .query((row, number) -> Boolean.TRUE).single();
    }

    @Override
    public Optional<AcceptedEvent> findByEventId(UUID eventId) {
        return jdbc.sql(SELECT_EVENT + "WHERE event_id = :eventId")
                .param("eventId", eventId).query(ACCEPTED_EVENT).optional();
    }

    @Override
    public Optional<AcceptedEvent> findLatest(UUID situationId) {
        return jdbc.sql(SELECT_EVENT + "WHERE situation_id = :situationId ORDER BY sequence DESC LIMIT 1")
                .param("situationId", situationId).query(ACCEPTED_EVENT).optional();
    }

    @Override
    public void insertStart(AcceptedEvent accepted, Alert alert, Alert.HistoryEntry history) {
        jdbc.sql("""
                INSERT INTO alerts (id, camera_id, detected_at, detection_type, max_priority,
                                    status, evidence_available, ai_report)
                VALUES (:id, :camera, :detected, :type, :priority, :status, :evidence, :aiReport)
                """).param("id", alert.id()).param("camera", alert.cameraId())
                .param("detected", alert.detectedAt().atOffset(ZoneOffset.UTC)).param("type", alert.detectionType())
                .param("priority", alert.maxPriority().name()).param("status", alert.status().name())
                .param("evidence", alert.evidenceAvailable()).param("aiReport", alert.aiReport()).update();

        append(accepted, history);
    }

    @Override
    public void markEvidenceAvailable(UUID alertId) {
        jdbc.sql("UPDATE alerts SET evidence_available = true WHERE id = :id")
                .param("id", alertId).update();
    }

    @Override
    public void append(AcceptedEvent accepted, Alert.HistoryEntry history) {
        DetectionEvent event = accepted.event();
        jdbc.sql("""
                INSERT INTO detection_events (event_id, situation_id, kind, sequence, alert_id, camera_id,
                                              detection_type, priority, detected_at, received_at,
                                              official_priority, end_reason, recovered, previous_max_priority, ai_report,
                                              ai_report_fingerprint)
                VALUES (:event, :situation, :kind, :sequence, :alert, :camera,
                        :type, :priority, :detected, :received, :officialPriority, :endReason,
                        :recovered, :previousMaxPriority, :aiReport, :aiReportFingerprint)
                """).param("event", event.eventId()).param("situation", event.situationId())
                .param("kind", event.kind().name()).param("sequence", event.sequence()).param("alert", accepted.alertId())
                .param("camera", event.cameraId()).param("type", event.detectionType())
                .param("priority", priorityName(event.reportedPriority())).param("detected", event.detectedAt().atOffset(ZoneOffset.UTC))
                .param("received", accepted.receivedAt().atOffset(ZoneOffset.UTC))
                .param("officialPriority", priorityName(accepted.officialPriority()))
                .param("endReason", event.endReason()).param("recovered", event.recovered())
                .param("previousMaxPriority", priorityName(accepted.previousMaxPriority()))
                .param("aiReport", event.aiReport())
                .param("aiReportFingerprint", accepted.aiReportFingerprint() == null
                        ? DetectionEvent.aiReportFingerprint(event.aiReport()) : accepted.aiReportFingerprint())
                .update();

        jdbc.sql("""
                INSERT INTO alert_history (alert_id, occurred_at, description)
                VALUES (:alert, :occurred, :description)
                """).param("alert", accepted.alertId()).param("occurred", history.occurredAt().atOffset(ZoneOffset.UTC))
                .param("description", history.description()).update();
    }

    @Override
    public Optional<Incident> raisePriority(UUID alertId, Alert.Priority priority) {
        jdbc.sql("UPDATE alerts SET max_priority = :priority WHERE id = :id")
                .param("priority", priority.name()).param("id", alertId).update();
        return jdbc.sql("""
                UPDATE incidents SET max_priority = :priority WHERE alert_id = :id
                RETURNING id, alert_id, camera_id, max_priority, status, responsible_officer_id
                """)
                .param("priority", priority.name()).param("id", alertId)
                .query(INCIDENT).optional();
    }

    private static Alert.Priority readPriority(String priority) {
        return priority == null ? null : Alert.Priority.valueOf(priority);
    }

    private static String priorityName(Alert.Priority priority) {
        return priority == null ? null : priority.name();
    }
}
