package dev.enzo.giacpe.alert.review.infrastructure.web;

import dev.enzo.giacpe.alert.domain.model.Alert;

import java.time.Instant;
import java.util.UUID;

public record AlertResponse(UUID id, UUID cameraId, Instant detectedAt, String detectionType,
                            String maxPriority, String status, boolean evidenceAvailable, String aiReport) {

    static AlertResponse from(Alert alert) {
        String status = switch (alert.status()) {
            case PENDING -> "PENDING";
            case CONFIRMED -> "CONFIRMED";
            case DISCARDED -> "DISCARDED";
        };
        return new AlertResponse(alert.id(), alert.cameraId(), alert.detectedAt(),
                alert.detectionType(), priorityValue(alert.maxPriority()), status, alert.evidenceAvailable(), alert.aiReport());
    }

    static String priorityValue(Alert.Priority priority) {
        return switch (priority) {
            case LOW -> "LOW";
            case MEDIUM -> "MEDIUM";
            case HIGH -> "HIGH";
        };
    }
}
