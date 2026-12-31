package dev.enzo.giacpe.alert.review.infrastructure.web;

import dev.enzo.giacpe.alert.review.application.AlertReviewService;
import dev.enzo.giacpe.alert.domain.model.Alert;

import java.time.Instant;
import java.util.List;

public record AlertDetailResponse(AlertResponse alert, List<HistoryEntryResponse> history) {

    static AlertDetailResponse from(AlertReviewService.AlertDetail detail) {
        return new AlertDetailResponse(AlertResponse.from(detail.alert()),
                detail.history().stream().map(HistoryEntryResponse::from).toList());
    }

    public record HistoryEntryResponse(Instant occurredAt, String description) {

        private static HistoryEntryResponse from(Alert.HistoryEntry entry) {
            return new HistoryEntryResponse(entry.occurredAt(), entry.description());
        }
    }
}
