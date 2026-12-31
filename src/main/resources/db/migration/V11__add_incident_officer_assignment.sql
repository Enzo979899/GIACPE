ALTER TABLE incidents ADD COLUMN responsible_officer_id UUID REFERENCES users (id);

CREATE INDEX incidents_responsible_officer_id_idx ON incidents (responsible_officer_id)
    WHERE responsible_officer_id IS NOT NULL;
