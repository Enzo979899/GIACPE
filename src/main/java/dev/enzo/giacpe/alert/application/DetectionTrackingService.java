package dev.enzo.giacpe.alert.application;

import dev.enzo.giacpe.alert.application.port.DetectionTrackingRepository;

import java.util.List;
import java.util.UUID;

public class DetectionTrackingService {

    private final DetectionTrackingRepository tracking;

    public DetectionTrackingService(DetectionTrackingRepository tracking) {
        this.tracking = tracking;
    }

    public boolean hasActiveTracking(UUID cameraId) {
        return tracking.hasActiveTracking(cameraId);
    }

    public void requestEndAfterResolution(UUID incidentId, UUID alertId) {
        tracking.requestEndForActiveTracking(incidentId, alertId);
    }

    public List<EndRequest> pendingEndRequests(UUID cameraId) {
        return tracking.findPendingEndRequests(cameraId).stream().map(EndRequest::new).toList();
    }

    public record EndRequest(UUID situationId) {}
}
