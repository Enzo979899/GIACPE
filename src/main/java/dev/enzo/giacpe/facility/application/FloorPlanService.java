package dev.enzo.giacpe.facility.application;

import dev.enzo.giacpe.facility.application.port.FloorPlanAudit.Coordinates;
import dev.enzo.giacpe.facility.application.port.FloorPlanAudit.FloorDeleted;
import dev.enzo.giacpe.facility.application.port.FloorPlanAudit.FloorCreated;
import dev.enzo.giacpe.facility.application.port.FloorPlanAudit.FloorPlanDisabled;
import dev.enzo.giacpe.facility.application.port.FloorPlanAudit.FloorPlanPublished;
import dev.enzo.giacpe.facility.application.port.FloorPlanAudit.PlanArchived;
import dev.enzo.giacpe.facility.application.port.FloorPlanAudit.PlanCreated;
import dev.enzo.giacpe.facility.application.port.FloorPlanAudit.PositionChanged;
import dev.enzo.giacpe.facility.application.port.FloorPlanRepository;
import dev.enzo.giacpe.facility.domain.model.FloorPlan.Floor;
import dev.enzo.giacpe.facility.domain.model.FloorPlan.Image;
import dev.enzo.giacpe.facility.domain.model.FloorPlan.Position;
import dev.enzo.giacpe.facility.domain.model.FloorPlan;
import dev.enzo.giacpe.shared.application.ApplicationException;
import dev.enzo.giacpe.shared.application.ApplicationException.Kind;
import dev.enzo.giacpe.facility.domain.model.CameraStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Service
@PreAuthorize("hasRole('GLOBAL_ADMIN')")
@Transactional
public class FloorPlanService {

    private final FloorPlanRepository repository;
    private final FacilityAdministrator administrator;

    private final CameraService cameras;

    public FloorPlanService(FloorPlanRepository repository, FacilityAdministrator administrator, CameraService cameras) {
        this.repository = repository;
        this.administrator = administrator;
        this.cameras = cameras;
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    @Transactional(readOnly = true)
    public List<Floor> floors() {
        return repository.floors();
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    @Transactional(readOnly = true)
    public Floor floor(UUID id) {
        return requireFloor(id);
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    @Transactional(readOnly = true)
    public List<FloorPlan> plans() {
        return repository.plans();
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PlanDetails plan(UUID id) {
        return new PlanDetails(requirePlan(id), repository.positions(id));
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    @Transactional(readOnly = true)
    public Image image(UUID id) {
        return repository.image(id).orElseThrow(() -> notFound("Plan"));
    }

    public Floor createFloor(String name) {
        UUID actorId = administrator.currentId();
        Floor floor = new Floor(UUID.randomUUID(), name.strip(), null, false);
        repository.insertFloor(floor.id(), floor.name());
        repository.auditFloor(actorId, floor.id(), new FloorCreated());
        return floor;
    }

    public CreatedCameraPosition createCamera(UUID planId, String reference, CameraStatus status) {
        UUID actorId = lockAsAdministrator();
        requirePlan(planId);
        var created = cameras.create(reference, status);
        UUID cameraId = created.camera().id();
        BigDecimal center = new BigDecimal("0.5");
        Position position = new Position(cameraId, center, center);
        repository.savePosition(planId, position);
        auditPosition(actorId, planId, cameraId, null, position);
        return new CreatedCameraPosition(position, created.ingestionToken());
    }

    public FloorPlan createPlan(String name, Image image) {
        UUID actorId = administrator.currentId();
        FloorPlan plan = new FloorPlan(UUID.randomUUID(), name.strip(), null, false);
        repository.insertPlan(plan.id(), plan.name(), image);
        repository.auditPlan(actorId, plan.id(), new PlanCreated());
        return plan;
    }

    public Floor publish(UUID floorId, UUID planId, boolean positionsReviewed) {
        UUID actorId = lockAsAdministrator();
        Floor floor = requireFloor(floorId);
        FloorPlan plan = requirePlan(planId);
        if (plan.floorId() != null && !floorId.equals(plan.floorId())) {
            throw conflict("Only unassigned plans can be loaded onto another floor");
        }
        if (floor.enabled() && planId.equals(floor.planId())) {
            return floor;
        }
        if (floor.planId() != null && !planId.equals(floor.planId()) && !positionsReviewed) {
            throw conflict("Review the replacement plan positions before publishing");
        }
        if (floor.enabled() && repository.hasActiveCameras(floor.planId())) {
            throw conflict("The current plan has active cameras");
        }
        if (repository.conflictsOnPublish(planId, floorId)) {
            throw conflict("A camera is already positioned on another enabled plan");
        }
        Floor published = new Floor(floorId, floor.name(), planId, true);
        repository.updateFloor(published);
        repository.auditFloor(actorId, floorId, new FloorPlanPublished(floor.planId(), planId, positionsReviewed));
        return published;
    }

    public void disable(UUID floorId) {
        UUID actorId = lockAsAdministrator();
        Floor floor = requireFloor(floorId);
        if (floor.enabled()) {
            repository.updateFloor(new Floor(floorId, floor.name(), floor.planId(), false));
            repository.auditFloor(actorId, floorId, new FloorPlanDisabled(floor.planId()));
        }
    }

    public void deleteFloor(UUID floorId) {
        UUID actorId = lockAsAdministrator();
        Floor floor = requireFloor(floorId);
        if (floor.enabled()) {
            throw conflict("Disable the plan before deleting the floor");
        }
        if (repository.hasAssignedOfficers(floorId)) {
            throw conflict("Reassign the field officers before deleting the floor");
        }
        repository.deleteFloor(floorId);
        repository.auditFloor(actorId, floorId, new FloorDeleted(floor.planId()));
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    @Transactional(readOnly = true)
    public List<FloorPlan> archivedPlans() {
        return repository.archivedPlans();
    }

    public void restorePlan(UUID planId) {
        lockAsAdministrator();
        if (!repository.restorePlan(planId)) {
            throw notFound("Archived plan");
        }
    }

    public void archivePlan(UUID planId) {
        UUID actorId = lockAsAdministrator();
        FloorPlan plan = requirePlan(planId);
        if (plan.enabled()) {
            throw conflict("Disable the plan before archiving it");
        }
        if (plan.floorId() != null) {
            Floor floor = requireFloor(plan.floorId());
            repository.updateFloor(new Floor(floor.id(), floor.name(), null, false));
        }
        repository.archivePlan(planId);
        repository.auditPlan(actorId, planId, new PlanArchived(plan.floorId()));
    }

    public Position savePosition(UUID planId, Position position) {
        UUID actorId = lockAsAdministrator();
        FloorPlan plan = requirePlan(planId);
        UUID cameraId = position.targetId();
        if (!repository.lockCamera(cameraId)) {
            throw notFound("Camera");
        }
        if (plan.enabled() && repository.conflicts(planId, cameraId)) {
            throw conflict("The camera is already positioned on another enabled plan");
        }
        Position previous = repository.position(planId, cameraId).orElse(null);
        if (!samePosition(previous, position)) {
            repository.savePosition(planId, position);
            auditPosition(actorId, planId, cameraId, previous, position);
        }
        return position;
    }

    public void removePosition(UUID planId, UUID cameraId) {
        UUID actorId = lockAsAdministrator();
        FloorPlan plan = requirePlan(planId);
        var previous = repository.position(planId, cameraId);
        if (previous.isEmpty()) {
            return;
        }
        if (plan.enabled()) {
            throw conflict("Disable the plan before removing a camera");
        }
        repository.removePosition(planId, cameraId);
        auditPosition(actorId, planId, cameraId, previous.get(), null);
    }

    private UUID lockAsAdministrator() {
        UUID actorId = administrator.currentId();
        repository.lockConfiguration();
        return actorId;
    }

    private Floor requireFloor(UUID id) {
        return repository.floor(id).orElseThrow(() -> notFound("Floor"));
    }

    private FloorPlan requirePlan(UUID id) {
        return repository.plan(id).orElseThrow(() -> notFound("Plan"));
    }

    private void auditPosition(UUID actorId, UUID planId, UUID cameraId,
                               Position previous, Position current) {
        repository.auditPlan(actorId, planId, new PositionChanged(
                "CAMERA", cameraId, coordinates(previous), coordinates(current)));
    }

    private static boolean samePosition(Position previous, Position requested) {
        return previous != null && previous.x().compareTo(requested.x()) == 0
                && previous.y().compareTo(requested.y()) == 0;
    }

    private static Coordinates coordinates(Position position) {
        return position == null ? null : new Coordinates(position.x(), position.y());
    }

    private static ApplicationException conflict(String reason) {
        return new ApplicationException(Kind.CONFLICT, reason);
    }

    private static ApplicationException notFound(String resource) {
        return new ApplicationException(Kind.NOT_FOUND, resource + " not found");
    }

    public record PlanDetails(FloorPlan plan, List<Position> cameras) {}

    public record CreatedCameraPosition(Position position, String ingestionToken) {
        @Override
        public String toString() {
            return "CreatedCameraPosition[position=" + position + "]";
        }
    }
}
