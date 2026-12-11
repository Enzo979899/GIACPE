 package dev.enzo.giacpe.alert.infrastructure.web;

import dev.enzo.giacpe.alert.application.ActiveAttentionEntry;

import java.time.Instant;
import java.util.UUID;

public record ActiveAttentionResponse(UUID id, String type, String status, String maxPriority,
                                      Instant detectedAt, UUID cameraId, UUID zoneId, UUID responsibleOfficerId) {

    static ActiveAttentionResponse from(ActiveAttentionEntry entry) {
        return new ActiveAttentionResponse(entry.id(), entry.type().name(), entry.status().name(),
                AlertResponse.priorityValue(entry.maxPriority()), entry.detectedAt(), entry.cameraId(),
                entry.zoneId(), entry.responsibleOfficerId());
    }
}
