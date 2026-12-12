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

    private static final String SELECT_CAMERA = "SELECT id, technical_reference, status, zone_id, video_reference FROM cameras";
    private static final RowMapper<Camera> CAMERA_MAPPER = (row, index) -> new Camera(
            row.getObject("id", UUID.class), row.getString("technical_reference"),
            CameraStatus.valueOf(row.getString("status")), row.getObject("zone_id", UUID.class),
            row.getString("video_reference"));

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
    public Optional<Camera> findById(UUID id) {
        return jdbc.sql(SELECT_CAMERA + " WHERE id = :id")
                .param("id", id).query(CAMERA_MAPPER).optional();
    }

    @Override
    public Optional<Camera> findByIdForUpdate(UUID id) {
        return jdbc.sql(SELECT_CAMERA + " WHERE id = :id FOR UPDATE")
                .param("id", id).query(CAMERA_MAPPER).optional();
    }

    @Override
    public boolean existsActiveByZoneId(UUID zoneId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM cameras WHERE zone_id = :zoneId AND status = 'ACTIVE')")
                .param("zoneId", zoneId).query(Boolean.class).single();
    }

    @Override
    public void insert(Camera camera) {
        save("""
                INSERT INTO cameras (id, technical_reference, status, zone_id, video_reference)
                VALUES (:id, :technicalReference, :status, :zoneId, :videoReference)
                """, camera);
    }

    @Override
    public void update(Camera camera) {
        save("""
                UPDATE cameras SET technical_reference = :technicalReference, status = :status,
                    zone_id = :zoneId, video_reference = :videoReference
                WHERE id = :id
                """, camera);
    }

    private void save(String sql, Camera camera) {
        try {
            jdbc.sql(sql)
                    .param("id", camera.id())
                    .param("technicalReference", camera.technicalReference())
                    .param("status", camera.status().name())
                    .param("zoneId", camera.zoneId(), Types.OTHER)
                    .param("videoReference", camera.videoReference(), Types.VARCHAR)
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
                            'previousZoneId', CAST(:previousZoneId AS uuid),
                            'zoneId', CAST(:zoneId AS uuid),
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
                .param("previousZoneId", before == null ? null : before.zoneId(), Types.OTHER)
                .param("zoneId", after.zoneId(), Types.OTHER)
                .param("previousVideoReference", before == null ? null : before.videoReference(), Types.VARCHAR)
                .param("videoReference", after.videoReference(), Types.VARCHAR)
                .update();
    }
}
