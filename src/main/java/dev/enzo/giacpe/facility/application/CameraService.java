package dev.enzo.giacpe.facility.application;

import dev.enzo.giacpe.facility.application.port.ActiveCameraTracking;
import dev.enzo.giacpe.facility.application.port.CameraRepository;
import dev.enzo.giacpe.facility.application.port.CameraRepository.DuplicateTechnicalReferenceException;
import dev.enzo.giacpe.facility.application.port.ZoneRepository;
import dev.enzo.giacpe.facility.domain.model.Camera;
import dev.enzo.giacpe.facility.domain.model.CameraStatus;
import dev.enzo.giacpe.facility.domain.model.Zone;
import dev.enzo.giacpe.facility.domain.model.ZoneStatus;
import dev.enzo.giacpe.shared.application.ApplicationException;
import dev.enzo.giacpe.shared.application.ApplicationException.Kind;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@PreAuthorize("hasRole('GLOBAL_ADMIN')")
@Transactional
public class CameraService {

    private final CameraRepository cameras;
    private final ZoneRepository zones;
    private final FacilityAdministrator administrator;
    private final ActiveCameraTracking tracking;

    public CameraService(CameraRepository cameras, ZoneRepository zones, FacilityAdministrator administrator,
                         ActiveCameraTracking tracking) {
        this.cameras = cameras;
        this.zones = zones;
        this.administrator = administrator;
        this.tracking = tracking;
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    @Transactional(readOnly = true)
    public List<Camera> list() {
        return cameras.findAll();
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    @Transactional(readOnly = true)
    public Optional<Camera> find(UUID id) {
        return cameras.findById(id);
    }

    public Camera create(String technicalReference, CameraStatus status, UUID zoneId) {
        UUID actorId = administrator.currentId();
        Camera camera = new Camera(UUID.randomUUID(), technicalReference.strip(), status, zoneId, null);
        validateZone(camera);
        try {
            cameras.insert(camera);
        } catch (DuplicateTechnicalReferenceException exception) {
            throw duplicateReference(exception);
        }
        cameras.appendAuditEvent("CAMERA_CREATED", actorId, null, camera);
        return camera;
    }

    public Optional<Camera> update(UUID id, String technicalReference, CameraStatus status, UUID zoneId) {
        UUID actorId = administrator.currentId();
        return cameras.findByIdForUpdate(id).map(before -> saveChange(
                actorId, before, new Camera(id, technicalReference.strip(), status, zoneId, before.videoReference())));
    }

    public Optional<Camera> changeStatus(UUID id, CameraStatus status) {
        UUID actorId = administrator.currentId();
        return cameras.findByIdForUpdate(id).map(before -> saveChange(actorId, before,
                new Camera(id, before.technicalReference(), status, before.zoneId(), before.videoReference())));
    }

    public void archive(UUID id) {
        UUID actorId = administrator.currentId();
        Camera before = cameras.findByIdForUpdate(id)
                .orElseThrow(() -> new ApplicationException(Kind.NOT_FOUND, "Camera not found"));
        Camera inactive = saveChange(actorId, before, new Camera(id, before.technicalReference(),
                CameraStatus.INACTIVE, before.zoneId(), before.videoReference()));
        cameras.archive(id);
        cameras.appendAuditEvent("CAMERA_ARCHIVED", actorId, before, inactive);
    }

    public Optional<Camera> configureVideoSource(UUID id, String videoReference) {
        UUID actorId = administrator.currentId();
        String reference = videoReference == null ? null : videoReference.strip();
        if (reference != null && (reference.isEmpty() || reference.length() > 255 || reference.indexOf(0) >= 0)) {
            throw new ApplicationException(Kind.INVALID_INPUT, "Invalid prerecorded video reference");
        }

        return cameras.findByIdForUpdate(id).map(before -> saveChange(actorId, before,
                new Camera(id, before.technicalReference(), before.status(), before.zoneId(), reference)));
    }

    private Camera saveChange(UUID actorId, Camera before, Camera after) {
        if (before.equals(after)) {
            return before;
        }

        if (before.status() == CameraStatus.ACTIVE && after.status() == CameraStatus.INACTIVE
                && tracking.existsForCamera(before.id())) {
            throw new ApplicationException(Kind.CONFLICT, "The camera has active detection tracking");
        }

        validateZone(after);
        try {
            cameras.update(after);
        } catch (DuplicateTechnicalReferenceException exception) {
            throw duplicateReference(exception);
        }

        String eventType = before.status() == after.status() ? "CAMERA_UPDATED" : switch (after.status()) {
            case ACTIVE -> "CAMERA_ACTIVATED";
            case INACTIVE -> "CAMERA_DEACTIVATED";
        };
        cameras.appendAuditEvent(eventType, actorId, before, after);
        return after;
    }

    private void validateZone(Camera camera) {
        UUID zoneId = camera.zoneId();
        if (zoneId == null) {
            return;
        }

        Zone zone = zones.findByIdForUpdate(zoneId)
                .orElseThrow(() -> new ApplicationException(Kind.NOT_FOUND, "Zone not found"));
        if (camera.status() == CameraStatus.ACTIVE && zone.status() != ZoneStatus.ACTIVE) {
            throw new ApplicationException(Kind.CONFLICT, "An active camera requires an active zone");
        }
    }

    private ApplicationException duplicateReference(DuplicateTechnicalReferenceException cause) {
        return new ApplicationException(Kind.CONFLICT, "Camera technical reference already exists", cause);
    }
}
