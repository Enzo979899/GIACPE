CREATE TABLE resolution_requests (
    id UUID PRIMARY KEY,
    incident_id UUID NOT NULL REFERENCES incidents (id),
    author_id UUID NOT NULL REFERENCES users (id),
    description TEXT NOT NULL CHECK (description ~ '[^[:space:]]'),
    reason TEXT NOT NULL CHECK (reason ~ '[^[:space:]]'),
    submitted_at TIMESTAMPTZ NOT NULL,
    status VARCHAR(9) NOT NULL CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'CANCELLED'))
);

CREATE INDEX resolution_requests_incident_history_idx ON resolution_requests (incident_id, submitted_at, id);
CREATE UNIQUE INDEX resolution_requests_one_pending_per_incident_idx ON resolution_requests (incident_id)
    WHERE status = 'PENDING';
