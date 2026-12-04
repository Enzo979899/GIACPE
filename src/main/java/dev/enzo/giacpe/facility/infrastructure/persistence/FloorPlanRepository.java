package dev.enzo.giacpe.facility.infrastructure.persistence;

import dev.enzo.giacpe.facility.domain.model.FloorPlan;
import dev.enzo.giacpe.facility.domain.model.FloorPlan.Floor;
import dev.enzo.giacpe.facility.domain.model.FloorPlan.Image;
import dev.enzo.giacpe.facility.domain.model.FloorPlan.Position;
import dev.enzo.giacpe.facility.domain.model.FloorPlan.Target;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class FloorPlanRepository {

    private static final String FLOORS = """
            SELECT id, name, plan_id, enabled FROM floors WHERE NOT archived
            """;
    private static final String PLANS = """
            SELECT p.id, p.name, f.id AS floor_id, COALESCE(f.enabled, FALSE) AS enabled
            FROM floor_plans p LEFT JOIN floors f ON f.plan_id = p.id AND NOT f.archived
            WHERE NOT p.archived
            """;

    private final JdbcClient jdbc;

    public FloorPlanRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void lockConfiguration() {
        jdbc.sql("SELECT pg_advisory_xact_lock(:key)")
                .param("key", 0x4749414350450002L)
                .query((row, index) -> true).single();
    }

    public List<Floor> floors() {
        return jdbc.sql(FLOORS + " ORDER BY name, id").query(Floor.class).list();
    }

    public Optional<Floor> floor(UUID id) {
        return jdbc.sql(FLOORS + " AND id = :id").param("id", id).query(Floor.class).optional();
    }

    public List<FloorPlan> plans() {
        return jdbc.sql(PLANS + " ORDER BY p.name, p.id").query(FloorPlan.class).list();
    }

    public Optional<FloorPlan> plan(UUID id) {
        return jdbc.sql(PLANS + " AND p.id = :id").param("id", id).query(FloorPlan.class).optional();
    }

    public Optional<Image> image(UUID id) {
        return jdbc.sql("""
                SELECT image_type, image_data FROM floor_plans WHERE id = :id AND NOT archived
                """).param("id", id)
                .query((row, index) -> new Image(row.getString("image_type"), row.getBytes("image_data")))
                .optional();
    }

    public void insertFloor(UUID id, String name) {
        jdbc.sql("INSERT INTO floors (id, name) VALUES (:id, :name)")
                .param("id", id).param("name", name).update();
    }

    public void insertPlan(UUID id, String name, Image image) {
        jdbc.sql("""
                INSERT INTO floor_plans (id, name, image_type, image_data)
                VALUES (:id, :name, :type, :data)
                """).param("id", id).param("name", name)
                .param("type", image.contentType()).param("data", image.data()).update();
    }

    public void updateFloor(Floor floor) {
        jdbc.sql("""
                UPDATE floors SET plan_id = :planId, enabled = :enabled WHERE id = :id
                """).param("id", floor.id()).param("planId", floor.planId(), Types.OTHER)
                .param("enabled", floor.enabled()).update();
    }

    public void archiveFloor(UUID id) {
        jdbc.sql("UPDATE floors SET archived = TRUE, enabled = FALSE, plan_id = NULL WHERE id = :id")
                .param("id", id).update();
    }

    public void archivePlan(UUID id) {
        jdbc.sql("UPDATE floor_plans SET archived = TRUE WHERE id = :id").param("id", id).update();
    }

    public List<Position> positions(UUID planId, Target target) {
        String column = target.column();
        return jdbc.sql("""
                SELECT %1$s AS target_id, x, y FROM floor_plan_positions
                WHERE plan_id = :planId AND %1$s IS NOT NULL ORDER BY %1$s
                """.formatted(column)).param("planId", planId).query(Position.class).list();
    }

    public Optional<Position> position(UUID planId, Target target, UUID targetId) {
        String sql = """
                SELECT %1$s AS target_id, x, y FROM floor_plan_positions
                WHERE plan_id = :planId AND %1$s = :targetId
                """.formatted(target.column());
        return jdbc.sql(sql).param("planId", planId).param("targetId", targetId)
                .query(Position.class).optional();
    }

    public Optional<String> lockTarget(UUID targetId, Target target) {
        return jdbc.sql("SELECT status FROM " + target.table() + " WHERE id = :id FOR SHARE")
                .param("id", targetId).query(String.class).optional();
    }

    public boolean hasActiveTargets(UUID planId, Target target) {
        String sql = """
                SELECT t.status FROM %s t JOIN floor_plan_positions p ON p.%s = t.id
                WHERE p.plan_id = :planId ORDER BY t.id FOR SHARE OF t
                """.formatted(target.table(), target.column());
        return jdbc.sql(sql).param("planId", planId).query(String.class).list().contains("ACTIVE");
    }

    public boolean conflicts(UUID planId, UUID targetId, Target target) {
        String sql = """
                SELECT EXISTS (
                    SELECT 1 FROM floor_plan_positions p JOIN floors f ON f.plan_id = p.plan_id
                    WHERE f.enabled AND p.plan_id <> :planId AND p.%s = :targetId
                )
                """.formatted(target.column());
        return jdbc.sql(sql).param("planId", planId).param("targetId", targetId).query(Boolean.class).single();
    }

    public boolean conflictsOnPublish(UUID planId, UUID floorId) {
        return jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM floor_plan_positions candidate
                    JOIN floor_plan_positions existing
                        ON candidate.camera_id = existing.camera_id OR candidate.zone_id = existing.zone_id
                    JOIN floors f ON f.plan_id = existing.plan_id
                    WHERE candidate.plan_id = :planId AND f.enabled AND f.id <> :floorId
                )
                """).param("planId", planId).param("floorId", floorId).query(Boolean.class).single();
    }

    public void savePosition(UUID planId, Target target, Position position) {
        String sql = """
                INSERT INTO floor_plan_positions (plan_id, %1$s, x, y) VALUES (:planId, :targetId, :x, :y)
                ON CONFLICT (plan_id, %1$s) DO UPDATE SET x = EXCLUDED.x, y = EXCLUDED.y
                """.formatted(target.column());
        jdbc.sql(sql).param("planId", planId).param("targetId", position.targetId())
                .param("x", position.x()).param("y", position.y()).update();
    }

    public void removePosition(UUID planId, Target target, UUID targetId) {
        String sql = "DELETE FROM floor_plan_positions WHERE plan_id = :planId AND " + target.column() + " = :targetId";
        jdbc.sql(sql).param("planId", planId).param("targetId", targetId).update();
    }

    public void auditFloor(String event, UUID actorId, UUID floorId, String details) {
        audit("subject_floor_id", event, actorId, floorId, details);
    }

    public void auditPlan(String event, UUID actorId, UUID planId, String details) {
        audit("subject_floor_plan_id", event, actorId, planId, details);
    }

    private void audit(String column, String event, UUID actorId, UUID subjectId, String details) {
        jdbc.sql("""
                INSERT INTO audit_events (event_type, actor_user_id, %s, details)
                VALUES (:event, :actorId, :subjectId, CAST(:details AS jsonb))
                """.formatted(column)).param("event", event).param("actorId", actorId)
                .param("subjectId", subjectId).param("details", details).update();
    }
}
