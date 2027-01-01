package dev.enzo.giacpe.facility;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ZoneRemovalMigrationIntegrationTest {

    @Test
    void removesHistoricalZonesWithoutLosingCasesOrCameraPositions() {
        try (var postgres = new PostgreSQLContainer("postgres:17-alpine")) {
            postgres.start();
            var dataSource = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
            Flyway.configure().dataSource(dataSource).target("27").load().migrate();
            JdbcClient jdbc = JdbcClient.create(dataSource);

            jdbc.sql("""
                    DO $$
                    DECLARE
                        zone UUID := gen_random_uuid();
                        camera UUID := gen_random_uuid();
                        alert UUID := gen_random_uuid();
                        incident UUID := gen_random_uuid();
                        plan UUID := gen_random_uuid();
                        actor UUID := gen_random_uuid();
                    BEGIN
                        INSERT INTO zones (id, name, status) VALUES (zone, 'Historical zone', 'ACTIVE');
                        INSERT INTO users (id, name, email, role, activation_status)
                        VALUES (actor, 'Historical actor', 'migration@example.test', 'GLOBAL_ADMIN', 'PENDING');
                        INSERT INTO cameras (id, technical_reference, status, zone_id)
                        VALUES (camera, 'Retained camera', 'ACTIVE', zone);
                        INSERT INTO alerts (id, camera_id, zone_id, detected_at, detection_type, max_priority, status)
                        VALUES (alert, camera, zone, now(), 'SMOKE', 'HIGH', 'CONFIRMED');
                        INSERT INTO incidents (id, alert_id, camera_id, zone_id, max_priority, status)
                        VALUES (incident, alert, camera, zone, 'HIGH', 'OPEN');
                        INSERT INTO floor_plans (id, name, image_type, image_data)
                        VALUES (plan, 'Retained plan', 'image/png', decode('01', 'hex'));
                        INSERT INTO floor_plan_positions (plan_id, camera_id, zone_id, x, y)
                        VALUES (plan, camera, NULL, 0.1, 0.2), (plan, NULL, zone, 0.3, 0.4);
                        INSERT INTO audit_events (event_type, actor_user_id, subject_zone_id) VALUES ('ZONE_CREATED', actor, zone);
                        INSERT INTO audit_events (event_type, actor_user_id, subject_floor_plan_id, details)
                        VALUES ('FLOOR_PLAN_POSITION_CHANGED', actor, plan, jsonb_build_object('target', 'ZONE', 'targetId', zone));
                        INSERT INTO audit_events (event_type, actor_user_id, subject_camera_id, details)
                        VALUES ('CAMERA_UPDATED', actor, camera, jsonb_build_object('zoneId', zone, 'status', 'ACTIVE'));
                    END $$;
                    """).update();

            Flyway.configure().dataSource(dataSource).load().migrate();

            assertEquals(1, count(jdbc, """
                    SELECT count(*) FROM alerts a
                    JOIN incidents i ON i.alert_id = a.id AND i.camera_id = a.camera_id
                    JOIN cameras c ON c.id = a.camera_id
                    WHERE a.status = 'CONFIRMED' AND i.status = 'OPEN' AND c.technical_reference = 'Retained camera'
                    """));
            assertEquals(1, count(jdbc, "SELECT count(*) FROM plan_positions WHERE x = 0.1 AND y = 0.2"));
            assertEquals(1, count(jdbc, "SELECT count(*) FROM plan_positions"));
            assertEquals(1, count(jdbc, "SELECT count(*) FROM audit_events WHERE details = '{\"status\":\"ACTIVE\"}'"));
            assertEquals(1, count(jdbc, "SELECT count(*) FROM audit_events"));
            assertEquals(0, count(jdbc, """
                    SELECT count(*) FROM information_schema.columns
                    WHERE table_schema = current_schema()
                      AND (table_name = 'zones' OR column_name IN ('zone_id', 'primary_zone_id', 'subject_zone_id'))
                    """));
        }
    }

    @Test
    void backfillsIdentitiesForDeletedCamerasBeforeAddingHistoricalForeignKey() {
        try (var postgres = new PostgreSQLContainer("postgres:17-alpine")) {
            postgres.start();
            var dataSource = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
            Flyway.configure().dataSource(dataSource).target("40").load().migrate();
            JdbcClient jdbc = JdbcClient.create(dataSource);

            jdbc.sql("""
                    DO $$
                    DECLARE
                        camera UUID := gen_random_uuid();
                        actor UUID := gen_random_uuid();
                    BEGIN
                        INSERT INTO users (id, name, email, role, activation_status)
                        VALUES (actor, 'Deleted camera actor', 'deleted-camera-migration@example.test', 'GLOBAL_ADMIN', 'PENDING');
                        INSERT INTO cameras (id, technical_reference, status)
                        VALUES (camera, 'deleted-camera-01', 'INACTIVE');
                        INSERT INTO audit_events (event_type, actor_user_id, subject_camera_id, details)
                        VALUES ('CAMERA_DELETED', actor, camera,
                                jsonb_build_object('technicalReference', 'deleted-camera-01', 'status', 'INACTIVE'));
                        DELETE FROM cameras WHERE id = camera;
                    END $$;
                    """).update();

            Flyway.configure().dataSource(dataSource).load().migrate();

            assertEquals(0, count(jdbc, "SELECT count(*) FROM cameras WHERE technical_reference = 'deleted-camera-01'"));
            assertEquals(1, count(jdbc, """
                    SELECT count(*) FROM camera_identities
                    WHERE technical_reference = 'deleted-camera-01'
                      AND deleted_at IS NOT NULL
                    """));
            assertEquals(1, count(jdbc, """
                    SELECT count(*) FROM audit_events
                    WHERE event_type = 'CAMERA_DELETED'
                      AND details ->> 'technicalReference' = 'deleted-camera-01'
                    """));
            assertEquals(1, count(jdbc, """
                    SELECT count(*)
                    FROM pg_constraint
                    WHERE conname = 'audit_events_subject_camera_identity_fkey'
                    """));
        }
    }

    @Test
    void preservesActivationHistoryAcrossV41AndResumesAtV43() {
        try (var postgres = new PostgreSQLContainer("postgres:17-alpine")) {
            postgres.start();
            var dataSource = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
            Flyway.configure().dataSource(dataSource).target("40").load().migrate();
            JdbcClient jdbc = JdbcClient.create(dataSource);
            UUID actor = UUID.randomUUID();
            UUID plan = UUID.randomUUID();

            jdbc.sql("""
                    INSERT INTO users (id, name, email, role, activation_status)
                    VALUES (:id, 'Plan history actor', :email, 'GLOBAL_ADMIN', 'PENDING')
                    """).param("id", actor).param("email", "plan-history-" + actor + "@example.test").update();
            jdbc.sql("""
                    INSERT INTO floor_plans (id, name, image_type, image_data)
                    VALUES (:id, 'Historical plan', 'image/png', decode('01', 'hex'))
                    """).param("id", plan).update();
            UUID floor = UUID.randomUUID();
            jdbc.sql("INSERT INTO floors (id, name, plan_id) VALUES (:id, 'Historical floor', :plan)")
                    .param("id", floor).param("plan", plan).update();
            jdbc.sql("""
                    INSERT INTO audit_events (event_type, actor_user_id, subject_floor_id, occurred_at, details)
                    VALUES
                        ('FLOOR_PLAN_PUBLISHED', :actor, :floor, '2026-01-01T10:00:00Z',
                         jsonb_build_object('planId', :planId, 'note', 'original activation')),
                        ('FLOOR_PLAN_DISABLED', :actor, :floor, '2026-01-02T10:00:00Z',
                         jsonb_build_object('planId', :planId, 'note', 'original deactivation'))
                    """).param("actor", actor).param("floor", floor).param("planId", plan).update();
            var before = jdbc.sql("SELECT id, actor_user_id, occurred_at, details FROM audit_events ORDER BY id")
                    .query().listOfRows();

            Flyway.configure().dataSource(dataSource).target("42").load().migrate();
            assertEquals(0, count(jdbc, "SELECT count(*) FROM audit_events"));
            assertEquals(2, count(jdbc, "SELECT count(*) FROM migration_plan_activation_history"));
            assertEquals(1545937666, jdbc.sql("SELECT checksum FROM flyway_schema_history WHERE version = '41'")
                    .query(Integer.class).single());

            var flyway = Flyway.configure().dataSource(dataSource).load();
            flyway.migrate();
            flyway.validate();
            flyway.migrate();
            assertEquals(before, jdbc.sql("SELECT id, actor_user_id, occurred_at, details FROM audit_events ORDER BY id")
                    .query().listOfRows());
            assertTrue(jdbc.sql("SELECT to_regclass('migration_plan_activation_history') IS NULL")
                    .query(Boolean.class).single());

            assertEquals(1, jdbc.sql("""
                    SELECT count(*) FROM audit_events
                    WHERE event_type = 'PLAN_ACTIVATED'
                      AND subject_plan_id = :planId
                    """).param("planId", plan).query(Integer.class).single());
            assertEquals(1, jdbc.sql("""
                    SELECT count(*) FROM audit_events
                    WHERE event_type = 'PLAN_DEACTIVATED'
                      AND subject_plan_id = :planId
                    """).param("planId", plan).query(Integer.class).single());
        }
    }

    @Test
    void installsFromScratchWithTheAppliedV41ChecksumAndNoStagingStructures() {
        try (var postgres = new PostgreSQLContainer("postgres:17-alpine")) {
            postgres.start();
            var dataSource = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
            var flyway = Flyway.configure().dataSource(dataSource).load();
            flyway.migrate();
            flyway.validate();
            JdbcClient jdbc = JdbcClient.create(dataSource);
            assertEquals(1545937666, jdbc.sql("SELECT checksum FROM flyway_schema_history WHERE version = '41'")
                    .query(Integer.class).single());
            assertTrue(jdbc.sql("SELECT to_regclass('migration_plan_activation_history') IS NULL")
                    .query(Boolean.class).single());
            assertEquals("43", flyway.info().current().getVersion().getVersion());
        }
    }

    @Test
    void upgradesAlreadyMigratedInstallationsWithoutInventingLostHistory() {
        try (var postgres = new PostgreSQLContainer("postgres:17-alpine")) {
            postgres.start();
            var dataSource = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
            Flyway.configure().dataSource(dataSource).skipDefaultCallbacks(true).target("42").load().migrate();
            var flyway = Flyway.configure().dataSource(dataSource).load();
            flyway.migrate();
            flyway.validate();
            JdbcClient jdbc = JdbcClient.create(dataSource);
            assertEquals(0, count(jdbc, "SELECT count(*) FROM audit_events"));
            assertTrue(jdbc.sql("SELECT to_regclass('migration_plan_activation_history') IS NULL")
                    .query(Boolean.class).single());
        }
    }

    private static int count(JdbcClient jdbc, String sql) {
        return jdbc.sql(sql).query(Integer.class).single();
    }
}
