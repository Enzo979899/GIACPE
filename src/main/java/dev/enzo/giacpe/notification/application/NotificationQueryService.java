package dev.enzo.giacpe.notification.application;

import dev.enzo.giacpe.notification.application.port.NotificationQuery;
import dev.enzo.giacpe.shared.application.CurrentActor;

import java.util.List;

public class NotificationQueryService {

    private final NotificationQuery notifications;
    private final CurrentActor currentActor;

    public NotificationQueryService(NotificationQuery notifications, CurrentActor currentActor) {
        this.notifications = notifications;
        this.currentActor = currentActor;
    }

    public List<NotificationInboxEntry> inbox() {
        return notifications.findInboxByEmail(currentActor.name());
    }
}
