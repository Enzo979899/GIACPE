CREATE VIEW active_detection_tracking AS
SELECT start.situation_id, start.alert_id, start.camera_id
FROM detection_events start
WHERE start.kind = 'INICIO'
  AND NOT EXISTS (
      SELECT 1 FROM detection_events ending
      WHERE ending.situation_id = start.situation_id AND ending.kind = 'FIN_SEGUIMIENTO'
  )
  AND NOT EXISTS (
      SELECT 1 FROM interrupted_detection_tracking interrupted
      WHERE interrupted.situation_id = start.situation_id
  );

CREATE TABLE detection_tracking_end_requests (
    situation_id UUID PRIMARY KEY,
    incident_id UUID NOT NULL REFERENCES incidents (id) ON DELETE CASCADE
);
