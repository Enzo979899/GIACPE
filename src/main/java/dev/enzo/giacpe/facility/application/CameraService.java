package dev.enzo.giacpe.facility.application;

import dev.enzo.giacpe.facility.application.port.ActiveCameraTracking;
import dev.enzo.giacpe.facility.application.port.CameraRepository;
import dev.enzo.giacpe.facility.application.port.FloorPlanRepository;
import dev.enzo.giacpe.facility.application.port.CameraRepository.DuplicateTechnicalReferenceException;
import dev.enzo.giacpe.facility.domain.model.Camera;
import dev.enzo.giacpe.facility.domain.model.CameraStatus;
import dev.enzo.giacpe.shared.application.ApplicationException;
import dev.enzo.giacpe.shared.application.ApplicationException.Kind;
import org.springframework.dao.DataIntegrityViolationException;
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
    private final FacilityAdministrator administrator;
    private final ActiveCameraTracking tracking;
    private final FloorPlanRepository plans;

    public CameraService(CameraRepository cameras, FacilityAdministrator administrator,
                         ActiveCameraTracking tracking, FloorPlanRepository plans) {
        this.cameras = cameras;
        this.administrator = administrator;
        this.tracking = tracking;
        this.plans = plans;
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

    public Camera create(String technicalReference, CameraStatus status) {
        UUID actorId = administrator.currentId();
        Camera camera = new Camera(UUID.randomUUID(), technicalReference.strip(), status, null);
        try {
            cameras.insert(camera);
        } catch (DuplicateTechnicalReferenceException exception) {
            throw duplicateReference(exception);
        }
        cameras.appendAuditEvent("CAMERA_CREATED", actorId, null, camera);
        return camera;
    }

    public Optional<Camera> update(UUID id, String technicalReference, CameraStatus status) {
        UUID actorId = administrator.currentId();
        return cameras.findByIdForUpdate(id).map(before -> saveChange(
                actorId, before, new Camera(id, technicalReference.strip(), status, before.videoReference())));
    }

    public Optional<Camera> changeStatus(UUID id, CameraStatus status) {
        UUID actorId = administrator.currentId();
        return cameras.findByIdForUpdate(id).map(before -> saveChange(actorId, before,
                new Camera(id, before.technicalReference(), status, before.videoReference())));
    }

    public void delete(UUID id) {
        UUID actorId = administrator.currentId();
        plans.lockConfiguration();
        Camera camera = cameras.findByIdForUpdate(id)
                .orElseThrow(() -> new ApplicationException(Kind.NOT_FOUND, "Camera not found"));
        if (camera.status() == CameraStatus.ACTIVE || tracking.existsForCamera(id)) {
            throw new ApplicationException(Kind.CONFLICT, "Deactivate the camera and end active tracking before deleting it");
        }
        if (cameras.hasEnabledPlan(id)) {
            throw new ApplicationException(Kind.CONFLICT, "Disable the assigned plans before deleting the camera");
        }
        try {
            cameras.delete(id);
        } catch (DataIntegrityViolationException exception) {
            throw new ApplicationException(Kind.CONFLICT, "Cameras with operational history must be archived", exception);
        }
        cameras.appendAuditEvent("CAMERA_DELETED", actorId, camera, camera);
    }

    public void archive(UUID id) {
        UUID actorId = administrator.currentId();
        Camera before = cameras.findByIdForUpdate(id)
                .orElseThrow(() -> new ApplicationException(Kind.NOT_FOUND, "Camera not found"));
        Camera inactive = saveChange(actorId, before, new Camera(id, before.technicalReference(),
                CameraStatus.INACTIVE, before.videoReference()));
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
                new Camera(id, before.technicalReference(), before.status(), reference)));
    }

    private Camera saveChange(UUID actorId, Camera before, Camera after) {
        if (before.equals(after)) {
            return before;
        }

        if (before.status() == CameraStatus.ACTIVE && after.status() == CameraStatus.INACTIVE
                && tracking.existsForCamera(before.id())) {
            throw new ApplicationException(Kind.CONFLICT, "The camera has active detection tracking");
        }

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

    private ApplicationException duplicateReference(DuplicateTechnicalReferenceException cause) {
        return new ApplicationException(Kind.CONFLICT, "Camera technical reference already exists", cause);
    }
}
