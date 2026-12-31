package dev.enzo.giacpe.notification.infrastructure.persistence;

import dev.enzo.giacpe.notification.application.NotificationEvent;
import dev.enzo.giacpe.notification.application.NotificationInboxEntry;
import dev.enzo.giacpe.notification.application.port.NotificationQuery;
import dev.enzo.giacpe.notification.application.port.NotificationReadStore;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Repository
public class PostgresNotificationStore implements NotificationQuery, NotificationReadStore {

    private final JdbcClient jdbc;

    public PostgresNotificationStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void register(NotificationEvent event) {
        jdbc.sql("""
                INSERT INTO internal_notifications
                    (id, recipient_id, event_type, description, occurred_at, reference_type, reference_id)
                SELECT :id, id, :type, :description, :occurredAt, :referenceType, :referenceId
                FROM users
                WHERE id = :recipient
                   OR (CAST(:recipient AS uuid) IS NULL AND enabled AND activation_status = 'ACTIVATED'
                       AND role IN ('MANAGER', 'GLOBAL_ADMIN'))
                """)
                .param("id", UUID.randomUUID())
                .param("type", event.type().name())
                .param("description", event.description())
                .param("occurredAt", event.occurredAt().atOffset(ZoneOffset.UTC))
                .param("referenceType", event.reference().name())
                .param("referenceId", event.referenceId())
                .param("recipient", event.recipientId())
                .update();
    }

    @Override
    public List<NotificationInboxEntry> findInboxByEmail(String email) {
        return jdbc.sql("""
                SELECT n.id, n.event_type, n.description, n.occurred_at, n.reference_type, n.reference_id, n.read_at,
                       c.id AS case_id, c.type AS case_type, c.scope
                FROM internal_notifications n JOIN users u ON n.recipient_id = u.id
                LEFT JOIN resolution_requests r ON n.reference_type = 'RESOLUTION_REQUEST' AND r.id = n.reference_id
                LEFT JOIN incidents i ON i.id = CASE n.reference_type
                    WHEN 'INCIDENT' THEN n.reference_id WHEN 'RESOLUTION_REQUEST' THEN r.incident_id END
                LEFT JOIN (
                    SELECT id, alert_id, type, responsible_officer_id, 'ACTIVE' AS scope FROM active_attention_cases
                    UNION ALL
                    SELECT id, alert_id, type, responsible_officer_id, 'ARCHIVED' FROM closed_operational_cases
                    WHERE archived_at IS NOT NULL
                ) c ON c.alert_id = CASE WHEN n.reference_type = 'ALERT' THEN n.reference_id ELSE i.alert_id END
                    AND (u.role IN ('MANAGER', 'GLOBAL_ADMIN')
                         OR (u.role = 'FIELD_OFFICER' AND c.responsible_officer_id = u.id))
                WHERE lower(u.email) = lower(:email) AND u.enabled AND u.activation_status = 'ACTIVATED'
                ORDER BY n.occurred_at DESC, n.id DESC
                """)
                .param("email", email)
                .query((row, index) -> {
                    OffsetDateTime readAt = row.getObject("read_at", OffsetDateTime.class);
                    UUID caseId = row.getObject("case_id", UUID.class);
                    var target = caseId == null ? null : new NotificationInboxEntry.Target(
                            row.getString("case_type"), caseId, row.getString("scope"));
                    return new NotificationInboxEntry(row.getObject("id", UUID.class), row.getString("event_type"),
                            row.getString("description"), row.getObject("occurred_at", OffsetDateTime.class).toInstant(),
                            row.getString("reference_type"), row.getObject("reference_id", UUID.class),
                            readAt == null ? null : readAt.toInstant(), target);
                })
                .list();
    }

    @Override
    public boolean markRead(String recipientEmail, UUID notificationId) {
        return jdbc.sql("""
                UPDATE internal_notifications n
                SET read_at = COALESCE(n.read_at, statement_timestamp())
                FROM users u
                WHERE n.recipient_id = u.id AND n.id = :id
                  AND lower(u.email) = lower(:email) AND u.enabled AND u.activation_status = 'ACTIVATED'
                """)
                .param("id", notificationId)
                .param("email", recipientEmail)
                .update() == 1;
    }
}
