package dev.enzo.giacpe.alert.detection.ingestion.application.port;

import dev.enzo.giacpe.alert.domain.model.Alert;
import dev.enzo.giacpe.alert.incident.domain.model.Incident;

import java.time.Instant;
import java.util.Optional;

public interface DetectionIngestionNotifier {

    void alertCreated(Alert alert, Instant occurredAt);

    void priorityIncreased(Alert alert, Optional<Incident> incident, String increase, boolean historical,
                           Instant occurredAt);
}
