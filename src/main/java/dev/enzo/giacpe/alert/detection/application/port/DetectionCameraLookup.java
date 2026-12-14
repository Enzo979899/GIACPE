package dev.enzo.giacpe.alert.detection.application.port;

import java.util.Optional;
import java.util.UUID;

public interface DetectionCameraLookup {

    Optional<Origin> lockById(UUID cameraId);

    record Origin(UUID zoneId, boolean active) {}
}
