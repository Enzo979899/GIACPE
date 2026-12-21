package dev.enzo.giacpe.alert.incident.infrastructure.web;

import dev.enzo.giacpe.alert.incident.domain.model.Incident;
import dev.enzo.giacpe.alert.incident.report.application.IncidentReport.Status;
import dev.enzo.giacpe.alert.incident.application.port.IncidentQuery.View;

import java.util.UUID;

public record IncidentResponse(UUID id, UUID alertId, UUID cameraId, String maxPriority,
                               String status, UUID responsibleOfficerId, String humanReportStatus, String aiReport) {

    public static IncidentResponse from(Incident incident) {
        return from(incident, incident.status() == Incident.Status.RESOLVED ? Status.PENDING : null, null);
    }

    static IncidentResponse from(View view) {
        return from(view.incident(), view.humanReportStatus(), view.aiReport());
    }

    private static IncidentResponse from(Incident incident, Status reportStatus, String aiReport) {
        return new IncidentResponse(incident.id(), incident.alertId(), incident.cameraId(),
                incident.maxPriority().name(), incident.status().name(), incident.responsibleOfficerId(),
                reportStatus == null ? null : reportStatus.name(), aiReport);
    }
}
