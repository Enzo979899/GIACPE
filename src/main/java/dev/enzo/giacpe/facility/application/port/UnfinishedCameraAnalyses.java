package dev.enzo.giacpe.facility.application.port;

import java.util.UUID;

public interface UnfinishedCameraAnalyses {
    boolean existsForCamera(UUID cameraId);
}
