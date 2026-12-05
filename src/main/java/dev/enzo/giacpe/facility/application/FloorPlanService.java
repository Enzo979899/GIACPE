package dev.enzo.giacpe.facility.application;

import dev.enzo.giacpe.facility.application.port.FloorPlanAudit.Coordinates;
import dev.enzo.giacpe.facility.application.port.FloorPlanAudit.FloorArchived;
import dev.enzo.giacpe.facility.application.port.FloorPlanAudit.FloorCreated;
import dev.enzo.giacpe.facility.application.port.FloorPlanAudit.FloorPlanDisabled;
import dev.enzo.giacpe.facility.application.port.FloorPlanAudit.FloorPlanPublished;
import dev.enzo.giacpe.facility.application.port.FloorPlanAudit.PlanArchived;
import dev.enzo.giacpe.facility.application.port.FloorPlanAudit.PlanCreated;
import dev.enzo.giacpe.facility.application.port.FloorPlanAudit.PositionChanged;
import dev.enzo.giacpe.facility.application.port.FloorPlanRepository;
import dev.enzo.giacpe.facility.application.port.FloorPlanRepository.TargetStatus;
import dev.enzo.giacpe.facility.domain.model.FloorPlan.Floor;
import dev.enzo.giacpe.facility.domain.model.FloorPlan.Image;
import dev.enzo.giacpe.facility.domain.model.FloorPlan.Position;
import dev.enzo.giacpe.facility.domain.model.FloorPlan.Target;
import dev.enzo.giacpe.facility.domain.model.FloorPlan;
import dev.enzo.giacpe.shared.application.ApplicationException;
import dev.enzo.giacpe.shared.application.ApplicationException.Kind;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@PreAuthorize("hasRole('GLOBAL_ADMIN')")
@Transactional
public class FloorPlanService {

    private final FloorPlanRepository repository;
    private final FacilityAdministrator administrator;

    public FloorPlanService(FloorPlanRepository repository, FacilityAdministrator administrator) {
        this.repository = repository;
        this.administrator = administrator;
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
        return new PlanDetails(requirePlan(id), repository.positions(id, Target.CAMERA),
                repository.positions(id, Target.ZONE));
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
        if (floor.enabled() && (repository.hasActiveTargets(floor.planId(), Target.CAMERA)
                || repository.hasActiveTargets(floor.planId(), Target.ZONE))) {
            throw conflict("The current plan has active cameras or zones");
        }
        if (repository.conflictsOnPublish(planId, floorId)) {
            throw conflict("A camera or zone is already positioned on another enabled plan");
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

    public void archiveFloor(UUID floorId) {
        UUID actorId = lockAsAdministrator();
        Floor floor = requireFloor(floorId);
        if (floor.enabled() && repository.hasActiveTargets(floor.planId(), Target.ZONE)) {
            throw conflict("Disable the plan or deactivate its zones before archiving the floor");
        }
        repository.archiveFloor(floorId);
        repository.auditFloor(actorId, floorId, new FloorArchived(floor.planId()));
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

    public Position savePosition(UUID planId, Target target, Position position) {
        UUID actorId = lockAsAdministrator();
        FloorPlan plan = requirePlan(planId);
        UUID targetId = position.targetId();
        requireTarget(target, targetId);
        if (plan.enabled() && repository.conflicts(planId, targetId, target)) {
            throw conflict("The camera or zone is already positioned on another enabled plan");
        }
        Position previous = repository.position(planId, target, targetId).orElse(null);
        if (!samePosition(previous, position)) {
            repository.savePosition(planId, target, position);
            auditPosition(actorId, planId, target, targetId, previous, position);
        }
        return position;
    }

    public void removePosition(UUID planId, Target target, UUID targetId) {
        UUID actorId = lockAsAdministrator();
        FloorPlan plan = requirePlan(planId);
        var previous = repository.position(planId, target, targetId);
        if (previous.isEmpty()) {
            return;
        }
        if (plan.enabled() && (target == Target.CAMERA || requireTarget(target, targetId) == TargetStatus.ACTIVE)) {
            throw conflict("Disable the plan before removing a camera or an active zone");
        }
        repository.removePosition(planId, target, targetId);
        auditPosition(actorId, planId, target, targetId, previous.get(), null);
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

    private TargetStatus requireTarget(Target target, UUID id) {
        return repository.lockTarget(id, target).orElseThrow(() -> notFound("Camera or zone"));
    }

    private void auditPosition(UUID actorId, UUID planId, Target target, UUID targetId,
                               Position previous, Position current) {
        repository.auditPlan(actorId, planId, new PositionChanged(
                target, targetId, coordinates(previous), coordinates(current)));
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

    public record PlanDetails(FloorPlan plan, List<Position> cameras, List<Position> zones) {}
}
