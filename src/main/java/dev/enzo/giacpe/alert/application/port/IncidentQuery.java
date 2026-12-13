package dev.enzo.giacpe.alert.application.port;

import dev.enzo.giacpe.alert.domain.model.Incident;
import dev.enzo.giacpe.alert.application.IncidentReport.Status;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface IncidentQuery {

    List<View> list(Optional<UUID> officerScope, boolean archived);

    Optional<View> find(UUID incidentId, Optional<UUID> officerScope);

    record View(Incident incident, Status humanReportStatus) {}
}
