CREATE TABLE floor_plans (
    id UUID PRIMARY KEY,
    name VARCHAR(150) NOT NULL CHECK (btrim(name) <> ''),
    image_type VARCHAR(10) NOT NULL CHECK (image_type IN ('image/png', 'image/jpeg')),
    image_data BYTEA NOT NULL CHECK (octet_length(image_data) BETWEEN 1 AND 10485760),
    archived BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE floors (
    id UUID PRIMARY KEY,
    name VARCHAR(150) NOT NULL CHECK (btrim(name) <> ''),
    plan_id UUID UNIQUE REFERENCES floor_plans (id),
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    archived BOOLEAN NOT NULL DEFAULT FALSE,
    CHECK (NOT enabled OR (plan_id IS NOT NULL AND NOT archived))
);

CREATE TABLE floor_plan_positions (
    plan_id UUID NOT NULL REFERENCES floor_plans (id),
    camera_id UUID REFERENCES cameras (id),
    zone_id UUID REFERENCES zones (id),
    x NUMERIC NOT NULL CHECK (x BETWEEN 0 AND 1),
    y NUMERIC NOT NULL CHECK (y BETWEEN 0 AND 1),
    CHECK (num_nonnulls(camera_id, zone_id) = 1),
    UNIQUE (plan_id, camera_id),
    UNIQUE (plan_id, zone_id)
);

ALTER TABLE audit_events
    DROP CONSTRAINT audit_events_single_subject,
    ADD COLUMN subject_floor_id UUID REFERENCES floors (id),
    ADD COLUMN subject_floor_plan_id UUID REFERENCES floor_plans (id),
    ADD CONSTRAINT audit_events_single_subject CHECK (
        num_nonnulls(subject_user_id, subject_zone_id, subject_camera_id, subject_floor_id, subject_floor_plan_id) = 1
    );
