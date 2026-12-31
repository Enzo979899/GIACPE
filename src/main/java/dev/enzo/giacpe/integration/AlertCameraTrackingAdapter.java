package dev.enzo.giacpe.integration;

import dev.enzo.giacpe.alert.detection.tracking.application.DetectionTrackingService;
import dev.enzo.giacpe.facility.application.port.ActiveCameraTracking;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
class AlertCameraTrackingAdapter implements ActiveCameraTracking {

    private final DetectionTrackingService tracking;

    AlertCameraTrackingAdapter(DetectionTrackingService tracking) {
        this.tracking = tracking;
    }

    @Override
    public boolean existsForCamera(UUID cameraId) {
        return tracking.hasActiveTracking(cameraId);
    }
}
