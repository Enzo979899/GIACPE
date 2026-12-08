package dev.enzo.giacpe.alert.application.port;

import dev.enzo.giacpe.alert.domain.model.ResolutionRequest;

import java.util.Optional;

public interface ResolutionRequestRepository {

    Optional<ResolutionRequest> recordSubmission(ResolutionRequest request);
}
