DELETE FROM floor_plan_positions WHERE zone_id IS NOT NULL;

DELETE FROM audit_events
WHERE subject_zone_id IS NOT NULL
   OR event_type = 'USER_PRIMARY_ZONE_CHANGED'
   OR (event_type = 'FLOOR_PLAN_POSITION_CHANGED' AND details ->> 'target' = 'ZONE');

UPDATE audit_events
SET details = details - ARRAY['zoneId', 'previousZoneId', 'primaryZoneId', 'previousPrimaryZoneId']
WHERE jsonb_typeof(details) = 'object'
  AND details ?| ARRAY['zoneId', 'previousZoneId', 'primaryZoneId', 'previousPrimaryZoneId'];

ALTER TABLE audit_events
    DROP CONSTRAINT audit_events_single_subject,
    DROP COLUMN subject_zone_id,
    ADD CONSTRAINT audit_events_single_subject CHECK (
        num_nonnulls(subject_user_id, subject_camera_id, subject_floor_id,
                     subject_floor_plan_id, subject_alert_id, subject_incident_id) = 1
    );

ALTER TABLE floor_plan_positions
    DROP COLUMN zone_id,
    ALTER COLUMN camera_id SET NOT NULL;

ALTER TABLE users DROP COLUMN primary_zone_id;
ALTER TABLE cameras DROP COLUMN zone_id;
ALTER TABLE alerts DROP COLUMN zone_id;
ALTER TABLE incidents DROP COLUMN zone_id;
ALTER TABLE detection_events DROP COLUMN zone_id;

DROP TABLE zones;
