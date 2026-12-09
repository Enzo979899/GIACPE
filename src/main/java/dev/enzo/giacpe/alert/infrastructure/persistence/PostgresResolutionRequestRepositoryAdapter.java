package dev.enzo.giacpe.alert.infrastructure.persistence;

import dev.enzo.giacpe.alert.application.port.ResolutionRequestRepository;
import dev.enzo.giacpe.alert.domain.model.ResolutionRequest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static dev.enzo.giacpe.alert.domain.model.ResolutionRequest.Status.APPROVED;
import static dev.enzo.giacpe.alert.domain.model.ResolutionRequest.Status.CANCELLED;
import static dev.enzo.giacpe.alert.domain.model.ResolutionRequest.Status.REJECTED;

@Repository
public class PostgresResolutionRequestRepositoryAdapter implements ResolutionRequestRepository {

    private final JdbcClient jdbc;

    public PostgresResolutionRequestRepositoryAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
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
        return jdbc.sql("""
                WITH transitioned AS (
                    UPDATE resolution_requests SET status = :status
                    WHERE incident_id = :incident AND status = 'PENDING'
                      AND (CAST(:requestId AS uuid) IS NULL OR id = :requestId)
                    RETURNING id, incident_id, status
                )
                INSERT INTO audit_events (event_type, actor_user_id, subject_incident_id, details)
                SELECT 'RESOLUTION_REQUEST_' || status, :actor, incident_id,
                       jsonb_build_object('resolutionRequestId', id, 'status', status, 'reason', CAST(:reason AS text))
                FROM transitioned
                """).param("incident", incidentId).param("requestId", requestId)
                .param("status", status.name()).param("actor", actorId).param("reason", reason)
                .update() == 1;
    }
}
