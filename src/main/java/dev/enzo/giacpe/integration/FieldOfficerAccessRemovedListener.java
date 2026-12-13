package dev.enzo.giacpe.integration;

import dev.enzo.giacpe.alert.incident.assignment.application.port.IncidentAssignmentRepository;
import dev.enzo.giacpe.alert.incident.resolution.application.port.ResolutionRequestRepository;
import dev.enzo.giacpe.identity.application.FieldOfficerAccessRemoved;
import dev.enzo.giacpe.notification.application.NotificationEvent;
import dev.enzo.giacpe.notification.application.NotificationEvent.Reference;
import dev.enzo.giacpe.notification.application.NotificationEvent.Type;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class FieldOfficerAccessRemovedListener {

    private final IncidentAssignmentRepository incidents;
    private final ResolutionRequestRepository requests;
    private final ApplicationEventPublisher publisher;

    public FieldOfficerAccessRemovedListener(IncidentAssignmentRepository incidents,
                                             ResolutionRequestRepository requests,
                                             ApplicationEventPublisher publisher) {
        this.incidents = incidents;
        this.requests = requests;
        this.publisher = publisher;
    }

    @EventListener
    public void releaseAssignments(FieldOfficerAccessRemoved event) {
        for (var incident : incidents.lockActiveAssignments(event.officerId())) {
            requests.cancelPending(incident.id(), event.administratorId(), "Responsible officer lost field access");
            incidents.recordAssignment(incident, null, event.administratorId());
            publisher.publishEvent(NotificationEvent.central(Type.INCIDENT_OFFICER_DEACTIVATED,
                    "Active incident has no responsible officer after the officer lost field access",
                    event.occurredAt(), Reference.INCIDENT, incident.id()));
        }
    }
}
