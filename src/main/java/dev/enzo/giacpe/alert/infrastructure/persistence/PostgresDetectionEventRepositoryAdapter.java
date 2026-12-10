package dev.enzo.giacpe.alert.infrastructure.persistence;

import dev.enzo.giacpe.alert.application.port.DetectionEventRepository;
import dev.enzo.giacpe.alert.domain.model.Alert;
import dev.enzo.giacpe.alert.domain.model.DetectionEvent;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

@Repository
public class PostgresDetectionEventRepositoryAdapter implements DetectionEventRepository {

    private static final int EVENT_LOCK_NAMESPACE = 1;
    private static final int SITUATION_LOCK_NAMESPACE = 2;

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
        return jdbc.sql("""
                SELECT event_id, situation_id, kind, sequence, alert_id, camera_id, zone_id,
                       detection_type, priority, detected_at, received_at
                FROM detection_events WHERE event_id = :eventId
                """).param("eventId", eventId)
                .query((row, number) -> new AcceptedEvent(new DetectionEvent(
                                row.getObject("event_id", UUID.class),
                                row.getObject("situation_id", UUID.class),
                                DetectionEvent.Kind.valueOf(row.getString("kind")),
                                row.getLong("sequence"),
                                row.getObject("camera_id", UUID.class),
                                row.getObject("zone_id", UUID.class),
                                row.getString("detection_type"),
                                Alert.Priority.valueOf(row.getString("priority")),
                                row.getObject("detected_at", OffsetDateTime.class).toInstant()),
                        row.getObject("alert_id", UUID.class),
                        row.getObject("received_at", OffsetDateTime.class).toInstant()))
                .optional();
    }

    @Override
    public long lastSequence(UUID situationId) {
        return jdbc.sql("SELECT COALESCE(MAX(sequence), 0) FROM detection_events WHERE situation_id = :situationId")
                .param("situationId", situationId).query(Long.class).single();
    }

    @Override
    public void insertStart(AcceptedEvent accepted, Alert alert, Alert.HistoryEntry history) {
        DetectionEvent event = accepted.event();
        jdbc.sql("""
                INSERT INTO alerts (id, camera_id, zone_id, detected_at, detection_type, max_priority,
                                    status, evidence_available)
                VALUES (:id, :camera, :zone, :detected, :type, :priority, :status, :evidence)
                """).param("id", alert.id()).param("camera", alert.cameraId()).param("zone", alert.zoneId())
                .param("detected", alert.detectedAt().atOffset(ZoneOffset.UTC)).param("type", alert.detectionType())
                .param("priority", alert.maxPriority().name()).param("status", alert.status().name())
                .param("evidence", alert.evidenceAvailable()).update();

        jdbc.sql("""
                INSERT INTO detection_events (event_id, situation_id, kind, sequence, alert_id, camera_id,
                                              zone_id, detection_type, priority, detected_at, received_at)
                VALUES (:event, :situation, :kind, :sequence, :alert, :camera,
                        :zone, :type, :priority, :detected, :received)
                """).param("event", event.eventId()).param("situation", event.situationId())
                .param("kind", event.kind().name()).param("sequence", event.sequence()).param("alert", accepted.alertId())
                .param("camera", event.cameraId()).param("zone", event.zoneId()).param("type", event.detectionType())
                .param("priority", event.priority().name()).param("detected", event.detectedAt().atOffset(ZoneOffset.UTC))
                .param("received", accepted.receivedAt().atOffset(ZoneOffset.UTC)).update();

        jdbc.sql("""
                INSERT INTO alert_history (alert_id, occurred_at, description)
                VALUES (:alert, :occurred, :description)
                """).param("alert", alert.id()).param("occurred", history.occurredAt().atOffset(ZoneOffset.UTC))
                .param("description", history.description()).update();
    }
}
