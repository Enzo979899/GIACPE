package dev.enzo.giacpe.operations.application;

import dev.enzo.giacpe.operations.application.ActiveAttentionEntry.Priority;
import dev.enzo.giacpe.shared.application.ApplicationException;

import java.time.Instant;
import java.util.UUID;

import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.INVALID_INPUT;

public record ActiveAttentionFilter(ActiveAttentionEntry.Type type, Priority maxPriority,
                                    ActiveAttentionEntry.Status status, UUID zoneId, UUID cameraId,
                                    Instant from, Instant to) {

    public static final ActiveAttentionFilter ALL = new ActiveAttentionFilter(null, null, null, null, null, null, null);

    public ActiveAttentionFilter {
        if (from != null && to != null && !from.isBefore(to)) {
            throw new ApplicationException(INVALID_INPUT, "from must be earlier than to");
        }
    }
}
