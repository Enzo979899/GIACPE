ALTER TABLE video_analysis.jobs
    DROP CONSTRAINT IF EXISTS jobs_size_bytes_check;

ALTER TABLE video_analysis.jobs
    ADD CONSTRAINT jobs_size_bytes_check
        CHECK (size_bytes BETWEEN 1 AND 1073741824);
