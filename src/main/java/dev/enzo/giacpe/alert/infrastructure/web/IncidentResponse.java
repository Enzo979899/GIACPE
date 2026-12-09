package dev.enzo.giacpe.alert.infrastructure.web;

import dev.enzo.giacpe.alert.domain.model.Incident;

import java.util.UUID;

public record IncidentResponse(UUID id, UUID alertId, UUID cameraId, UUID zoneId, String maxPriority,
                               String status, UUID responsibleOfficerId, String humanReportStatus) {

    static IncidentResponse from(Incident incident) {
        String status = switch (incident.status()) {
            case OPEN -> "OPEN";
            case IN_PROGRESS -> "IN_PROGRESS";
            case RESOLVED -> "RESOLVED";
        };
        return new IncidentResponse(incident.id(), incident.alertId(), incident.cameraId(), incident.zoneId(),
                AlertResponse.priorityValue(incident.maxPriority()), status, incident.responsibleOfficerId(),
                incident.status() == Incident.Status.RESOLVED ? "PENDING" : null);
    }
}
