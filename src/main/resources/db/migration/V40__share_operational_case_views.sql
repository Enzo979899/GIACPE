CREATE VIEW active_attention_cases AS
SELECT a.id, a.id AS alert_id, 'ALERT' AS type, a.status, a.max_priority, a.detected_at,
       a.camera_id, NULL::uuid AS responsible_officer_id, a.ai_report
FROM alerts a
WHERE a.status = 'PENDING'
UNION ALL
SELECT i.id, a.id, 'INCIDENT', i.status, i.max_priority, a.detected_at,
       i.camera_id, i.responsible_officer_id, a.ai_report
FROM incidents i JOIN alerts a ON a.id = i.alert_id
WHERE i.status IN ('OPEN', 'IN_PROGRESS');

CREATE VIEW closed_operational_cases AS
SELECT COALESCE(i.id, a.id) AS id, a.id AS alert_id,
       CASE WHEN i.id IS NULL THEN 'ALERT' ELSE 'INCIDENT' END AS type,
       COALESCE(i.status, a.status) AS status, a.detected_at, a.detection_type,
       COALESCE(i.max_priority, a.max_priority) AS max_priority, a.archived_at,
       i.responsible_officer_id
FROM alerts a LEFT JOIN incidents i ON i.alert_id = a.id
WHERE i.status = 'RESOLVED' OR (i.id IS NULL AND a.status = 'DISCARDED');
