ALTER TABLE alerts
    ADD COLUMN ai_report TEXT
        CHECK (ai_report IS NULL OR btrim(ai_report) <> '');

ALTER TABLE detection_events
    ADD COLUMN ai_report TEXT
        CHECK (ai_report IS NULL OR btrim(ai_report) <> '');
