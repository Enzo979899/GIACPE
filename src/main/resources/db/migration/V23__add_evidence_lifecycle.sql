ALTER TABLE evidence_media.initial_captures RENAME TO assets;
ALTER TABLE evidence_media.assets
    DROP CONSTRAINT initial_captures_event_id_key,
    DROP CONSTRAINT initial_captures_content_check,
    ADD CONSTRAINT assets_content_size CHECK (octet_length(content) BETWEEN 1 AND 8388608);

ALTER TABLE initial_evidence RENAME TO detection_evidence;
ALTER TABLE detection_evidence
    DROP CONSTRAINT initial_evidence_event_id_key,
    DROP CONSTRAINT initial_evidence_evidence_type_check,
    DROP CONSTRAINT initial_evidence_media_id_event_id_fkey,
    DROP CONSTRAINT initial_evidence_check,
    ADD COLUMN suppressed_at TIMESTAMPTZ,
    ADD CONSTRAINT detection_evidence_event_type_key UNIQUE (event_id, evidence_type),
    ADD CONSTRAINT detection_evidence_media_fk
        FOREIGN KEY (media_id, event_id) REFERENCES evidence_media.assets (id, event_id),
    ADD CONSTRAINT detection_evidence_type CHECK (
        evidence_type IN ('INITIAL_CAPTURE', 'UPDATE_CAPTURE', 'SELECTED_CLIP')
    ),
    ADD CONSTRAINT detection_evidence_state CHECK (
        (failure IS NULL AND media_type IS NOT NULL AND size_bytes IS NOT NULL
            AND ((media_id IS NOT NULL AND media_id = id AND suppressed_at IS NULL)
                 OR (media_id IS NULL AND suppressed_at IS NOT NULL))
            AND ((evidence_type IN ('INITIAL_CAPTURE', 'UPDATE_CAPTURE')
                    AND media_type IN ('image/jpeg', 'image/png') AND size_bytes BETWEEN 1 AND 2097152)
                 OR (evidence_type = 'SELECTED_CLIP'
                    AND media_type = 'video/mp4' AND size_bytes BETWEEN 1 AND 8388608)))
        OR
        (failure IS NOT NULL AND failure IN ('NOT_PROVIDED', 'GENERATION_FAILED', 'DELIVERY_FAILED',
            'INVALID_IMAGE', 'STORAGE_FAILED') AND media_id IS NULL AND media_type IS NULL
            AND size_bytes IS NULL AND suppressed_at IS NULL)
    );
