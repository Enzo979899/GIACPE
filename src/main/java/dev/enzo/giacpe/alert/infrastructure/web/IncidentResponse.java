package dev.enzo.giacpe.alert.infrastructure.web;

import dev.enzo.giacpe.alert.domain.model.Incident;
import dev.enzo.giacpe.alert.application.IncidentReport.Status;
import dev.enzo.giacpe.alert.application.port.IncidentQuery.View;

import java.util.UUID;

public record IncidentResponse(UUID id, UUID alertId, UUID cameraId, UUID zoneId, String maxPriority,
                               String status, UUID responsibleOfficerId, String humanReportStatus) {

    static IncidentResponse from(Incident incident) {
        return from(incident, incident.status() == Incident.Status.RESOLVED ? Status.PENDING : null);
    }

    static IncidentResponse from(View view) {
        return from(view.incident(), view.humanReportStatus());
    }

    private static IncidentResponse from(Incident incident, Status reportStatus) {
        return new IncidentResponse(incident.id(), incident.alertId(), incident.cameraId(), incident.zoneId(),
                AlertResponse.priorityValue(incident.maxPriority()), incident.status().name(), incident.responsibleOfficerId(),
                reportStatus == null ? null : reportStatus.name());
    }
}
