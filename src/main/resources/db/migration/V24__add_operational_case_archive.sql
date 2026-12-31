ALTER TABLE alerts
    ADD COLUMN archived_at TIMESTAMPTZ,
    ADD CONSTRAINT alerts_archive_requires_review CHECK (archived_at IS NULL OR status <> 'PENDING');

CREATE INDEX alerts_archived_idx ON alerts (archived_at DESC, id) WHERE archived_at IS NOT NULL;
