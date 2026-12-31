package dev.enzo.giacpe.alert.detection.ingestion.domain.model;

import dev.enzo.giacpe.alert.domain.model.Alert;
import java.util.Locale;

public final class DetectionPriority {

    private DetectionPriority() {}

    public static Alert.Priority forType(String detectionType) {
        return switch (detectionType.strip().toUpperCase(Locale.ROOT)) {
            case "FIRE", "SMOKE", "GUN" -> Alert.Priority.HIGH;
            case "INTRUSION" -> Alert.Priority.MEDIUM;
            default -> Alert.Priority.LOW;
        };
    }
}
