package dev.enzo.giacpe.alert.infrastructure.web;

import dev.enzo.giacpe.alert.application.AlertReviewService;
import dev.enzo.giacpe.alert.domain.model.Alert;
import dev.enzo.giacpe.alert.domain.model.Incident;
import dev.enzo.giacpe.shared.application.ApplicationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/alerts")
public class AlertReviewController {

    private final AlertReviewService review;

    public AlertReviewController(AlertReviewService review) {
        this.review = review;
    }

    @GetMapping
    public List<Alert> pending() {
        return review.pending();
    }

    @GetMapping("/{id}")
    public AlertReviewService.AlertDetail detail(@PathVariable UUID id) {
        return review.detail(id);
    }

    @PostMapping("/{id}/confirmation")
    @ResponseStatus(HttpStatus.CREATED)
    public Incident confirm(@PathVariable UUID id, @RequestBody(required = false) DecisionRequest request) {
        return review.confirm(id, request == null ? null : request.justification());
    }

    @PostMapping("/{id}/discard")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void discard(@PathVariable UUID id, @RequestBody(required = false) DecisionRequest request) {
        review.discard(id, request == null ? null : request.justification());
    }

    @ExceptionHandler(ApplicationException.class)
    public ProblemDetail applicationError(ApplicationException exception) {
        HttpStatus status = switch (exception.kind()) {
            case INVALID_INPUT -> HttpStatus.BAD_REQUEST;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case NO_LONGER_AVAILABLE -> HttpStatus.GONE;
        };
        return ProblemDetail.forStatusAndDetail(status, exception.getMessage());
    }

    public record DecisionRequest(String justification) {}
}
