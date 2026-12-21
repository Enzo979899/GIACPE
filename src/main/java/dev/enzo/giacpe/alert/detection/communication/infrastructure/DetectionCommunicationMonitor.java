package dev.enzo.giacpe.alert.detection.communication.infrastructure;

import dev.enzo.giacpe.alert.detection.communication.application.port.DetectionCommunication;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

@Component
@ConditionalOnProperty(name = "giacpe.detection-communication.enabled", havingValue = "true")
class DetectionCommunicationMonitor {

    private static final Logger log = LoggerFactory.getLogger(DetectionCommunicationMonitor.class);
    private final DetectionCommunication communication;

    DetectionCommunicationMonitor(DetectionCommunication communication) {
        this.communication = communication;
    }

    @Scheduled(fixedDelayString = "${giacpe.detection-communication.check-interval:5s}")
    void checkExpiredConnections() {
        for (var cameraId : communication.expiredCameras()) {
            try {
                communication.expire(cameraId);
            } catch (RuntimeException exception) {
                log.error("Could not register detection communication loss for camera {}", cameraId, exception);
            }
        }
    }
}
