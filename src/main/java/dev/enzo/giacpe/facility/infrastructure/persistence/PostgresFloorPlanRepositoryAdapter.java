package dev.enzo.giacpe.facility.infrastructure.persistence;

import dev.enzo.giacpe.facility.application.port.FloorPlanAudit.FloorArchived;
import dev.enzo.giacpe.facility.application.port.FloorPlanAudit.FloorCreated;
import dev.enzo.giacpe.facility.application.port.FloorPlanAudit.FloorEvent;
import dev.enzo.giacpe.facility.application.port.FloorPlanAudit.FloorPlanDisabled;
import dev.enzo.giacpe.facility.application.port.FloorPlanAudit.FloorPlanPublished;
import dev.enzo.giacpe.facility.application.port.FloorPlanAudit.PlanArchived;
import dev.enzo.giacpe.facility.application.port.FloorPlanAudit.PlanCreated;
import dev.enzo.giacpe.facility.application.port.FloorPlanAudit.PlanEvent;
import dev.enzo.giacpe.facility.application.port.FloorPlanAudit.PositionChanged;
import dev.enzo.giacpe.facility.application.port.FloorPlanRepository;
import dev.enzo.giacpe.facility.domain.model.FloorPlan;
import dev.enzo.giacpe.facility.domain.model.FloorPlan.Floor;
import dev.enzo.giacpe.facility.domain.model.FloorPlan.Image;
import dev.enzo.giacpe.facility.domain.model.FloorPlan.Position;
import dev.enzo.giacpe.facility.domain.model.FloorPlan.Target;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Types;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class PostgresFloorPlanRepositoryAdapter implements FloorPlanRepository {

    private static final String FLOORS = """
            SELECT id, name, plan_id, enabled FROM floors WHERE NOT archived
            """;
    private static final String PLANS = """
            SELECT p.id, p.name, f.id AS floor_id, COALESCE(f.enabled, FALSE) AS enabled
            FROM floor_plans p LEFT JOIN floors f ON f.plan_id = p.id AND NOT f.archived
            WHERE NOT p.archived
            """;

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public PostgresFloorPlanRepositoryAdapter(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public void lockConfiguration() {
        jdbc.sql("SELECT pg_advisory_xact_lock(:key)")
                .param("key", 0x4749414350450002L)
                .query((row, index) -> true).single();
    }

    @Override
    public List<Floor> floors() {
        return jdbc.sql(FLOORS + " ORDER BY name, id").query(Floor.class).list();
    }

    @Override
    public Optional<Floor> floor(UUID id) {
        return jdbc.sql(FLOORS + " AND id = :id").param("id", id).query(Floor.class).optional();
    }

    @Override
    public List<FloorPlan> plans() {
        return jdbc.sql(PLANS + " ORDER BY p.name, p.id").query(FloorPlan.class).list();
    }

    @Override
    public Optional<FloorPlan> plan(UUID id) {
        return jdbc.sql(PLANS + " AND p.id = :id").param("id", id).query(FloorPlan.class).optional();
    }

    @Override
    public Optional<Image> image(UUID id) {
        return jdbc.sql("""
                SELECT image_type, image_data FROM floor_plans WHERE id = :id AND NOT archived
                """).param("id", id)
                .query((row, index) -> new Image(row.getString("image_type"), row.getBytes("image_data")))
                .optional();
    }

    @Override
    public void insertFloor(UUID id, String name) {
        jdbc.sql("INSERT INTO floors (id, name) VALUES (:id, :name)")
                .param("id", id).param("name", name).update();
    }

    @Override
    public void insertPlan(UUID id, String name, Image image) {
        jdbc.sql("""
                INSERT INTO floor_plans (id, name, image_type, image_data)
                VALUES (:id, :name, :type, :data)
                """).param("id", id).param("name", name)
                .param("type", image.contentType()).param("data", image.data()).update();
    }

    @Override
    public void updateFloor(Floor floor) {
        jdbc.sql("""
                UPDATE floors SET plan_id = :planId, enabled = :enabled WHERE id = :id
                """).param("id", floor.id()).param("planId", floor.planId(), Types.OTHER)
                .param("enabled", floor.enabled()).update();
    }

    @Override
    public boolean hasAssignedOfficers(UUID floorId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM users WHERE floor_id = :id)")
                .param("id", floorId).query(Boolean.class).single();
    }

    @Override
    public void archiveFloor(UUID id) {
        jdbc.sql("UPDATE floors SET archived = TRUE, enabled = FALSE, plan_id = NULL WHERE id = :id")
                .param("id", id).update();
    }

    @Override
    public void archivePlan(UUID id) {
        jdbc.sql("UPDATE floor_plans SET archived = TRUE WHERE id = :id").param("id", id).update();
    }

    @Override
    public List<Position> positions(UUID planId, Target target) {
        String column = targetColumn(target);
        return jdbc.sql("""
                SELECT p.%1$s AS target_id, p.x, p.y FROM floor_plan_positions p
                JOIN %2$s t ON t.id = p.%1$s
                WHERE p.plan_id = :planId %3$s ORDER BY p.%1$s
                """.formatted(column, targetTable(target), target == Target.CAMERA ? "AND NOT t.archived" : "")).param("planId", planId).query(Position.class).list();
    }

    @Override
    public Optional<Position> position(UUID planId, Target target, UUID targetId) {
        String sql = """
                SELECT %1$s AS target_id, x, y FROM floor_plan_positions
                WHERE plan_id = :planId AND %1$s = :targetId
                """.formatted(targetColumn(target));
        return jdbc.sql(sql).param("planId", planId).param("targetId", targetId)
                .query(Position.class).optional();
    }

    @Override
    public Optional<TargetStatus> lockTarget(UUID targetId, Target target) {
        String activeRecord = target == Target.CAMERA ? " AND NOT archived" : "";
        return jdbc.sql("SELECT status FROM " + targetTable(target) + " WHERE id = :id" + activeRecord + " FOR SHARE")
                .param("id", targetId).query(String.class).optional().map(TargetStatus::valueOf);
    }

    @Override
    public boolean hasActiveTargets(UUID planId, Target target) {
        String sql = """
                SELECT t.status FROM %s t JOIN floor_plan_positions p ON p.%s = t.id
                WHERE p.plan_id = :planId ORDER BY t.id FOR SHARE OF t
                """.formatted(targetTable(target), targetColumn(target));
        return jdbc.sql(sql).param("planId", planId).query(String.class).list().contains(TargetStatus.ACTIVE.name());
    }

    @Override
    public boolean conflicts(UUID planId, UUID targetId, Target target) {
        String sql = """
                SELECT EXISTS (
                    SELECT 1 FROM floor_plan_positions p JOIN floors f ON f.plan_id = p.plan_id
                    WHERE f.enabled AND p.plan_id <> :planId AND p.%s = :targetId
                )
                """.formatted(targetColumn(target));
        return jdbc.sql(sql).param("planId", planId).param("targetId", targetId).query(Boolean.class).single();
    }

    @Override
    public boolean conflictsOnPublish(UUID planId, UUID floorId) {
        return jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM floor_plan_positions candidate
                    JOIN floor_plan_positions existing
                        ON candidate.camera_id = existing.camera_id
                    JOIN cameras c ON c.id = candidate.camera_id AND NOT c.archived
                    JOIN floors f ON f.plan_id = existing.plan_id
                    WHERE candidate.plan_id = :planId AND f.enabled AND f.id <> :floorId
                )
                """).param("planId", planId).param("floorId", floorId).query(Boolean.class).single();
    }

    @Override
    public void savePosition(UUID planId, Target target, Position position) {
        String sql = """
                INSERT INTO floor_plan_positions (plan_id, %1$s, x, y) VALUES (:planId, :targetId, :x, :y)
                ON CONFLICT (plan_id, %1$s) DO UPDATE SET x = EXCLUDED.x, y = EXCLUDED.y
                """.formatted(targetColumn(target));
        jdbc.sql(sql).param("planId", planId).param("targetId", position.targetId())
                .param("x", position.x()).param("y", position.y()).update();
    }

    @Override
    public void removePosition(UUID planId, Target target, UUID targetId) {
        String sql = "DELETE FROM floor_plan_positions WHERE plan_id = :planId AND " + targetColumn(target) + " = :targetId";
        jdbc.sql(sql).param("planId", planId).param("targetId", targetId).update();
    }

    @Override
    public void auditFloor(UUID actorId, UUID floorId, FloorEvent event) {
        String eventType = switch (event) {
            case FloorCreated ignored -> "FLOOR_CREATED";
            case FloorPlanPublished ignored -> "FLOOR_PLAN_PUBLISHED";
            case FloorPlanDisabled ignored -> "FLOOR_PLAN_DISABLED";
            case FloorArchived ignored -> "FLOOR_ARCHIVED";
        };
        audit("subject_floor_id", eventType, actorId, floorId, json.writeValueAsString(event));
    }

    @Override
    public void auditPlan(UUID actorId, UUID planId, PlanEvent event) {
        String eventType = switch (event) {
            case PlanCreated ignored -> "FLOOR_PLAN_CREATED";
            case PlanArchived ignored -> "FLOOR_PLAN_ARCHIVED";
            case PositionChanged ignored -> "FLOOR_PLAN_POSITION_CHANGED";
        };
        audit("subject_floor_plan_id", eventType, actorId, planId, json.writeValueAsString(event));
    }

    private void audit(String column, String event, UUID actorId, UUID subjectId, String details) {
        jdbc.sql("""
                INSERT INTO audit_events (event_type, actor_user_id, %s, details)
                VALUES (:event, :actorId, :subjectId, CAST(:details AS jsonb))
                """.formatted(column)).param("event", event).param("actorId", actorId)
                .param("subjectId", subjectId).param("details", details).update();
    }

    private static String targetColumn(Target target) {
        return switch (target) {
            case CAMERA -> "camera_id";
            case ZONE -> "zone_id";
        };
    }

    private static String targetTable(Target target) {
        return switch (target) {
            case CAMERA -> "cameras";
            case ZONE -> "zones";
        };
    }
}
