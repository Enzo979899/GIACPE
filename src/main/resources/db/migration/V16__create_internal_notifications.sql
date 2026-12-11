CREATE TABLE internal_notifications (
    id UUID NOT NULL,
    recipient_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    event_type TEXT NOT NULL,
    description TEXT NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    reference_type TEXT NOT NULL CHECK (reference_type IN ('ALERT', 'INCIDENT', 'RESOLUTION_REQUEST')),
    reference_id UUID NOT NULL,
    PRIMARY KEY (id, recipient_id)
);

CREATE INDEX internal_notifications_inbox_idx
    ON internal_notifications (recipient_id, occurred_at DESC, id DESC);
