package dev.enzo.giacpe.facility.application;

import dev.enzo.giacpe.facility.application.port.ActiveCameraTracking;
import dev.enzo.giacpe.facility.application.port.UnfinishedCameraAnalyses;
import dev.enzo.giacpe.facility.application.port.CameraRepository;
import dev.enzo.giacpe.facility.application.port.PlanRepository;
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
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

@Service
@PreAuthorize("hasRole('GLOBAL_ADMIN')")
@Transactional
public class CameraService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final CameraRepository cameras;
    private final FacilityAdministrator administrator;
    private final ActiveCameraTracking tracking;
    private final PlanRepository plans;
    private final UnfinishedCameraAnalyses analyses;

    public CameraService(CameraRepository cameras, FacilityAdministrator administrator,
                         ActiveCameraTracking tracking, PlanRepository plans, UnfinishedCameraAnalyses analyses) {
        this.cameras = cameras;
        this.administrator = administrator;
        this.tracking = tracking;
        this.plans = plans;
        this.analyses = analyses;
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    @Transactional(readOnly = true)
    public List<Camera> list() {
        return cameras.findAll();
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    @Transactional(readOnly = true)
    public List<Camera> unassigned() {
        return cameras.findUnassigned();
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    @Transactional(readOnly = true)
    public Optional<Camera> find(UUID id) {
        return cameras.findById(id);
    }

    public CreatedCamera create(String technicalReference, CameraStatus status) {
        UUID actorId = administrator.currentId();
        String token = generateToken();
        Camera camera = new Camera(UUID.randomUUID(), technicalReference.strip(), status, null, hash(token));
        try {
            cameras.insert(camera);
        } catch (DuplicateTechnicalReferenceException exception) {
            throw duplicateReference(exception);
        }
        cameras.appendAuditEvent("CAMERA_CREATED", actorId, null, camera);
        return new CreatedCamera(camera, token);
    }

    public Optional<Camera> update(UUID id, String technicalReference, CameraStatus status) {
        UUID actorId = administrator.currentId();
        return cameras.findByIdForUpdate(id).map(before -> saveChange(
                actorId, before, new Camera(id, technicalReference.strip(), status, before.videoReference(),
                        before.ingestionTokenHash())));
    }

    public Optional<Camera> changeStatus(UUID id, CameraStatus status) {
        UUID actorId = administrator.currentId();
        return cameras.findByIdForUpdate(id).map(before -> saveChange(actorId, before,
                new Camera(id, before.technicalReference(), status, before.videoReference(), before.ingestionTokenHash())));
    }

    public void delete(UUID id) {
        UUID actorId = administrator.currentId();
        plans.lockConfiguration();
        Camera camera = cameras.findByIdForUpdate(id)
                .orElseThrow(() -> new ApplicationException(Kind.NOT_FOUND, "Camera not found"));
        if (camera.status() == CameraStatus.ACTIVE || tracking.existsForCamera(id)) {
            throw new ApplicationException(Kind.CONFLICT, "Deactivate the camera and end active tracking before deleting it");
        }
        requireFinishedAnalyses(id);
        if (cameras.hasEnabledPlan(id)) {
            throw new ApplicationException(Kind.CONFLICT, "Disable the assigned plans before deleting the camera");
        }
        try {
            cameras.delete(id);
        } catch (DataIntegrityViolationException exception) {
            throw new ApplicationException(Kind.CONFLICT, "The camera cannot be deleted while it is referenced by active data", exception);
        }
        cameras.appendAuditEvent("CAMERA_DELETED", actorId, camera, camera);
    }

    public Optional<Camera> configureVideoSource(UUID id, String videoReference) {
        UUID actorId = administrator.currentId();
        String reference = videoReference == null ? null : videoReference.strip();
        if (reference != null && (reference.isEmpty() || reference.length() > 255 || reference.indexOf(0) >= 0)) {
            throw new ApplicationException(Kind.INVALID_INPUT, "Invalid prerecorded video reference");
        }

        return cameras.findByIdForUpdate(id).map(before -> saveChange(actorId, before,
                new Camera(id, before.technicalReference(), before.status(), reference, before.ingestionTokenHash())));
    }

    private Camera saveChange(UUID actorId, Camera before, Camera after) {
        if (before.equals(after)) {
            return before;
        }

        if (before.status() == CameraStatus.ACTIVE && after.status() == CameraStatus.INACTIVE
                && tracking.existsForCamera(before.id())) {
            throw new ApplicationException(Kind.CONFLICT, "The camera has active detection tracking");
        }

        if (before.status() == CameraStatus.ACTIVE && after.status() == CameraStatus.INACTIVE) {
            requireFinishedAnalyses(before.id());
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

    private void requireFinishedAnalyses(UUID cameraId) {
        if (analyses.existsForCamera(cameraId)) {
            throw new ApplicationException(Kind.CONFLICT, "The camera has unfinished video analyses");
        }
    }

    private ApplicationException duplicateReference(DuplicateTechnicalReferenceException cause) {
        return new ApplicationException(Kind.CONFLICT, "Camera technical reference already exists", cause);
    }

    public record CreatedCamera(Camera camera, String ingestionToken) {}

    private static String generateToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(java.nio.charset.StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required", exception);
        }
    }
}
