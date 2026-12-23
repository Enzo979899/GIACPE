ALTER TABLE cameras ADD COLUMN ingestion_token_hash VARCHAR(64);

ALTER TABLE cameras ADD CONSTRAINT cameras_ingestion_token_hash_format
    CHECK (ingestion_token_hash IS NULL OR ingestion_token_hash ~ '^[0-9a-f]{64}$');

CREATE UNIQUE INDEX cameras_ingestion_token_hash_idx
    ON cameras (ingestion_token_hash)
    WHERE ingestion_token_hash IS NOT NULL;
