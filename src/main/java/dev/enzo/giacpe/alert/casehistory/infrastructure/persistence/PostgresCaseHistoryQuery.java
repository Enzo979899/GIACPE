package dev.enzo.giacpe.alert.casehistory.infrastructure.persistence;

import dev.enzo.giacpe.alert.casehistory.application.CaseHistory;
import dev.enzo.giacpe.alert.casehistory.application.port.CaseHistoryQuery;
import dev.enzo.giacpe.alert.domain.model.Alert;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

@Repository
public class PostgresCaseHistoryQuery implements CaseHistoryQuery {

    private static final TypeReference<Map<String, Object>> DETAILS = new TypeReference<>() {};

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public PostgresCaseHistoryQuery(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public CaseHistory findByAlert(UUID alertId) {
        var entries = jdbc.sql("""
                WITH entries AS (
                    SELECT 'DETECTION' AS source, kind AS type, received_at AS occurred_at, sequence AS ordinal,
                           NULL::uuid AS actor_id, event_id, detected_at, received_at, recovered,
                           jsonb_build_object('situationId', situation_id, 'sequence', sequence,
                               'detectionType', detection_type, 'reportedPriority', priority,
                               'officialPriority', official_priority, 'endReason', end_reason,
                               'previousMaxPriority', previous_max_priority,
                               'newMaxPriority', CASE WHEN previous_max_priority IS NOT NULL OR kind = 'INICIO'
                                   THEN official_priority END) AS details
                    FROM detection_events WHERE alert_id = :alertId
                    UNION ALL
                    SELECT 'DETECTION_COMMUNICATION', 'PERDIDA_DE_COMUNICACION', o.occurred_at, 0,
                           NULL, NULL, NULL, NULL, NULL,
                           jsonb_build_object('situationId', t.situation_id, 'cameraId', o.camera_id,
                               'causeKnown', o.cause IS NOT NULL, 'cause', o.cause, 'trackingIncomplete', true)
                    FROM interrupted_detection_tracking t
                    JOIN detection_communication_outages o ON o.id = t.outage_id
                    WHERE t.alert_id = :alertId
                    UNION ALL
                    SELECT 'ALERT_HISTORY', 'TRACKING_NOTE', occurred_at, id,
                           NULL, NULL, NULL, NULL, NULL, jsonb_build_object('description', description)
                    FROM alert_history WHERE alert_id = :alertId
                    UNION ALL
                    SELECT 'AUDIT', event_type, occurred_at, ae.id,
                           actor_user_id, NULL, NULL, NULL, NULL,
                           CASE WHEN rr.id IS NOT NULL THEN COALESCE(ae.details, '{}'::jsonb)
                               || jsonb_build_object('description', rr.description, 'reason', rr.reason)
                               ELSE ae.details END
                    FROM audit_events ae
                    LEFT JOIN resolution_requests rr ON rr.incident_id = ae.subject_incident_id
                        AND ae.event_type = 'RESOLUTION_REQUEST_SUBMITTED'
                        AND rr.id::text = ae.details ->> 'resolutionRequestId'
                    WHERE subject_alert_id = :alertId OR subject_incident_id = (
                        SELECT id FROM incidents WHERE alert_id = :alertId
                    )
                )
                SELECT * FROM entries
                ORDER BY occurred_at,
                         CASE source WHEN 'DETECTION' THEN 0 WHEN 'ALERT_HISTORY' THEN 1 ELSE 2 END,
                         ordinal
                """).param("alertId", alertId).query((row, index) -> {
            String details = row.getString("details");
            return new CaseHistory.Entry(CaseHistory.Source.valueOf(row.getString("source")),
                    row.getString("type"), instant(row.getObject("occurred_at", OffsetDateTime.class)),
                    row.getObject("actor_id", UUID.class), row.getObject("event_id", UUID.class),
                    instant(row.getObject("detected_at", OffsetDateTime.class)),
                    instant(row.getObject("received_at", OffsetDateTime.class)),
                    row.getObject("recovered", Boolean.class),
                    details == null ? Map.of() : json.readValue(details, DETAILS));
        }).list();
        return jdbc.sql("""
                SELECT i.id AS incident_id, a.camera_id, a.zone_id, a.max_priority, a.archived_at
                FROM alerts a LEFT JOIN incidents i ON i.alert_id = a.id
                WHERE a.id = :alertId
                """).param("alertId", alertId).query((row, index) -> new CaseHistory(alertId,
                row.getObject("incident_id", UUID.class), row.getObject("camera_id", UUID.class),
                row.getObject("zone_id", UUID.class), Alert.Priority.valueOf(row.getString("max_priority")),
                instant(row.getObject("archived_at", OffsetDateTime.class)), entries)).single();
    }

    private static Instant instant(OffsetDateTime dateTime) {
        return dateTime == null ? null : dateTime.toInstant();
    }
}
