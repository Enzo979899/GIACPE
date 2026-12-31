package dev.enzo.giacpe.alert.review.application.port;

import dev.enzo.giacpe.alert.domain.model.Alert;
import dev.enzo.giacpe.alert.incident.domain.model.Incident;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AlertReviewRepository {

    List<Alert> findPending();

    List<Alert> findArchived();

    Optional<Alert> find(UUID id);

    Optional<Alert> lock(UUID id);

    List<Alert.HistoryEntry> history(UUID id);

    void recordDecision(UUID alertId, Alert.Status status, UUID reviewerId, boolean evidenceAvailable,
                        String justification);

    void openIncident(Incident incident, UUID reviewerId);
}
