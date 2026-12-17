CREATE INDEX detection_communication_outages_camera_idx
    ON detection_communication_outages (camera_id);

ALTER TABLE detection_communication_outages
    DROP CONSTRAINT detection_communication_outages_camera_id_fkey,
    ADD CONSTRAINT detection_communication_outages_camera_id_fkey
        FOREIGN KEY (camera_id) REFERENCES cameras (id) ON DELETE RESTRICT;
