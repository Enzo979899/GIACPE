package dev.enzo.giacpe.notification.infrastructure.web;

import dev.enzo.giacpe.notification.application.MarkNotificationRead;
import dev.enzo.giacpe.notification.application.NotificationQueryService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
public class NotificationController {

    private final NotificationQueryService notifications;
    private final MarkNotificationRead reading;

    public NotificationController(NotificationQueryService notifications, MarkNotificationRead reading) {
        this.notifications = notifications;
        this.reading = reading;
    }

    @GetMapping("/api/notifications")
    public ResponseEntity<List<NotificationResponse>> inbox() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(notifications.inbox().stream().map(NotificationResponse::from).toList());
    }

    @PutMapping("/api/notifications/{id}/read")
    public ResponseEntity<Void> markRead(@PathVariable UUID id) {
        reading.markRead(id);
        return ResponseEntity.noContent().build();
    }
}
