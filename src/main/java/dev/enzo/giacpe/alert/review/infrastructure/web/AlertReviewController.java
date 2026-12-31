package dev.enzo.giacpe.alert.review.infrastructure.web;

import dev.enzo.giacpe.alert.incident.infrastructure.web.IncidentResponse;
import dev.enzo.giacpe.alert.review.application.AlertReviewService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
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
    public List<AlertResponse> list(@RequestParam(defaultValue = "false") boolean archived) {
        var alerts = archived ? review.archived() : review.pending();
        return alerts.stream().map(AlertResponse::from).toList();
    }

    @GetMapping("/{id}")
    public AlertDetailResponse detail(@PathVariable UUID id) {
        return AlertDetailResponse.from(review.detail(id));
    }

    @PostMapping("/{id}/confirmation")
    @ResponseStatus(HttpStatus.CREATED)
    public IncidentResponse confirm(@PathVariable UUID id, @RequestBody(required = false) DecisionRequest request) {
        return IncidentResponse.from(review.confirm(id, request == null ? null : request.justification()));
    }

    @PostMapping("/{id}/discard")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void discard(@PathVariable UUID id, @RequestBody(required = false) DecisionRequest request) {
        review.discard(id, request == null ? null : request.justification());
    }

    public record DecisionRequest(String justification) {}
}
