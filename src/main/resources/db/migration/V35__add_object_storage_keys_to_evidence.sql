ALTER TABLE detection_evidence
    ADD COLUMN storage_key VARCHAR(512);

ALTER TABLE detection_evidence
    DROP CONSTRAINT detection_evidence_state;

ALTER TABLE detection_evidence
    ADD CONSTRAINT detection_evidence_state CHECK (
        (failure IS NULL AND media_type IS NOT NULL AND size_bytes IS NOT NULL
            AND ((media_id IS NOT NULL OR storage_key IS NOT NULL) AND suppressed_at IS NULL
                 OR media_id IS NULL AND storage_key IS NULL AND suppressed_at IS NOT NULL)
            AND ((evidence_type IN ('INITIAL_CAPTURE', 'UPDATE_CAPTURE')
                    AND media_type IN ('image/jpeg', 'image/png') AND size_bytes BETWEEN 1 AND 2097152)
                 OR (evidence_type = 'SELECTED_CLIP'
                    AND media_type = 'video/mp4' AND size_bytes BETWEEN 1 AND 8388608)))
        OR
        (failure IS NOT NULL AND failure IN ('NOT_PROVIDED', 'GENERATION_FAILED', 'DELIVERY_FAILED',
            'INVALID_IMAGE', 'STORAGE_FAILED') AND media_id IS NULL AND storage_key IS NULL
            AND media_type IS NULL AND size_bytes IS NULL AND suppressed_at IS NULL)
    );
