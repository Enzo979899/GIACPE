ALTER TABLE users
    DROP CONSTRAINT users_primary_zone_requires_field_officer,
    ADD COLUMN floor_id UUID REFERENCES floors (id),
    ADD CONSTRAINT users_floor_requires_active_field_officer
        CHECK (floor_id IS NULL OR (role = 'FIELD_OFFICER' AND activation_status = 'ACTIVATED'
            AND enabled AND NOT archived));

CREATE INDEX users_floor_id_idx ON users (floor_id) WHERE floor_id IS NOT NULL;
