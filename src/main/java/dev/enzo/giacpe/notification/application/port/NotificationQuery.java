package dev.enzo.giacpe.notification.application.port;

import dev.enzo.giacpe.notification.application.NotificationInboxEntry;

import java.util.List;

public interface NotificationQuery {

    List<NotificationInboxEntry> findInboxByEmail(String email);
}
