package dev.enzo.giacpe.alert.evidence.infrastructure.persistence;

import dev.enzo.giacpe.alert.evidence.application.port.EvidenceRepository;
import dev.enzo.giacpe.alert.evidence.domain.model.DetectionEvidence;
import dev.enzo.giacpe.alert.evidence.domain.model.DetectionEvidence.Failure;
import dev.enzo.giacpe.alert.evidence.domain.model.DetectionEvidence.Type;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
class PostgresEvidenceRepository implements EvidenceRepository {

    private static final String SELECT = """
            SELECT e.id, d.event_id, d.situation_id, d.camera_id, d.detected_at,
                   e.evidence_type, e.media_type, e.size_bytes, e.failure, e.suppressed_at, e.storage_key
            FROM detection_evidence e
            JOIN detection_events d ON d.event_id = e.event_id
            """;

    private static final RowMapper<DetectionEvidence> EVIDENCE = (row, number) -> {
        String failure = row.getString("failure");
        var suppressed = row.getObject("suppressed_at", OffsetDateTime.class);
        return new DetectionEvidence(row.getObject("id", UUID.class), row.getObject("event_id", UUID.class),
                row.getObject("situation_id", UUID.class), row.getObject("camera_id", UUID.class),
                row.getObject("detected_at", OffsetDateTime.class).toInstant(),
                Type.valueOf(row.getString("evidence_type")), row.getString("media_type"),
                row.getObject("size_bytes", Integer.class), failure == null ? null : Failure.valueOf(failure),
                suppressed == null ? null : suppressed.toInstant(), row.getString("storage_key"));
    };

    private final JdbcClient jdbc;

    PostgresEvidenceRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(DetectionEvidence evidence) {
        jdbc.sql("""
                INSERT INTO detection_evidence (id, event_id, evidence_type, media_id, storage_key, media_type, size_bytes, failure)
                VALUES (:id, :eventId, :type, NULL, :storageKey, :mediaType, :size, :failure)
                ON CONFLICT (event_id, evidence_type) DO UPDATE SET
                    media_id = NULL, storage_key = EXCLUDED.storage_key, media_type = EXCLUDED.media_type,
                    size_bytes = EXCLUDED.size_bytes, failure = EXCLUDED.failure
                """).param("id", evidence.id()).param("eventId", evidence.eventId())
                .param("type", evidence.type().name()).param("storageKey", evidence.storageKey())
                .param("mediaType", evidence.mediaType()).param("size", evidence.sizeBytes())
                .param("failure", evidence.failure() == null ? null : evidence.failure().name()).update();
    }

    @Override
    public Optional<DetectionEvidence> findByEventAndType(UUID eventId, Type type) {
        return jdbc.sql(SELECT + "WHERE d.event_id = :eventId AND e.evidence_type = :type")
                .param("eventId", eventId).param("type", type.name()).query(EVIDENCE).optional();
    }

    @Override
    public List<DetectionEvidence> findByAlert(UUID alertId) {
        return jdbc.sql(SELECT + "WHERE d.alert_id = :alertId ORDER BY d.sequence, e.evidence_type")
                .param("alertId", alertId).query(EVIDENCE).list();
    }

    @Override
    public Optional<DetectionEvidence> findByAlertAndId(UUID alertId, UUID evidenceId) {
        return jdbc.sql(SELECT + "WHERE d.alert_id = :alertId AND e.id = :id")
                .param("alertId", alertId).param("id", evidenceId).query(EVIDENCE).optional();
    }

    @Override
    public void suppress(UUID alertId, DetectionEvidence entry, UUID actorId, String reason) {
        jdbc.sql("""
                WITH suppressed AS (
                    UPDATE detection_evidence SET media_id = NULL, storage_key = NULL, suppressed_at = clock_timestamp()
                    WHERE id = :id
                    RETURNING id, event_id, evidence_type, suppressed_at
                )
                INSERT INTO audit_events (event_type, actor_user_id, subject_alert_id, occurred_at, details)
                SELECT 'EVIDENCE_SUPPRESSED', :actor, :alert, suppressed_at,
                       jsonb_build_object('evidenceId', id, 'eventId', event_id, 'type', evidence_type,
                                          'reason', CAST(:reason AS text))
                FROM suppressed
                """).param("id", entry.id()).param("actor", actorId).param("alert", alertId)
                .param("reason", reason).update();
        jdbc.sql("""
                UPDATE alerts SET evidence_available = EXISTS (
                    SELECT 1 FROM detection_evidence e
                    JOIN detection_events d ON d.event_id = e.event_id
                    WHERE d.alert_id = :alert AND (e.media_id IS NOT NULL OR e.storage_key IS NOT NULL)
                ) WHERE id = :alert
                """).param("alert", alertId).update();
    }
}
