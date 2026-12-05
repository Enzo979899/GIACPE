package dev.enzo.giacpe.integration;

import dev.enzo.giacpe.alert.application.port.ActiveAlertReviewerLookup;
import dev.enzo.giacpe.identity.application.ActiveAlertReviewerLookupService;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

@Component
public class IdentityAlertReviewerLookupAdapter implements ActiveAlertReviewerLookup {

    private final ActiveAlertReviewerLookupService reviewers;

    public IdentityAlertReviewerLookupAdapter(ActiveAlertReviewerLookupService reviewers) {
        this.reviewers = reviewers;
    }

    @Override
    public Optional<UUID> currentId() {
        return reviewers.currentId();
    }
}
