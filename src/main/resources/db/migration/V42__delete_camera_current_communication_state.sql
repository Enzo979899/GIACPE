ALTER TABLE detection_communication
    DROP CONSTRAINT detection_communication_camera_id_fkey,
    ADD CONSTRAINT detection_communication_camera_id_fkey
        FOREIGN KEY (camera_id) REFERENCES cameras (id) ON DELETE CASCADE;
