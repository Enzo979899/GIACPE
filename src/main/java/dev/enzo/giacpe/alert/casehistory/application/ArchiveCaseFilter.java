package dev.enzo.giacpe.alert.casehistory.application;

import dev.enzo.giacpe.alert.domain.model.Alert.Priority;
import dev.enzo.giacpe.shared.application.ApplicationException;

import java.time.Instant;

import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.INVALID_INPUT;

public record ArchiveCaseFilter(ArchiveCase.Type type, ArchiveCase.Status status, String detectionType,
                                Priority priority, Instant from, Instant to) {

    public ArchiveCaseFilter {
        if (from != null && to != null && !from.isBefore(to)) {
            throw new ApplicationException(INVALID_INPUT, "from must be earlier than to");
        }
        if (detectionType != null && (detectionType.isBlank() || detectionType.indexOf(0) >= 0)) {
            throw new ApplicationException(INVALID_INPUT, "Invalid detection type");
        }
    }
}
