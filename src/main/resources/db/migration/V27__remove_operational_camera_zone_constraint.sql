ALTER TABLE cameras
    DROP CONSTRAINT cameras_active_zone_fk,
    DROP COLUMN required_zone_status;

DROP INDEX cameras_zone_id_status_idx;
DROP INDEX users_primary_zone_id_idx;
