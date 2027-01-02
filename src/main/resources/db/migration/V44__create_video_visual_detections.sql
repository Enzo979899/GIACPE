CREATE TABLE video_analysis.visual_detection_batches (
    job_id uuid NOT NULL REFERENCES video_analysis.jobs(id) ON DELETE CASCADE,
    sequence integer NOT NULL CHECK (sequence >= 0),
    payload jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (job_id, sequence)
);
