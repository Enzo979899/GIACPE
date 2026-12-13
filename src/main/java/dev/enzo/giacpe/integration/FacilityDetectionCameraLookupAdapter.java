package dev.enzo.giacpe.integration;

import dev.enzo.giacpe.alert.detection.application.port.DetectionCameraLookup;
import dev.enzo.giacpe.facility.application.port.CameraRepository;
import dev.enzo.giacpe.facility.domain.model.CameraStatus;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

@Component
public class FacilityDetectionCameraLookupAdapter implements DetectionCameraLookup {

    private final CameraRepository cameras;

    public FacilityDetectionCameraLookupAdapter(CameraRepository cameras) {
        this.cameras = cameras;
    }

    @Override
    public Optional<Origin> lockById(UUID cameraId) {
        return cameras.findByIdForUpdate(cameraId)
                .map(camera -> new Origin(camera.zoneId(), camera.status() == CameraStatus.ACTIVE));
    }
}
