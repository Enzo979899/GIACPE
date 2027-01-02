package dev.enzo.giacpe.facility.infrastructure.persistence;

import dev.enzo.giacpe.facility.application.port.CameraRepository;
import dev.enzo.giacpe.facility.domain.model.Camera;
import dev.enzo.giacpe.facility.domain.model.CameraStatus;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class PostgresCameraRepositoryAdapter implements CameraRepository {

    private static final String SELECT_CAMERA = "SELECT id, technical_reference, status, video_reference, ingestion_token_hash FROM cameras WHERE TRUE";
    private static final RowMapper<Camera> CAMERA_MAPPER = (row, index) -> new Camera(
            row.getObject("id", UUID.class), row.getString("technical_reference"),
            CameraStatus.valueOf(row.getString("status")),
            row.getString("video_reference"), row.getString("ingestion_token_hash"));

    private final JdbcClient jdbc;

    public PostgresCameraRepositoryAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Camera> findAll() {
        return jdbc.sql(SELECT_CAMERA + " ORDER BY technical_reference")
                .query(CAMERA_MAPPER).list();
    }

    @Override
    public List<Camera> findUnassigned() {
        return jdbc.sql(SELECT_CAMERA + """
                 AND NOT EXISTS (SELECT 1 FROM plan_positions p WHERE p.camera_id = cameras.id)
                 ORDER BY technical_reference
                """).query(CAMERA_MAPPER).list();
    }

    @Override
    public Optional<Camera> findById(UUID id) {
        return jdbc.sql(SELECT_CAMERA + " AND id = :id")
                .param("id", id).query(CAMERA_MAPPER).optional();
    }

    @Override
    public Optional<Camera> findByIdForUpdate(UUID id) {
        return jdbc.sql(SELECT_CAMERA + " AND id = :id FOR UPDATE")
                .param("id", id).query(CAMERA_MAPPER).optional();
    }

    @Override
    public void insert(Camera camera) {
        save("""
                INSERT INTO cameras (id, technical_reference, status, video_reference, ingestion_token_hash)
                VALUES (:id, :technicalReference, :status, :videoReference, :ingestionTokenHash)
                """, camera);
    }

    @Override
    public void update(Camera camera) {
        jdbc.sql("UPDATE camera_identities SET technical_reference = :technicalReference WHERE id = :id")
                .param("id", camera.id()).param("technicalReference", camera.technicalReference()).update();
        save("""
                UPDATE cameras SET technical_reference = :technicalReference, status = :status,
                    video_reference = :videoReference, ingestion_token_hash = :ingestionTokenHash
                WHERE id = :id
                """, camera);
    }

    @Override
    public boolean hasEnabledPlan(UUID id) {
        return jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM plan_positions p JOIN plans f ON f.id = p.plan_id
                    WHERE p.camera_id = :id AND f.enabled
                )
                """).param("id", id).query(Boolean.class).single();
    }

    @Override
    public void delete(UUID id) {
        jdbc.sql("DELETE FROM plan_positions WHERE camera_id = :id").param("id", id).update();
        jdbc.sql("DELETE FROM detection_communication WHERE camera_id = :id").param("id", id).update();
        jdbc.sql("UPDATE camera_identities SET deleted_at = clock_timestamp() WHERE id = :id")
                .param("id", id).update();
        jdbc.sql("DELETE FROM cameras WHERE id = :id").param("id", id).update();
    }

    private void save(String sql, Camera camera) {
        try {
            jdbc.sql(sql)
                    .param("id", camera.id())
                    .param("technicalReference", camera.technicalReference())
                    .param("status", camera.status().name())
                    .param("videoReference", camera.videoReference(), Types.VARCHAR)
                    .param("ingestionTokenHash", camera.ingestionTokenHash(), Types.VARCHAR)
                    .update();
        } catch (DuplicateKeyException exception) {
            throw new DuplicateTechnicalReferenceException(exception);
        }
    }

    @Override
    public void appendAuditEvent(String eventType, UUID actorId, Camera before, Camera after) {
        jdbc.sql("""
                INSERT INTO audit_events (event_type, actor_user_id, subject_camera_id, details)
                VALUES (:eventType, :actorId, :cameraId,
                        jsonb_build_object(
                            'previousTechnicalReference', CAST(:previousReference AS text),
                            'technicalReference', CAST(:reference AS text),
                            'previousStatus', CAST(:previousStatus AS text),
                            'status', CAST(:status AS text),
                            'previousVideoReference', CAST(:previousVideoReference AS text),
                            'videoReference', CAST(:videoReference AS text)
                        ))
                """)
                .param("eventType", eventType)
                .param("actorId", actorId)
                .param("cameraId", after.id())
                .param("previousReference", before == null ? null : before.technicalReference(), Types.VARCHAR)
                .param("reference", after.technicalReference())
                .param("previousStatus", before == null ? null : before.status().name(), Types.VARCHAR)
                .param("status", after.status().name())
                .param("previousVideoReference", before == null ? null : before.videoReference(), Types.VARCHAR)
                .param("videoReference", after.videoReference(), Types.VARCHAR)
                .update();
    }
}
