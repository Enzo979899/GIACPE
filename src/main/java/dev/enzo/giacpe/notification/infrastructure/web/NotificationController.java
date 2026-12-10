package dev.enzo.giacpe.notification.infrastructure.web;

import dev.enzo.giacpe.notification.infrastructure.persistence.PostgresNotificationStore;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class NotificationController {

    private final PostgresNotificationStore notifications;

    public NotificationController(PostgresNotificationStore notifications) {
        this.notifications = notifications;
    }

    @GetMapping("/api/notifications")
    public List<PostgresNotificationStore.Entry> inbox(Authentication authentication) {
        return notifications.inbox(authentication.getName());
    }
}
