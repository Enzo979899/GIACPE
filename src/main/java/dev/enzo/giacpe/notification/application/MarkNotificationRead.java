package dev.enzo.giacpe.notification.application;

import dev.enzo.giacpe.notification.application.port.NotificationReadStore;
import dev.enzo.giacpe.shared.application.ApplicationException;
import dev.enzo.giacpe.shared.application.CurrentActor;

import java.util.UUID;

import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.NOT_FOUND;

public class MarkNotificationRead {

    private final NotificationReadStore notifications;
    private final CurrentActor actor;

    public MarkNotificationRead(NotificationReadStore notifications, CurrentActor actor) {
        this.notifications = notifications;
        this.actor = actor;
    }

    public void markRead(UUID notificationId) {
        if (!notifications.markRead(actor.name(), notificationId)) {
            throw new ApplicationException(NOT_FOUND, "Notification not found");
        }
    }
}
