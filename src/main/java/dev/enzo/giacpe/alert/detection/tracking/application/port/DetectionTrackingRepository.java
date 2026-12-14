package dev.enzo.giacpe.alert.detection.tracking.application.port;

import java.util.List;
import java.util.UUID;

public interface DetectionTrackingRepository {

    boolean hasActiveTracking(UUID cameraId);

    void requestEndForActiveTracking(UUID incidentId, UUID alertId);

    List<UUID> findPendingEndRequests(UUID cameraId);
}
