package dev.enzo.giacpe.alert.detection.communication.application.port;

import java.util.List;
import java.util.UUID;

public interface DetectionCommunication {

    void heartbeat(UUID cameraId);

    void reportFailure(UUID cameraId, UUID failureId, String cause);

    List<UUID> expiredCameras();

    void expire(UUID cameraId);
}
