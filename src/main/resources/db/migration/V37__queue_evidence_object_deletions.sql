CREATE TABLE evidence_object_deletions (
    object_key VARCHAR(512) PRIMARY KEY,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX evidence_object_deletions_due ON evidence_object_deletions (next_attempt_at, object_key);
