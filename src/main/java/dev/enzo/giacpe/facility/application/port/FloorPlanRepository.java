package dev.enzo.giacpe.facility.application.port;

import dev.enzo.giacpe.facility.application.port.FloorPlanAudit.FloorEvent;
import dev.enzo.giacpe.facility.application.port.FloorPlanAudit.PlanEvent;
import dev.enzo.giacpe.facility.domain.model.FloorPlan;
import dev.enzo.giacpe.facility.domain.model.FloorPlan.Floor;
import dev.enzo.giacpe.facility.domain.model.FloorPlan.Image;
import dev.enzo.giacpe.facility.domain.model.FloorPlan.Position;
import dev.enzo.giacpe.facility.domain.model.FloorPlan.Target;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FloorPlanRepository {

    void lockConfiguration();

    List<Floor> floors();

    Optional<Floor> floor(UUID id);

    List<FloorPlan> plans();

    Optional<FloorPlan> plan(UUID id);

    Optional<Image> image(UUID id);

    void insertFloor(UUID id, String name);

    void insertPlan(UUID id, String name, Image image);

    void updateFloor(Floor floor);

    boolean hasAssignedOfficers(UUID floorId);

    void archiveFloor(UUID id);

    void archivePlan(UUID id);

    List<Position> positions(UUID planId, Target target);

    Optional<Position> position(UUID planId, Target target, UUID targetId);

    Optional<TargetStatus> lockTarget(UUID targetId, Target target);

    boolean hasActiveTargets(UUID planId, Target target);

    boolean conflicts(UUID planId, UUID targetId, Target target);

    boolean conflictsOnPublish(UUID planId, UUID floorId);

    void savePosition(UUID planId, Target target, Position position);

    void removePosition(UUID planId, Target target, UUID targetId);

    void auditFloor(UUID actorId, UUID floorId, FloorEvent event);

    void auditPlan(UUID actorId, UUID planId, PlanEvent event);

    enum TargetStatus {
        ACTIVE,
        INACTIVE
    }
}
