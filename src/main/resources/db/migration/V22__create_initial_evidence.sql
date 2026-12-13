CREATE SCHEMA evidence_media;

CREATE TABLE evidence_media.initial_captures (
    id UUID PRIMARY KEY,
    event_id UUID NOT NULL UNIQUE REFERENCES detection_events (event_id) ON DELETE CASCADE,
    content BYTEA NOT NULL CHECK (octet_length(content) BETWEEN 1 AND 2097152),
    UNIQUE (id, event_id)
);

CREATE TABLE initial_evidence (
    id UUID PRIMARY KEY,
    event_id UUID NOT NULL UNIQUE REFERENCES detection_events (event_id) ON DELETE CASCADE,
    evidence_type VARCHAR(32) NOT NULL CHECK (evidence_type = 'INITIAL_CAPTURE'),
    media_id UUID,
    media_type VARCHAR(32),
    size_bytes INTEGER,
    failure VARCHAR(32),
    FOREIGN KEY (media_id, event_id) REFERENCES evidence_media.initial_captures (id, event_id) ON DELETE CASCADE,
    CHECK (
        (failure IS NULL AND media_id IS NOT NULL AND media_id = id
            AND media_type IS NOT NULL AND media_type IN ('image/jpeg', 'image/png')
            AND size_bytes IS NOT NULL AND size_bytes BETWEEN 1 AND 2097152)
        OR
        (failure IS NOT NULL AND failure IN ('NOT_PROVIDED', 'GENERATION_FAILED', 'DELIVERY_FAILED',
            'INVALID_IMAGE', 'STORAGE_FAILED') AND media_id IS NULL AND media_type IS NULL AND size_bytes IS NULL)
    )
);
