package dev.enzo.giacpe.alert.incident.resolution.infrastructure.web;

import dev.enzo.giacpe.alert.incident.resolution.application.ResolutionRequestService;
import dev.enzo.giacpe.alert.incident.resolution.domain.model.ResolutionRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

@RestController
public class ResolutionRequestController {

    private final ResolutionRequestService requests;

    public ResolutionRequestController(ResolutionRequestService requests) {
        this.requests = requests;
    }

    @PostMapping("/api/incidents/{id}/resolution-requests")
    @ResponseStatus(HttpStatus.CREATED)
    public SubmissionResponse submit(@PathVariable UUID id, @Valid @RequestBody SubmissionRequest request) {
        ResolutionRequest submitted = requests.submit(id, request.description(), request.reason());
        return new SubmissionResponse(submitted.id(), submitted.incidentId(), submitted.authorId(),
                submitted.description(), submitted.reason(), submitted.submittedAt(), submitted.status());
    }

    public record SubmissionRequest(@NotBlank String description, @NotBlank String reason) {}

    @PostMapping("/api/incidents/{id}/resolution-requests/{requestId}/rejection")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reject(@PathVariable UUID id, @PathVariable UUID requestId,
                       @Valid @RequestBody RejectionRequest request) {
        requests.reject(id, requestId, request.reason());
    }

    @PostMapping("/api/incidents/{id}/resolution-requests/{requestId}/approval")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void approve(@PathVariable UUID id, @PathVariable UUID requestId) {
        requests.approve(id, requestId);
    }

    @PostMapping("/api/incidents/{id}/exceptional-closure")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void closeExceptionally(@PathVariable UUID id, @Valid @RequestBody ExceptionalClosureRequest request) {
        requests.closeExceptionally(id, request.reason());
    }

    public record ExceptionalClosureRequest(@NotBlank String reason) {}

    public record RejectionRequest(@NotBlank String reason) {}

    public record SubmissionResponse(UUID id, UUID incidentId, UUID authorId, String description, String reason,
                                     Instant submittedAt, ResolutionRequest.Status status) {}
}
