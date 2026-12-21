 package dev.enzo.giacpe.operations.infrastructure.web;

import dev.enzo.giacpe.operations.application.ActiveAttentionEntry;

import java.time.Instant;
import java.util.UUID;

public record ActiveAttentionResponse(UUID id, String type, String status, String maxPriority,
                                      Instant detectedAt, UUID cameraId, UUID responsibleOfficerId, String aiReport) {

    static ActiveAttentionResponse from(ActiveAttentionEntry entry) {
        return new ActiveAttentionResponse(entry.id(), entry.type().name(), entry.status().name(),
                entry.maxPriority().name(), entry.detectedAt(), entry.cameraId(),
                entry.responsibleOfficerId(), entry.aiReport());
    }
}
