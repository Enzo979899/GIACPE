ALTER TABLE cameras
    DROP CONSTRAINT cameras_active_requires_zone,
    ADD COLUMN archived BOOLEAN NOT NULL DEFAULT FALSE,
    ADD CONSTRAINT cameras_archived_requires_inactive CHECK (NOT archived OR status = 'INACTIVE');

ALTER TABLE alerts ALTER COLUMN zone_id DROP NOT NULL;
ALTER TABLE incidents ALTER COLUMN zone_id DROP NOT NULL;
ALTER TABLE detection_events ALTER COLUMN zone_id DROP NOT NULL;

ALTER TABLE users
    ADD COLUMN archived BOOLEAN NOT NULL DEFAULT FALSE,
    ADD CONSTRAINT users_archived_requires_disabled CHECK (NOT archived OR NOT enabled);
