DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = current_schema() AND table_name = 'audit_events'
          AND column_name = 'subject_floor_id'
    ) THEN
        CREATE TABLE IF NOT EXISTS migration_plan_activation_history (
            id BIGINT PRIMARY KEY,
            event_type VARCHAR(60) NOT NULL,
            actor_user_id UUID NOT NULL,
            subject_plan_id UUID NOT NULL,
            occurred_at TIMESTAMPTZ NOT NULL,
            details JSONB NOT NULL
        );

        INSERT INTO migration_plan_activation_history
            (id, event_type, actor_user_id, subject_plan_id, occurred_at, details)
        SELECT e.id,
               CASE e.event_type WHEN 'FLOOR_PLAN_PUBLISHED' THEN 'PLAN_ACTIVATED'
                                 WHEN 'FLOOR_PLAN_DISABLED' THEN 'PLAN_DEACTIVATED' END,
               e.actor_user_id, p.id, e.occurred_at, e.details
        FROM audit_events e
        JOIN floor_plans p ON p.id = NULLIF(e.details ->> 'planId', '')::uuid
        WHERE e.subject_floor_id IS NOT NULL
          AND e.event_type IN ('FLOOR_PLAN_PUBLISHED', 'FLOOR_PLAN_DISABLED')
        ON CONFLICT (id) DO NOTHING;
    END IF;
END $$;
