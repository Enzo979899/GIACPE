package dev.enzo.giacpe.alert.detection.tracking.infrastructure.persistence;

import dev.enzo.giacpe.alert.detection.tracking.application.port.DetectionTrackingRepository;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
class PostgresDetectionTrackingRepository implements DetectionTrackingRepository {

    private final JdbcClient jdbc;

    PostgresDetectionTrackingRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean hasActiveTracking(UUID cameraId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM active_detection_tracking WHERE camera_id = :camera)")
                .param("camera", cameraId).query(Boolean.class).single();
    }

    @Override
    public void requestEndForActiveTracking(UUID incidentId, UUID alertId) {
        jdbc.sql("""
                INSERT INTO detection_tracking_end_requests (situation_id, incident_id)
                SELECT situation_id, :incident FROM active_detection_tracking WHERE alert_id = :alert
                ON CONFLICT (situation_id) DO NOTHING
                """).param("incident", incidentId).param("alert", alertId).update();
    }

    @Override
    public List<UUID> findPendingEndRequests(UUID cameraId) {
        return jdbc.sql("""
                SELECT tracking.situation_id
                FROM active_detection_tracking tracking
                JOIN detection_tracking_end_requests request USING (situation_id)
                WHERE tracking.camera_id = :camera
                ORDER BY tracking.situation_id
                """).param("camera", cameraId).query(UUID.class).list();
    }
}
