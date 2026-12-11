CREATE TABLE incident_reports (
    incident_id UUID PRIMARY KEY REFERENCES incidents (id) ON DELETE CASCADE,
    author_id UUID NOT NULL REFERENCES users (id),
    content TEXT NOT NULL CHECK (content ~ '[^[:space:]]'),
    completed_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);

ALTER TABLE detection_events
    ADD COLUMN recovered BOOLEAN,
    ADD COLUMN previous_max_priority VARCHAR(6)
        CHECK (previous_max_priority IN ('LOW', 'MEDIUM', 'HIGH'));

CREATE INDEX detection_events_alert_history_idx ON detection_events (alert_id, received_at, sequence);
