ALTER TABLE zones ADD CONSTRAINT zones_id_status_key UNIQUE (id, status);

CREATE TABLE cameras (
    id UUID PRIMARY KEY,
    technical_reference VARCHAR(255) NOT NULL UNIQUE CHECK (btrim(technical_reference) <> ''),
    status VARCHAR(8) NOT NULL CHECK (status IN ('ACTIVE', 'INACTIVE')),
    zone_id UUID REFERENCES zones (id),
    required_zone_status VARCHAR(8) GENERATED ALWAYS AS (
        CASE WHEN status = 'ACTIVE' THEN 'ACTIVE' END
    ) STORED,
    CONSTRAINT cameras_active_requires_zone CHECK (status <> 'ACTIVE' OR zone_id IS NOT NULL),
    CONSTRAINT cameras_active_zone_fk FOREIGN KEY (zone_id, required_zone_status) REFERENCES zones (id, status)
);

CREATE INDEX cameras_zone_id_status_idx ON cameras (zone_id, status);

ALTER TABLE audit_events
    DROP CONSTRAINT audit_events_single_subject,
    ADD COLUMN subject_camera_id UUID REFERENCES cameras (id),
    ADD CONSTRAINT audit_events_single_subject CHECK (
        num_nonnulls(subject_user_id, subject_zone_id, subject_camera_id) = 1
    );

CREATE INDEX audit_events_subject_camera_id_idx ON audit_events (subject_camera_id)
    WHERE subject_camera_id IS NOT NULL;
