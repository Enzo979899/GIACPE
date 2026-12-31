ALTER TABLE cameras ADD COLUMN video_reference VARCHAR(255)
    CHECK (btrim(video_reference) <> '');
