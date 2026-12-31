package dev.enzo.giacpe.facility.application.port;

import java.util.UUID;

public interface ActiveCameraTracking {

    boolean existsForCamera(UUID cameraId);
}
