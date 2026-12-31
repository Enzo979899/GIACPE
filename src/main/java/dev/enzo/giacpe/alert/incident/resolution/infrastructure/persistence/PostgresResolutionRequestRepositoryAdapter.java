package dev.enzo.giacpe.alert.incident.resolution.infrastructure.persistence;

import dev.enzo.giacpe.alert.incident.resolution.application.port.ResolutionRequestRepository;
import dev.enzo.giacpe.alert.incident.resolution.domain.model.ResolutionRequest;
import dev.enzo.giacpe.notification.application.NotificationEvent;
import dev.enzo.giacpe.notification.application.NotificationEvent.Reference;
import dev.enzo.giacpe.notification.application.NotificationEvent.Type;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static dev.enzo.giacpe.alert.incident.resolution.domain.model.ResolutionRequest.Status.APPROVED;
import static dev.enzo.giacpe.alert.incident.resolution.domain.model.ResolutionRequest.Status.CANCELLED;
import static dev.enzo.giacpe.alert.incident.resolution.domain.model.ResolutionRequest.Status.REJECTED;

@Repository
public class PostgresResolutionRequestRepositoryAdapter implements ResolutionRequestRepository {

    private final JdbcClient jdbc;

    private final ApplicationEventPublisher publisher;

    public PostgresResolutionRequestRepositoryAdapter(JdbcClient jdbc, ApplicationEventPublisher publisher) {
        this.jdbc = jdbc;
        this.publisher = publisher;
    }

    @Override
    public Optional<ResolutionRequest> recordSubmission(ResolutionRequest request) {
        return jdbc.sql("""
                WITH submitted AS (
                    INSERT INTO resolution_requests (id, incident_id, author_id, description, reason, submitted_at, status)
                    VALUES (:id, :incident, :author, :description, :reason, :submittedAt, :status)
                    ON CONFLICT (incident_id) WHERE status = 'PENDING' DO NOTHING
                    RETURNING id, incident_id, author_id, submitted_at, status
                )
                INSERT INTO audit_events (event_type, actor_user_id, subject_incident_id, occurred_at, details)
                SELECT 'RESOLUTION_REQUEST_SUBMITTED', author_id, incident_id, submitted_at,
                       jsonb_build_object('resolutionRequestId', id, 'status', status)
                FROM submitted
                RETURNING occurred_at
                """).param("id", request.id())
                .param("incident", request.incidentId())
                .param("author", request.authorId())
                .param("description", request.description())
                .param("reason", request.reason())
                .param("submittedAt", request.submittedAt().atOffset(ZoneOffset.UTC))
                .param("status", request.status().name())
                .query((rs, rowNum) -> new ResolutionRequest(request.id(), request.incidentId(), request.authorId(),
                        request.description(), request.reason(),
                        rs.getObject("occurred_at", OffsetDateTime.class).toInstant(), request.status()))
                .optional();
    }

    @Override
    public boolean approvePending(UUID incidentId, UUID requestId, UUID actorId) {
        return transitionPending(incidentId, requestId, actorId, null, APPROVED);
    }

    @Override
    public boolean rejectPending(UUID incidentId, UUID requestId, UUID actorId, String reason) {
        return transitionPending(incidentId, requestId, actorId, reason, REJECTED);
    }

    @Override
    public void cancelPending(UUID incidentId, UUID actorId, String reason) {
        transitionPending(incidentId, null, actorId, reason, CANCELLED);
    }

    private boolean transitionPending(UUID incidentId, UUID requestId, UUID actorId, String reason,
                                      ResolutionRequest.Status status) {
        var transition = jdbc.sql("""
                WITH transitioned AS (
                    UPDATE resolution_requests SET status = :status
                    WHERE incident_id = :incident AND status = 'PENDING'
                      AND (CAST(:requestId AS uuid) IS NULL OR id = :requestId)
                    RETURNING id, incident_id, author_id, status
                ), audited AS (
                    INSERT INTO audit_events (event_type, actor_user_id, subject_incident_id, details)
                    SELECT 'RESOLUTION_REQUEST_' || status, :actor, incident_id,
                           jsonb_build_object('resolutionRequestId', id, 'status', status, 'reason', CAST(:reason AS text))
                    FROM transitioned
                )
                SELECT id, author_id FROM transitioned
                """).param("incident", incidentId).param("requestId", requestId)
                .param("status", status.name()).param("actor", actorId).param("reason", reason)
                .query((row, index) -> new RequestRecipient(row.getObject("id", UUID.class),
                        row.getObject("author_id", UUID.class)))
                .optional();

        transition.ifPresent(request -> {
            Type type = switch (status) {
                case APPROVED -> Type.RESOLUTION_REQUEST_APPROVED;
                case REJECTED -> Type.RESOLUTION_REQUEST_REJECTED;
                case CANCELLED -> Type.RESOLUTION_REQUEST_CANCELLED;
                case PENDING -> throw new IllegalArgumentException("Expected a final request status");
            };
            String description = "Resolution request for incident " + incidentId + " (" + status + ")";
            publisher.publishEvent(NotificationEvent.individual(type, description,
                    Reference.RESOLUTION_REQUEST, request.id(), request.authorId()));
        });
        return transition.isPresent();
    }

    private record RequestRecipient(UUID id, UUID authorId) {}
}
