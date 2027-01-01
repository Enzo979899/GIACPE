DO $$
BEGIN
    IF to_regclass('migration_plan_activation_history') IS NOT NULL THEN
        INSERT INTO audit_events
            (id, event_type, actor_user_id, subject_plan_id, occurred_at, details)
            OVERRIDING SYSTEM VALUE
        SELECT id, event_type, actor_user_id, subject_plan_id, occurred_at, details
        FROM migration_plan_activation_history;

        DROP TABLE migration_plan_activation_history;
    END IF;
END $$;
