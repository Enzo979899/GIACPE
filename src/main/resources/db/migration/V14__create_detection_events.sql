CREATE TABLE detection_events (
    event_id UUID PRIMARY KEY,
    situation_id UUID NOT NULL,
    kind VARCHAR(16) NOT NULL,
    sequence BIGINT NOT NULL,
    alert_id UUID NOT NULL REFERENCES alerts (id),
    camera_id UUID NOT NULL REFERENCES cameras (id),
    zone_id UUID NOT NULL REFERENCES zones (id),
    detection_type VARCHAR(255) NOT NULL CHECK (btrim(detection_type) <> ''),
    priority VARCHAR(6) NOT NULL CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH')),
    detected_at TIMESTAMPTZ NOT NULL,
    received_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT detection_events_situation_sequence_key UNIQUE (situation_id, sequence),
    CONSTRAINT detection_events_start_only CHECK (kind = 'INICIO' AND sequence = 1)
);

CREATE UNIQUE INDEX detection_events_initial_alert_idx ON detection_events (alert_id)
    WHERE kind = 'INICIO';
