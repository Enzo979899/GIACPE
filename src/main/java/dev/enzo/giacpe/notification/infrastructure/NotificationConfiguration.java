package dev.enzo.giacpe.notification.infrastructure;

import dev.enzo.giacpe.notification.application.MarkNotificationRead;
import dev.enzo.giacpe.notification.application.NotificationQueryService;
import dev.enzo.giacpe.notification.application.port.NotificationQuery;
import dev.enzo.giacpe.notification.application.port.NotificationReadStore;
import dev.enzo.giacpe.shared.application.CurrentActor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class NotificationConfiguration {

    @Bean
    NotificationQueryService notificationQueryService(NotificationQuery notifications, CurrentActor actor) {
        return new NotificationQueryService(notifications, actor);
    }

    @Bean
    MarkNotificationRead markNotificationRead(NotificationReadStore notifications, CurrentActor actor) {
        return new MarkNotificationRead(notifications, actor);
    }
}
