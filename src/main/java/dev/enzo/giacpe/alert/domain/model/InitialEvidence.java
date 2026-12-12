package dev.enzo.giacpe.alert.domain.model;

import java.time.Instant;
import java.util.UUID;

public record InitialEvidence(UUID id, UUID eventId, UUID situationId, UUID cameraId, Instant capturedAt,
                              String mediaType, Integer sizeBytes, Failure failure) {

    public Type type() {
        return Type.INITIAL_CAPTURE;
    }

    public enum Type { INITIAL_CAPTURE }

    public enum Failure { NOT_PROVIDED, GENERATION_FAILED, DELIVERY_FAILED, INVALID_IMAGE, STORAGE_FAILED }
}
