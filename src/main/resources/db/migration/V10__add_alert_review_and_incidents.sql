CREATE TABLE alerts (
    id UUID PRIMARY KEY,
    camera_id UUID NOT NULL REFERENCES cameras (id),
    zone_id UUID NOT NULL REFERENCES zones (id),
    detected_at TIMESTAMPTZ NOT NULL,
    detection_type TEXT NOT NULL CHECK (btrim(detection_type) <> ''),
    max_priority VARCHAR(6) NOT NULL CHECK (max_priority IN ('LOW', 'MEDIUM', 'HIGH')),
    status VARCHAR(9) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'CONFIRMED', 'DISCARDED')),
    evidence_available BOOLEAN NOT NULL DEFAULT FALSE,
    confirmed_alert_id UUID UNIQUE GENERATED ALWAYS AS (
        CASE WHEN status = 'CONFIRMED' THEN id END
    ) STORED
);

CREATE INDEX alerts_pending_idx ON alerts (detected_at DESC, id) WHERE status = 'PENDING';

CREATE TABLE alert_history (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    alert_id UUID NOT NULL REFERENCES alerts (id),
    occurred_at TIMESTAMPTZ NOT NULL,
    description TEXT NOT NULL CHECK (btrim(description) <> '')
);

CREATE INDEX alert_history_alert_id_idx ON alert_history (alert_id, occurred_at, id);

CREATE TABLE incidents (
    id UUID PRIMARY KEY,
    alert_id UUID NOT NULL UNIQUE REFERENCES alerts (confirmed_alert_id),
    camera_id UUID NOT NULL REFERENCES cameras (id),
    zone_id UUID NOT NULL REFERENCES zones (id),
    max_priority VARCHAR(6) NOT NULL CHECK (max_priority IN ('LOW', 'MEDIUM', 'HIGH')),
    status VARCHAR(11) NOT NULL CHECK (status IN ('OPEN', 'IN_PROGRESS', 'RESOLVED'))
);

-- A confirmation and its incident can be written in sequence inside the same transaction.
ALTER TABLE alerts ADD CONSTRAINT alerts_confirmed_incident_fk
    FOREIGN KEY (confirmed_alert_id) REFERENCES incidents (alert_id) DEFERRABLE INITIALLY DEFERRED;

ALTER TABLE audit_events
    DROP CONSTRAINT audit_events_single_subject,
    ADD COLUMN subject_alert_id UUID REFERENCES alerts (id),
    ADD COLUMN subject_incident_id UUID REFERENCES incidents (id),
    ADD CONSTRAINT audit_events_single_subject CHECK (
        num_nonnulls(subject_user_id, subject_zone_id, subject_camera_id, subject_floor_id,
                     subject_floor_plan_id, subject_alert_id, subject_incident_id) = 1
    );

CREATE INDEX audit_events_subject_alert_id_idx ON audit_events (subject_alert_id)
    WHERE subject_alert_id IS NOT NULL;
CREATE INDEX audit_events_subject_incident_id_idx ON audit_events (subject_incident_id)
    WHERE subject_incident_id IS NOT NULL;
