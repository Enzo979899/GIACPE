package dev.enzo.giacpe.notification.application.port;

import java.util.UUID;

public interface NotificationReadStore {

    boolean markRead(String recipientEmail, UUID notificationId);
}
