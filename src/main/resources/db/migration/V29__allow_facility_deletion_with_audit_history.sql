-- Keep the original subject IDs in audit events after a facility resource is deleted.
ALTER TABLE audit_events
    DROP CONSTRAINT audit_events_subject_floor_id_fkey,
    DROP CONSTRAINT audit_events_subject_camera_id_fkey;
