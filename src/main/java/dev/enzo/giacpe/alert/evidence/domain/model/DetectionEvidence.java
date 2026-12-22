package dev.enzo.giacpe.alert.evidence.domain.model;

import java.time.Instant;
import java.util.UUID;

public record DetectionEvidence(UUID id, UUID eventId, UUID situationId, UUID cameraId, Instant capturedAt,
                                Type type, String mediaType, Integer sizeBytes, Failure failure, Instant suppressedAt,
                                String storageKey) {

    public boolean available() {
        return failure == null && suppressedAt == null;
    }

    public enum Type { INITIAL_CAPTURE, UPDATE_CAPTURE, SELECTED_CLIP }

    public enum Failure { NOT_PROVIDED, GENERATION_FAILED, DELIVERY_FAILED, INVALID_IMAGE, STORAGE_FAILED }
}
