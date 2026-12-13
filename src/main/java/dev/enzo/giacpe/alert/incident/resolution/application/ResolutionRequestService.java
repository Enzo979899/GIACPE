package dev.enzo.giacpe.alert.incident.resolution.application;

import dev.enzo.giacpe.alert.detection.tracking.application.DetectionTrackingService;
import dev.enzo.giacpe.alert.access.port.ActiveCentralOperatorLookup;
import dev.enzo.giacpe.alert.access.port.ActiveGlobalAdministratorLookup;
import dev.enzo.giacpe.alert.access.port.FieldOfficerLookup;
import dev.enzo.giacpe.alert.incident.resolution.application.port.IncidentResolutionRepository;
import dev.enzo.giacpe.alert.incident.resolution.application.port.ResolutionRequestRepository;
import dev.enzo.giacpe.alert.incident.domain.model.Incident;
import dev.enzo.giacpe.alert.incident.resolution.domain.model.ResolutionRequest;
import dev.enzo.giacpe.shared.application.ApplicationException;
import dev.enzo.giacpe.notification.application.NotificationEvent;
import dev.enzo.giacpe.notification.application.NotificationEvent.Reference;
import dev.enzo.giacpe.notification.application.NotificationEvent.Type;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.*;

@Service
@PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'FIELD_OFFICER')")
public class ResolutionRequestService {

    private final IncidentResolutionRepository incidents;
    private final ResolutionRequestRepository requests;
    private final ActiveGlobalAdministratorLookup administrators;
    private final FieldOfficerLookup officers;
    private final ActiveCentralOperatorLookup operators;
    private final ApplicationEventPublisher publisher;
    private final DetectionTrackingService tracking;

    public ResolutionRequestService(IncidentResolutionRepository incidents, ResolutionRequestRepository requests,
                                    ActiveGlobalAdministratorLookup administrators, FieldOfficerLookup officers,
                                    ActiveCentralOperatorLookup operators, ApplicationEventPublisher publisher,
                                    DetectionTrackingService tracking) {
        this.incidents = incidents;
        this.requests = requests;
        this.administrators = administrators;
        this.officers = officers;
        this.operators = operators;
        this.publisher = publisher;
        this.tracking = tracking;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ResolutionRequest submit(UUID incidentId, String description, String reason) {
        if (description == null || description.isBlank() || reason == null || reason.isBlank()) {
            throw new ApplicationException(INVALID_INPUT, "Intervention description and resolution reason are required");
        }

        var administrator = administrators.currentId();
        UUID author = administrator.orElseGet(() -> officers.currentActiveId()
                .filter(officers::lockAndIsActive)
                .orElseThrow(() -> new ApplicationException(FORBIDDEN, "Active field officer required")));

        Incident incident = lockIncident(incidentId);
        if (administrator.isEmpty() && !author.equals(incident.responsibleOfficerId())) {
            throw new ApplicationException(FORBIDDEN, "Only the responsible officer can request resolution");
        }
        if (incident.status() != Incident.Status.IN_PROGRESS) {
            throw new ApplicationException(CONFLICT, "Incident must be in progress to request resolution");
        }
        if (incident.responsibleOfficerId() == null) {
            throw new ApplicationException(CONFLICT, "Assign a responsible officer before requesting resolution");
        }

        ResolutionRequest submitted = requests.recordSubmission(ResolutionRequest.submit(incident.id(), author, description, reason, Instant.now()))
                .orElseThrow(() -> new ApplicationException(CONFLICT, "Incident already has a pending resolution request"));
        publisher.publishEvent(NotificationEvent.central(Type.RESOLUTION_REQUEST_SUBMITTED,
                "A resolution request was submitted for incident " + incidentId, submitted.submittedAt(),
                Reference.RESOLUTION_REQUEST, submitted.id()));
        return submitted;
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void approve(UUID incidentId, UUID requestId) {
        UUID actorId = requireOperator();
        Incident incident = lockIncident(incidentId);
        if (incident.status() != Incident.Status.IN_PROGRESS) {
            throw new ApplicationException(CONFLICT, "Incident must be in progress to approve resolution");
        }
        if (!requests.approvePending(incidentId, requestId, actorId)) {
            throw new ApplicationException(CONFLICT, "Resolution request must be pending for this incident");
        }
        incidents.recordResolution(incident, actorId, requestId, null);
        tracking.requestEndAfterResolution(incident.id(), incident.alertId());
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void closeExceptionally(UUID incidentId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new ApplicationException(INVALID_INPUT, "Exceptional closure reason is required");
        }
        UUID actorId = requireOperator();
        if (administrators.currentId().isEmpty() && !incidents.hasExceptionalClosurePermission(actorId)) {
            throw new ApplicationException(FORBIDDEN, "Exceptional closure permission required");
        }
        Incident incident = lockIncident(incidentId);
        if (!incident.isActive()) {
            throw new ApplicationException(CONFLICT, "Incident must be active to close exceptionally");
        }
        String justification = reason.strip();
        requests.cancelPending(incidentId, actorId, justification);
        incidents.recordResolution(incident, actorId, null, justification);
        tracking.requestEndAfterResolution(incident.id(), incident.alertId());
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void reject(UUID incidentId, UUID requestId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new ApplicationException(INVALID_INPUT, "Rejection reason is required");
        }
        UUID actorId = requireOperator();
        Incident incident = lockIncident(incidentId);
        if (incident.status() != Incident.Status.IN_PROGRESS) {
            throw new ApplicationException(CONFLICT, "Incident must be in progress to reject resolution");
        }
        if (!requests.rejectPending(incidentId, requestId, actorId, reason.strip())) {
            throw new ApplicationException(CONFLICT, "Resolution request must be pending for this incident");
        }
    }

    private UUID requireOperator() {
        return operators.currentId()
                .orElseThrow(() -> new ApplicationException(FORBIDDEN, "Active central operator required"));
    }

    private Incident lockIncident(UUID incidentId) {
        return incidents.lock(incidentId)
                .orElseThrow(() -> new ApplicationException(NOT_FOUND, "Incident not found"));
    }
}
