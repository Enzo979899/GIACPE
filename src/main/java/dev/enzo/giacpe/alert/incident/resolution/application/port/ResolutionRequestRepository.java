package dev.enzo.giacpe.alert.incident.resolution.application.port;

import dev.enzo.giacpe.alert.incident.resolution.domain.model.ResolutionRequest;

import java.util.Optional;
import java.util.UUID;

public interface ResolutionRequestRepository {

    Optional<ResolutionRequest> recordSubmission(ResolutionRequest request);

    boolean approvePending(UUID incidentId, UUID requestId, UUID actorId);

    boolean rejectPending(UUID incidentId, UUID requestId, UUID actorId, String reason);

    void cancelPending(UUID incidentId, UUID actorId, String reason);
}
