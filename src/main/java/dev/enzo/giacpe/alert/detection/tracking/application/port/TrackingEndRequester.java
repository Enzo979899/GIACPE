package dev.enzo.giacpe.alert.detection.tracking.application.port;

import java.util.UUID;

public interface TrackingEndRequester {

    void requestEndAfterResolution(UUID incidentId, UUID alertId);
}
