package dev.enzo.giacpe.alert.infrastructure.persistence;

import dev.enzo.giacpe.alert.application.port.EvidenceRepository;
import dev.enzo.giacpe.alert.domain.model.InitialEvidence;
import dev.enzo.giacpe.alert.domain.model.InitialEvidence.Failure;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
class PostgresEvidenceRepository implements EvidenceRepository {

    private static final String SELECT_BY_ALERT = """
            SELECT e.id, d.event_id, d.situation_id, d.camera_id, d.detected_at,
                   e.media_type, e.size_bytes, e.failure
            FROM initial_evidence e
            JOIN detection_events d ON d.event_id = e.event_id
            WHERE d.alert_id = :alertId AND d.kind = 'INICIO'
            """;

    private static final RowMapper<InitialEvidence> EVIDENCE = (row, number) -> {
        String failure = row.getString("failure");
        return new InitialEvidence(row.getObject("id", UUID.class), row.getObject("event_id", UUID.class),
                row.getObject("situation_id", UUID.class), row.getObject("camera_id", UUID.class),
                row.getObject("detected_at", OffsetDateTime.class).toInstant(), row.getString("media_type"),
                row.getObject("size_bytes", Integer.class), failure == null ? null : Failure.valueOf(failure));
    };

    private final JdbcClient jdbc;

    PostgresEvidenceRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(InitialEvidence evidence) {
        boolean available = evidence.failure() == null;
        jdbc.sql("""
                INSERT INTO initial_evidence (id, event_id, evidence_type, media_id, media_type, size_bytes, failure)
                VALUES (:id, :eventId, :type, :mediaId, :mediaType, :size, :failure)
                """).param("id", evidence.id()).param("eventId", evidence.eventId())
                .param("type", evidence.type().name()).param("mediaId", available ? evidence.id() : null)
                .param("mediaType", evidence.mediaType()).param("size", evidence.sizeBytes())
                .param("failure", available ? null : evidence.failure().name()).update();
    }

    @Override
    public List<InitialEvidence> findByAlert(UUID alertId) {
        return jdbc.sql(SELECT_BY_ALERT).param("alertId", alertId).query(EVIDENCE).list();
    }

    @Override
    public Optional<InitialEvidence> findByAlertAndId(UUID alertId, UUID evidenceId) {
        return jdbc.sql(SELECT_BY_ALERT + "AND e.id = :id")
                .param("alertId", alertId).param("id", evidenceId).query(EVIDENCE).optional();
    }
}
