ALTER TABLE evidence_media.assets ADD COLUMN object_key VARCHAR(512);

ALTER TABLE evidence_media.assets
    ALTER COLUMN content DROP NOT NULL,
    DROP CONSTRAINT IF EXISTS assets_content_size,
    ADD CONSTRAINT assets_content_size CHECK (
        (content IS NOT NULL AND octet_length(content) BETWEEN 1 AND 8388608)
        OR (content IS NULL AND object_key IS NOT NULL)
    );

ALTER TABLE video_analysis.jobs
    ADD COLUMN object_key VARCHAR(512),
    ALTER COLUMN content DROP NOT NULL,
    DROP CONSTRAINT IF EXISTS jobs_size_bytes_check,
    DROP CONSTRAINT IF EXISTS jobs_content_check,
    ADD CONSTRAINT video_analysis_jobs_size_check CHECK (size_bytes BETWEEN 1 AND 1073741824),
    ADD CONSTRAINT video_analysis_jobs_content_check CHECK (
        (content IS NOT NULL AND octet_length(content) = size_bytes)
        OR (content IS NULL AND object_key IS NOT NULL)
    );

ALTER TABLE evidence_media.unassociated_video_evidence
    ADD COLUMN object_key VARCHAR(512),
    ALTER COLUMN content DROP NOT NULL,
    DROP CONSTRAINT IF EXISTS unassociated_video_evidence_content_check,
    ADD CONSTRAINT unassociated_video_evidence_content_check CHECK (
        (content IS NOT NULL AND octet_length(content) BETWEEN 0 AND 8388608)
        OR (content IS NULL AND object_key IS NOT NULL)
    );
