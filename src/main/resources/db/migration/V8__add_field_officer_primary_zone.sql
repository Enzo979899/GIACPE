ALTER TABLE users
    ADD COLUMN primary_zone_id UUID REFERENCES zones (id),
    ADD CONSTRAINT users_primary_zone_requires_field_officer
        CHECK (primary_zone_id IS NULL OR role = 'FIELD_OFFICER');

CREATE INDEX users_primary_zone_id_idx ON users (primary_zone_id)
    WHERE primary_zone_id IS NOT NULL;
