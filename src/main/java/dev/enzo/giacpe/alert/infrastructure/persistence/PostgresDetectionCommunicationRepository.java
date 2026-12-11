package dev.enzo.giacpe.alert.infrastructure.persistence;

import dev.enzo.giacpe.alert.application.port.DetectionCommunicationRepository;
import dev.enzo.giacpe.shared.application.ApplicationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
class PostgresDetectionCommunicationRepository implements DetectionCommunicationRepository {

    private final JdbcClient jdbc;

    PostgresDetectionCommunicationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Connection> findConnection(UUID cameraId) {
        return jdbc.sql("SELECT deadline, last_interruption_at FROM detection_communication WHERE camera_id = :camera")
                .param("camera", cameraId)
                .query((row, index) -> new Connection(instant(row.getObject("deadline", OffsetDateTime.class)),
                        instant(row.getObject("last_interruption_at", OffsetDateTime.class))))
                .optional();
    }

    @Override
    public void saveConnection(UUID cameraId, Connection connection) {
        jdbc.sql("""
                INSERT INTO detection_communication (camera_id, deadline, last_interruption_at)
                VALUES (:camera, :deadline, :interruption)
                ON CONFLICT (camera_id) DO UPDATE SET deadline = EXCLUDED.deadline,
                    last_interruption_at = EXCLUDED.last_interruption_at
                """).param("camera", cameraId).param("deadline", offset(connection.deadline()))
                .param("interruption", offset(connection.lastInterruptionAt())).update();
    }

    @Override
    public List<UUID> findExpired(Instant now) {
        return jdbc.sql("SELECT camera_id FROM detection_communication WHERE deadline <= :now")
                .param("now", offset(now)).query(UUID.class).list();
    }

    @Override
    public Optional<Outage> findOutage(UUID id) {
        return jdbc.sql("SELECT camera_id, occurred_at, cause FROM detection_communication_outages WHERE id = :id")
                .param("id", id).query((row, index) -> new Outage(id, row.getObject("camera_id", UUID.class),
                        instant(row.getObject("occurred_at", OffsetDateTime.class)), row.getString("cause"))).optional();
    }

    @Override
    public Optional<Instant> findInterruption(UUID situationId) {
        return jdbc.sql("""
                SELECT o.occurred_at FROM interrupted_detection_tracking t
                JOIN detection_communication_outages o ON o.id = t.outage_id
                WHERE t.situation_id = :situation
                """).param("situation", situationId).query(OffsetDateTime.class).optional().map(OffsetDateTime::toInstant);
    }

    @Override
    public List<AffectedTracking> recordInterruption(Outage outage) {
        int inserted = jdbc.sql("""
                INSERT INTO detection_communication_outages (id, camera_id, occurred_at, cause)
                VALUES (:id, :camera, :occurred, :cause)
                ON CONFLICT (id) DO NOTHING
                """).param("id", outage.id()).param("camera", outage.cameraId())
                .param("occurred", offset(outage.occurredAt())).param("cause", outage.cause()).update();
        if (inserted == 0) {
            throw new ApplicationException(ApplicationException.Kind.CONFLICT, "The failure ID already exists");
        }
        return jdbc.sql("""
                INSERT INTO interrupted_detection_tracking (situation_id, alert_id, outage_id)
                SELECT situation_id, alert_id, :outage FROM (
                    SELECT DISTINCT ON (situation_id) situation_id, alert_id, kind
                    FROM detection_events WHERE camera_id = :camera
                    ORDER BY situation_id, sequence DESC
                ) latest
                WHERE kind <> 'FIN_SEGUIMIENTO'
                ON CONFLICT (situation_id) DO NOTHING
                RETURNING situation_id, alert_id
                """).param("camera", outage.cameraId()).param("outage", outage.id())
                .query((row, index) -> new AffectedTracking(row.getObject("situation_id", UUID.class),
                        row.getObject("alert_id", UUID.class))).list();
    }

    private static Instant instant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    private static OffsetDateTime offset(Instant value) {
        return value == null ? null : value.atOffset(ZoneOffset.UTC);
    }
}
