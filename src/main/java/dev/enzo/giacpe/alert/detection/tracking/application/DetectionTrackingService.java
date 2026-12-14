package dev.enzo.giacpe.alert.detection.tracking.application;

import dev.enzo.giacpe.alert.detection.tracking.application.port.DetectionTrackingRepository;
import dev.enzo.giacpe.alert.detection.tracking.application.port.TrackingEndRequester;

import java.util.List;
import java.util.UUID;

public class DetectionTrackingService implements TrackingEndRequester {

    private final DetectionTrackingRepository tracking;

    public DetectionTrackingService(DetectionTrackingRepository tracking) {
        this.tracking = tracking;
    }

    public boolean hasActiveTracking(UUID cameraId) {
        return tracking.hasActiveTracking(cameraId);
    }

    @Override
    public void requestEndAfterResolution(UUID incidentId, UUID alertId) {
        tracking.requestEndForActiveTracking(incidentId, alertId);
    }

    public List<EndRequest> pendingEndRequests(UUID cameraId) {
        return tracking.findPendingEndRequests(cameraId).stream().map(EndRequest::new).toList();
    }

    public record EndRequest(UUID situationId) {}
}
