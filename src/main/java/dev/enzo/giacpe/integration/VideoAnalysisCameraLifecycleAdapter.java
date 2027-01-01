package dev.enzo.giacpe.integration;

import dev.enzo.giacpe.facility.application.port.UnfinishedCameraAnalyses;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
class VideoAnalysisCameraLifecycleAdapter implements UnfinishedCameraAnalyses {
    private final JdbcClient jdbc;

    VideoAnalysisCameraLifecycleAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean existsForCamera(UUID cameraId) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM video_analysis.jobs
                    WHERE camera_id = :camera AND status IN ('QUEUED', 'DISPATCHED', 'RUNNING'))
                """).param("camera", cameraId).query(Boolean.class).single();
    }
}
