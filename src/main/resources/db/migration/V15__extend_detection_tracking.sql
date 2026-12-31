ALTER TABLE detection_events
    DROP CONSTRAINT detection_events_start_only,
    ALTER COLUMN priority DROP NOT NULL,
    ADD COLUMN official_priority VARCHAR(6) CHECK (official_priority IN ('LOW', 'MEDIUM', 'HIGH')),
    ADD COLUMN end_reason VARCHAR(255),
    ADD CONSTRAINT detection_events_kind_sequence CHECK (
        (kind = 'INICIO' AND sequence = 1)
        OR (kind IN ('ACTUALIZACION', 'FIN_SEGUIMIENTO') AND sequence > 1)
    ),
    ADD CONSTRAINT detection_events_end_reason CHECK (
        (kind = 'FIN_SEGUIMIENTO' AND end_reason IS NOT NULL AND btrim(end_reason) <> '')
        OR (kind <> 'FIN_SEGUIMIENTO' AND end_reason IS NULL)
    );
