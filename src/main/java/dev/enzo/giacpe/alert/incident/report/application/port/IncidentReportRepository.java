package dev.enzo.giacpe.alert.incident.report.application.port;

import dev.enzo.giacpe.alert.incident.report.application.IncidentReport;

import java.util.Optional;
import java.util.UUID;

public interface IncidentReportRepository {

    Optional<IncidentReport> find(UUID incidentId);

    IncidentReport complete(UUID incidentId, UUID authorId, String content);

    void deleteHuman(UUID incidentId, UUID actorId);

    void deleteAutomatic(UUID incidentId, UUID actorId);
}
