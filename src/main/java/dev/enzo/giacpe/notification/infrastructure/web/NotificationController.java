package dev.enzo.giacpe.notification.infrastructure.web;

import dev.enzo.giacpe.notification.application.NotificationQueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class NotificationController {

    private final NotificationQueryService notifications;

    public NotificationController(NotificationQueryService notifications) {
        this.notifications = notifications;
    }

    @GetMapping("/api/notifications")
    public List<NotificationResponse> inbox() {
        return notifications.inbox().stream().map(NotificationResponse::from).toList();
    }
}
