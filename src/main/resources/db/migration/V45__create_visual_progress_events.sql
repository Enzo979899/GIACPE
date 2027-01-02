CREATE TABLE video_analysis.visual_progress_events (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    job_id uuid NOT NULL REFERENCES video_analysis.jobs(id) ON DELETE CASCADE,
    sequence integer NOT NULL CHECK (sequence >= 0),
    model varchar(100) NOT NULL,
    phase varchar(32) NOT NULL,
    processed_second double precision NOT NULL CHECK (processed_second >= 0),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (job_id, sequence)
);
CREATE INDEX visual_progress_events_job_id_idx
    ON video_analysis.visual_progress_events(job_id, id);
