CREATE TABLE detection_communication (
    camera_id UUID PRIMARY KEY REFERENCES cameras (id) ON DELETE CASCADE,
    deadline TIMESTAMPTZ,
    last_interruption_at TIMESTAMPTZ
);

CREATE INDEX detection_communication_deadline_idx ON detection_communication (deadline)
    WHERE deadline IS NOT NULL;

CREATE TABLE detection_communication_outages (
    id UUID PRIMARY KEY,
    camera_id UUID NOT NULL REFERENCES cameras (id) ON DELETE CASCADE,
    occurred_at TIMESTAMPTZ NOT NULL,
    cause VARCHAR(255)
);

CREATE TABLE interrupted_detection_tracking (
    situation_id UUID PRIMARY KEY,
    alert_id UUID NOT NULL REFERENCES alerts (id) ON DELETE CASCADE,
    outage_id UUID NOT NULL REFERENCES detection_communication_outages (id) ON DELETE CASCADE
);

CREATE INDEX interrupted_detection_tracking_alert_idx ON interrupted_detection_tracking (alert_id);
CREATE INDEX detection_events_camera_situation_idx ON detection_events (camera_id, situation_id, sequence DESC);
