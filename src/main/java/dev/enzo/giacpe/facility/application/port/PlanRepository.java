package dev.enzo.giacpe.facility.application.port;

import dev.enzo.giacpe.facility.application.port.PlanAudit.PlanEvent;
import dev.enzo.giacpe.facility.domain.model.Plan;
import dev.enzo.giacpe.facility.domain.model.Plan.Image;
import dev.enzo.giacpe.facility.domain.model.Plan.Position;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PlanRepository {

    void lockConfiguration();

    List<Plan> plans();

    Optional<Plan> plan(UUID id);

    Optional<Image> image(UUID id);

    void insertPlan(UUID id, String name, Image image);

    List<Plan> archivedPlans();

    boolean restorePlan(UUID id);

    void archivePlan(UUID id);

    List<Position> positions(UUID planId);

    Optional<Position> position(UUID planId, UUID cameraId);

    boolean lockCamera(UUID cameraId);

    void setEnabled(UUID planId, boolean enabled);

    boolean conflicts(UUID planId, UUID cameraId);

    boolean conflictsOnActivation(UUID planId);

    boolean hasAssignedOfficers(UUID planId);

    void savePosition(UUID planId, Position position);

    void removePosition(UUID planId, UUID cameraId);

    void auditPlan(UUID actorId, UUID planId, PlanEvent event);
}
