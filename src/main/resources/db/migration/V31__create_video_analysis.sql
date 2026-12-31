CREATE SCHEMA video_analysis;

CREATE TABLE video_analysis.jobs (
    id UUID PRIMARY KEY,
    video_id UUID NOT NULL UNIQUE,
    camera_id UUID NOT NULL REFERENCES cameras (id),
    file_name VARCHAR(255) NOT NULL,
    media_type VARCHAR(64) NOT NULL CHECK (media_type = 'video/mp4'),
    size_bytes INTEGER NOT NULL CHECK (size_bytes BETWEEN 1 AND 52428800),
    content BYTEA NOT NULL CHECK (octet_length(content) = size_bytes),
    download_token_hash BYTEA NOT NULL,
    status VARCHAR(32) NOT NULL CHECK (status IN ('QUEUED', 'DISPATCHED', 'RUNNING', 'SUCCEEDED', 'FAILED')),
    result JSONB,
    error_message VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);

CREATE INDEX video_analysis_jobs_camera_created_idx
    ON video_analysis.jobs (camera_id, created_at DESC);
