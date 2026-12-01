CREATE TABLE zones (
    id UUID PRIMARY KEY,
    name VARCHAR(255) NOT NULL CHECK (btrim(name) <> ''),
    status VARCHAR(8) NOT NULL CHECK (status IN ('ACTIVE', 'INACTIVE'))
);

ALTER TABLE audit_events
    ALTER COLUMN subject_user_id DROP NOT NULL,
    ADD COLUMN subject_zone_id UUID REFERENCES zones (id),
    ADD CONSTRAINT audit_events_single_subject CHECK (
        (subject_user_id IS NOT NULL) <> (subject_zone_id IS NOT NULL)
    );

CREATE INDEX audit_events_subject_zone_id_idx ON audit_events (subject_zone_id)
    WHERE subject_zone_id IS NOT NULL;
