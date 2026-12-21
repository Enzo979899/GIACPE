CREATE EXTENSION IF NOT EXISTS pgcrypto;

ALTER TABLE detection_events
    ADD COLUMN ai_report_fingerprint VARCHAR(64);

UPDATE detection_events
SET ai_report_fingerprint = encode(digest(ai_report, 'sha256'), 'hex')
WHERE ai_report IS NOT NULL;

ALTER TABLE detection_events
    ADD CONSTRAINT detection_events_ai_report_fingerprint_format
        CHECK (ai_report_fingerprint IS NULL OR ai_report_fingerprint ~ '^[0-9a-f]{64}$');
