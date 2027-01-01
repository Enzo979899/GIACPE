package dev.enzo.giacpe.facility.application;

import dev.enzo.giacpe.facility.application.port.PlanAudit.Coordinates;
import dev.enzo.giacpe.facility.application.port.PlanAudit.PlanArchived;
import dev.enzo.giacpe.facility.application.port.PlanAudit.PlanActivated;
import dev.enzo.giacpe.facility.application.port.PlanAudit.PlanCreated;
import dev.enzo.giacpe.facility.application.port.PlanAudit.PlanDeactivated;
import dev.enzo.giacpe.facility.application.port.PlanAudit.PositionChanged;
import dev.enzo.giacpe.facility.application.port.PlanRepository;
import dev.enzo.giacpe.facility.domain.model.Plan.Image;
import dev.enzo.giacpe.facility.domain.model.Plan.Position;
import dev.enzo.giacpe.facility.domain.model.Plan;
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
public class PlanService {

    private final PlanRepository repository;
    private final FacilityAdministrator administrator;

    private final CameraService cameras;

    public PlanService(PlanRepository repository, FacilityAdministrator administrator, CameraService cameras) {
        this.repository = repository;
        this.administrator = administrator;
        this.cameras = cameras;
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    @Transactional(readOnly = true)
    public List<Plan> plans() {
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

    public Plan createPlan(String name, Image image) {
        UUID actorId = administrator.currentId();
        Plan plan = new Plan(UUID.randomUUID(), name.strip(), false);
        repository.insertPlan(plan.id(), plan.name(), image);
        repository.auditPlan(actorId, plan.id(), new PlanCreated());
        return plan;
    }

    public Plan activate(UUID planId) {
        UUID actorId = lockAsAdministrator();
        Plan plan = requirePlan(planId);
        if (plan.enabled()) {
            return plan;
        }
        if (repository.conflictsOnActivation(planId)) {
            throw conflict("A camera is already positioned on another enabled plan");
        }
        repository.setEnabled(planId, true);
        repository.auditPlan(actorId, planId, new PlanActivated());
        return new Plan(plan.id(), plan.name(), true);
    }

    public void disable(UUID planId) {
        UUID actorId = lockAsAdministrator();
        Plan plan = requirePlan(planId);
        if (plan.enabled()) {
            repository.setEnabled(planId, false);
            repository.auditPlan(actorId, planId, new PlanDeactivated());
        }
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    @Transactional(readOnly = true)
    public List<Plan> archivedPlans() {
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
        Plan plan = requirePlan(planId);
        if (plan.enabled()) {
            throw conflict("Disable the plan before archiving it");
        }
        if (repository.hasAssignedOfficers(planId)) {
            throw conflict("Reassign the field officers before archiving the plan");
        }
        repository.archivePlan(planId);
        repository.auditPlan(actorId, planId, new PlanArchived());
    }

    public Position savePosition(UUID planId, Position position) {
        UUID actorId = lockAsAdministrator();
        Plan plan = requirePlan(planId);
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
        Plan plan = requirePlan(planId);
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

    private Plan requirePlan(UUID id) {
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

    public record PlanDetails(Plan plan, List<Position> cameras) {}

    public record CreatedCameraPosition(Position position, String ingestionToken) {
        @Override
        public String toString() {
            return "CreatedCameraPosition[position=" + position + "]";
        }
    }
}
