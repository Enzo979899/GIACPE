package dev.enzo.giacpe.facility.infrastructure.persistence;

import dev.enzo.giacpe.facility.application.port.PlanAudit.PlanArchived;
import dev.enzo.giacpe.facility.application.port.PlanAudit.PlanActivated;
import dev.enzo.giacpe.facility.application.port.PlanAudit.PlanCreated;
import dev.enzo.giacpe.facility.application.port.PlanAudit.PlanDeactivated;
import dev.enzo.giacpe.facility.application.port.PlanAudit.PlanEvent;
import dev.enzo.giacpe.facility.application.port.PlanAudit.PositionChanged;
import dev.enzo.giacpe.facility.application.port.PlanRepository;
import dev.enzo.giacpe.facility.domain.model.Plan;
import dev.enzo.giacpe.facility.domain.model.Plan.Image;
import dev.enzo.giacpe.facility.domain.model.Plan.Position;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class PostgresPlanRepositoryAdapter implements PlanRepository {

    private static final String PLANS = """
            SELECT p.id, p.name, p.enabled
            FROM plans p
            WHERE NOT p.archived
            """;

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public PostgresPlanRepositoryAdapter(JdbcClient jdbc, JsonMapper json) {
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
    public List<Plan> plans() {
        return jdbc.sql(PLANS + " ORDER BY p.name, p.id").query(Plan.class).list();
    }

    @Override
    public Optional<Plan> plan(UUID id) {
        return jdbc.sql(PLANS + " AND p.id = :id").param("id", id).query(Plan.class).optional();
    }

    @Override
    public Optional<Image> image(UUID id) {
        return jdbc.sql("""
                SELECT image_type, image_data FROM plans WHERE id = :id AND NOT archived
                """).param("id", id)
                .query((row, index) -> new Image(row.getString("image_type"), row.getBytes("image_data")))
                .optional();
    }

    @Override
    public void insertPlan(UUID id, String name, Image image) {
        jdbc.sql("""
                INSERT INTO plans (id, name, image_type, image_data)
                VALUES (:id, :name, :type, :data)
                """).param("id", id).param("name", name)
                .param("type", image.contentType()).param("data", image.data()).update();
    }

    @Override
    public List<Plan> archivedPlans() {
        return jdbc.sql("""
                SELECT id, name, FALSE AS enabled
                FROM plans WHERE archived ORDER BY name, id
                """).query(Plan.class).list();
    }

    @Override
    public boolean restorePlan(UUID id) {
        return jdbc.sql("UPDATE plans SET archived = FALSE WHERE id = :id AND archived")
                .param("id", id).update() == 1;
    }

    @Override
    public void archivePlan(UUID id) {
        jdbc.sql("UPDATE plans SET archived = TRUE WHERE id = :id").param("id", id).update();
    }

    @Override
    public List<Position> positions(UUID planId) {
        return jdbc.sql("""
                SELECT p.camera_id AS target_id, p.x, p.y FROM plan_positions p
                JOIN cameras c ON c.id = p.camera_id
                WHERE p.plan_id = :planId ORDER BY p.camera_id
                """).param("planId", planId).query(Position.class).list();
    }

    @Override
    public Optional<Position> position(UUID planId, UUID cameraId) {
        return jdbc.sql("""
                SELECT camera_id AS target_id, x, y FROM plan_positions
                WHERE plan_id = :planId AND camera_id = :cameraId
                """).param("planId", planId).param("cameraId", cameraId).query(Position.class).optional();
    }

    @Override
    public boolean lockCamera(UUID cameraId) {
        return jdbc.sql("SELECT id FROM cameras WHERE id = :id FOR SHARE")
                .param("id", cameraId).query(UUID.class).optional().isPresent();
    }

    @Override
    public void setEnabled(UUID planId, boolean enabled) {
        jdbc.sql("UPDATE plans SET enabled = :enabled WHERE id = :id")
                .param("id", planId).param("enabled", enabled).update();
    }

    @Override
    public boolean hasAssignedOfficers(UUID planId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM users WHERE plan_id = :id)")
                .param("id", planId).query(Boolean.class).single();
    }

    @Override
    public boolean conflicts(UUID planId, UUID cameraId) {
        return jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM plan_positions p JOIN plans f ON f.id = p.plan_id
                    WHERE f.enabled AND p.plan_id <> :planId AND p.camera_id = :cameraId
                )
                """).param("planId", planId).param("cameraId", cameraId).query(Boolean.class).single();
    }

    @Override
    public boolean conflictsOnActivation(UUID planId) {
        return jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM plan_positions candidate
                    JOIN plan_positions existing
                        ON candidate.camera_id = existing.camera_id
                    JOIN cameras c ON c.id = candidate.camera_id
                    JOIN plans f ON f.id = existing.plan_id
                    WHERE candidate.plan_id = :planId AND f.enabled
                )
                """).param("planId", planId).query(Boolean.class).single();
    }

    @Override
    public void savePosition(UUID planId, Position position) {
        jdbc.sql("""
                INSERT INTO plan_positions (plan_id, camera_id, x, y) VALUES (:planId, :cameraId, :x, :y)
                ON CONFLICT (plan_id, camera_id) DO UPDATE SET x = EXCLUDED.x, y = EXCLUDED.y
                """).param("planId", planId).param("cameraId", position.targetId())
                .param("x", position.x()).param("y", position.y()).update();
    }

    @Override
    public void removePosition(UUID planId, UUID cameraId) {
        jdbc.sql("DELETE FROM plan_positions WHERE plan_id = :planId AND camera_id = :cameraId")
                .param("planId", planId).param("cameraId", cameraId).update();
    }

    @Override
    public void auditPlan(UUID actorId, UUID planId, PlanEvent event) {
        String eventType = switch (event) {
            case PlanCreated ignored -> "PLAN_CREATED";
            case PlanActivated ignored -> "PLAN_ACTIVATED";
            case PlanDeactivated ignored -> "PLAN_DEACTIVATED";
            case PlanArchived ignored -> "PLAN_ARCHIVED";
            case PositionChanged ignored -> "PLAN_POSITION_CHANGED";
        };
        audit("subject_plan_id", eventType, actorId, planId, json.writeValueAsString(event));
    }

    private void audit(String column, String event, UUID actorId, UUID subjectId, String details) {
        jdbc.sql("""
                INSERT INTO audit_events (event_type, actor_user_id, %s, details)
                VALUES (:event, :actorId, :subjectId, CAST(:details AS jsonb))
                """.formatted(column)).param("event", event).param("actorId", actorId)
                .param("subjectId", subjectId).param("details", details).update();
    }
}
