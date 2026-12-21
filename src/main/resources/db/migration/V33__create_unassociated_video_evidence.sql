CREATE TABLE evidence_media.unassociated_video_evidence (
    id UUID PRIMARY KEY,
    job_id UUID NOT NULL REFERENCES video_analysis.jobs(id),
    camera_id UUID NOT NULL REFERENCES cameras(id),
    evidence_type VARCHAR(32) NOT NULL,
    media_type VARCHAR(100) NOT NULL,
    source VARCHAR(128),
    observation JSONB,
    content BYTEA NOT NULL CHECK (octet_length(content) BETWEEN 0 AND 8388608),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);

CREATE INDEX unassociated_video_evidence_job_idx
    ON evidence_media.unassociated_video_evidence(job_id, created_at);
