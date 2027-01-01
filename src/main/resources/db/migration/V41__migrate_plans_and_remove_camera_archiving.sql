ALTER TABLE floor_plans RENAME TO plans;
ALTER TABLE floor_plan_positions RENAME TO plan_positions;
ALTER TABLE audit_events RENAME COLUMN subject_floor_plan_id TO subject_plan_id;

ALTER TABLE plans RENAME CONSTRAINT floor_plans_pkey TO plans_pkey;
ALTER TABLE plans RENAME CONSTRAINT floor_plans_name_check TO plans_name_check;
ALTER TABLE plans RENAME CONSTRAINT floor_plans_image_type_check TO plans_image_type_check;
ALTER TABLE plans RENAME CONSTRAINT floor_plans_image_data_check TO plans_image_data_check;
ALTER TABLE plan_positions RENAME CONSTRAINT floor_plan_positions_plan_id_camera_id_key
    TO plan_positions_plan_id_camera_id_key;
ALTER TABLE plan_positions RENAME CONSTRAINT floor_plan_positions_x_check TO plan_positions_x_check;
ALTER TABLE plan_positions RENAME CONSTRAINT floor_plan_positions_y_check TO plan_positions_y_check;
ALTER TABLE plan_positions RENAME CONSTRAINT floor_plan_positions_plan_id_fkey TO plan_positions_plan_id_fkey;
ALTER TABLE plan_positions RENAME CONSTRAINT floor_plan_positions_camera_id_fkey TO plan_positions_camera_id_fkey;
ALTER TABLE audit_events RENAME CONSTRAINT audit_events_subject_floor_plan_id_fkey
    TO audit_events_subject_plan_id_fkey;

ALTER TABLE plans
    ADD COLUMN enabled BOOLEAN NOT NULL DEFAULT FALSE;

UPDATE plans p
SET enabled = f.enabled
FROM floors f
WHERE f.plan_id = p.id
  AND NOT f.archived;

ALTER TABLE plans
    ADD CONSTRAINT plans_enabled_requires_unarchived
        CHECK (NOT enabled OR NOT archived);

ALTER TABLE users ADD COLUMN plan_id UUID REFERENCES plans (id);

UPDATE users u
SET plan_id = f.plan_id
FROM floors f
JOIN plans p ON p.id = f.plan_id AND NOT p.archived
WHERE u.floor_id = f.id;

ALTER TABLE users
    ADD CONSTRAINT users_plan_requires_active_field_officer
        CHECK (plan_id IS NULL OR (role = 'FIELD_OFFICER' AND activation_status = 'ACTIVATED'
            AND enabled AND NOT archived));

CREATE INDEX users_plan_id_idx ON users (plan_id) WHERE plan_id IS NOT NULL;

CREATE TABLE camera_identities (
    id UUID PRIMARY KEY,
    technical_reference VARCHAR(255) NOT NULL CHECK (btrim(technical_reference) <> ''),
    deleted_at TIMESTAMPTZ
);

INSERT INTO camera_identities (id, technical_reference, deleted_at)
SELECT id, technical_reference, CASE WHEN archived THEN clock_timestamp() END
FROM cameras;

-- V29 deliberately removed the audit foreign key so deleted cameras could keep
-- their historical events. Recreate identities for those subjects before the
-- new foreign key is installed. The deterministic fallback keeps migration
-- possible for legacy events that did not record a technical reference.
INSERT INTO camera_identities (id, technical_reference, deleted_at)
SELECT historical.id,
       COALESCE(reference.technical_reference, 'deleted-camera-' || historical.id::text),
       COALESCE(reference.occurred_at, clock_timestamp())
FROM (
    SELECT DISTINCT subject_camera_id AS id
    FROM audit_events
    WHERE subject_camera_id IS NOT NULL
) historical
LEFT JOIN LATERAL (
    SELECT COALESCE(NULLIF(details ->> 'technicalReference', ''),
                    NULLIF(details ->> 'previousTechnicalReference', '')) AS technical_reference,
           occurred_at
    FROM audit_events
    WHERE subject_camera_id = historical.id
      AND COALESCE(NULLIF(details ->> 'technicalReference', ''),
                   NULLIF(details ->> 'previousTechnicalReference', '')) IS NOT NULL
    ORDER BY occurred_at DESC, id DESC
    LIMIT 1
) reference ON TRUE
WHERE NOT EXISTS (
    SELECT 1 FROM camera_identities existing WHERE existing.id = historical.id
);

CREATE FUNCTION ensure_camera_identity() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO camera_identities (id, technical_reference)
    VALUES (NEW.id, NEW.technical_reference)
    ON CONFLICT (id) DO NOTHING;
    RETURN NEW;
END;
$$;

CREATE TRIGGER cameras_identity_before_insert
    BEFORE INSERT ON cameras
    FOR EACH ROW EXECUTE FUNCTION ensure_camera_identity();

ALTER TABLE cameras
    ADD CONSTRAINT cameras_identity_fk FOREIGN KEY (id) REFERENCES camera_identities (id);

ALTER TABLE alerts
    DROP CONSTRAINT alerts_camera_id_fkey,
    ADD CONSTRAINT alerts_camera_id_fkey FOREIGN KEY (camera_id) REFERENCES camera_identities (id);

ALTER TABLE incidents
    DROP CONSTRAINT incidents_camera_id_fkey,
    ADD CONSTRAINT incidents_camera_id_fkey FOREIGN KEY (camera_id) REFERENCES camera_identities (id);

ALTER TABLE detection_events
    DROP CONSTRAINT detection_events_camera_id_fkey,
    ADD CONSTRAINT detection_events_camera_id_fkey FOREIGN KEY (camera_id) REFERENCES camera_identities (id);

ALTER TABLE detection_communication
    DROP CONSTRAINT detection_communication_camera_id_fkey,
    ADD CONSTRAINT detection_communication_camera_id_fkey FOREIGN KEY (camera_id) REFERENCES camera_identities (id);

ALTER TABLE detection_communication_outages
    DROP CONSTRAINT detection_communication_outages_camera_id_fkey,
    ADD CONSTRAINT detection_communication_outages_camera_id_fkey
        FOREIGN KEY (camera_id) REFERENCES camera_identities (id);

ALTER TABLE video_analysis.jobs
    DROP CONSTRAINT jobs_camera_id_fkey,
    ADD CONSTRAINT jobs_camera_id_fkey FOREIGN KEY (camera_id) REFERENCES camera_identities (id);

ALTER TABLE evidence_media.unassociated_video_evidence
    DROP CONSTRAINT unassociated_video_evidence_camera_id_fkey,
    ADD CONSTRAINT unassociated_video_evidence_camera_id_fkey
        FOREIGN KEY (camera_id) REFERENCES camera_identities (id);

ALTER TABLE audit_events
    ADD CONSTRAINT audit_events_subject_camera_identity_fkey
        FOREIGN KEY (subject_camera_id) REFERENCES camera_identities (id);

DELETE FROM plan_positions
WHERE camera_id IN (SELECT id FROM cameras WHERE archived);

DELETE FROM detection_communication
WHERE camera_id IN (SELECT id FROM cameras WHERE archived);

DELETE FROM cameras WHERE archived;

ALTER TABLE cameras
    DROP CONSTRAINT cameras_archived_requires_inactive,
    DROP COLUMN archived;

ALTER TABLE audit_events DROP CONSTRAINT audit_events_single_subject;

UPDATE audit_events
SET subject_plan_id = NULLIF(details ->> 'planId', '')::uuid,
    event_type = CASE event_type
        WHEN 'FLOOR_PLAN_PUBLISHED' THEN 'PLAN_ACTIVATED'
        WHEN 'FLOOR_PLAN_DISABLED' THEN 'PLAN_DEACTIVATED'
        ELSE event_type
    END
WHERE subject_floor_id IS NOT NULL
  AND event_type IN ('FLOOR_PLAN_PUBLISHED', 'FLOOR_PLAN_DISABLED');

DELETE FROM audit_events WHERE subject_floor_id IS NOT NULL;

UPDATE audit_events SET event_type = CASE event_type
    WHEN 'FLOOR_PLAN_CREATED' THEN 'PLAN_CREATED'
    WHEN 'FLOOR_PLAN_ARCHIVED' THEN 'PLAN_ARCHIVED'
    WHEN 'FLOOR_PLAN_POSITION_CHANGED' THEN 'PLAN_POSITION_CHANGED'
    ELSE event_type
END;

ALTER TABLE audit_events DROP COLUMN subject_floor_id;

ALTER TABLE audit_events
    ADD CONSTRAINT audit_events_single_subject CHECK (
        num_nonnulls(subject_user_id, subject_camera_id, subject_plan_id,
                     subject_alert_id, subject_incident_id) = 1
    );

DROP INDEX users_floor_id_idx;

ALTER TABLE users
    DROP CONSTRAINT users_floor_requires_active_field_officer,
    DROP COLUMN floor_id;

DROP TABLE floors;
