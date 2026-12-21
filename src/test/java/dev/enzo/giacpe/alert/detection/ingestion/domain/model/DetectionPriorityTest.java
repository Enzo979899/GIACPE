package dev.enzo.giacpe.alert.detection.ingestion.domain.model;

import dev.enzo.giacpe.alert.domain.model.Alert;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DetectionPriorityTest {

    @Test
    void gunIsHighPriority() {
        assertEquals(Alert.Priority.HIGH, DetectionPriority.forType("GUN"));
        assertEquals(Alert.Priority.HIGH, DetectionPriority.forType(" gun "));
    }
}
