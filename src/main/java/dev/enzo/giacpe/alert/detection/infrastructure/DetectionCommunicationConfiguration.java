package dev.enzo.giacpe.alert.detection.infrastructure;

import dev.enzo.giacpe.alert.detection.communication.application.DetectionCommunicationService;
import dev.enzo.giacpe.alert.detection.ingestion.application.DetectionIngestionService;
import dev.enzo.giacpe.alert.detection.tracking.application.DetectionTrackingService;
import dev.enzo.giacpe.alert.evidence.application.port.CaptureRecorder;
import dev.enzo.giacpe.alert.review.application.port.AlertReviewRepository;
import dev.enzo.giacpe.alert.detection.application.port.DetectionCameraLookup;
import dev.enzo.giacpe.alert.detection.communication.application.port.DetectionCommunicationRepository;
import dev.enzo.giacpe.alert.detection.ingestion.application.port.DetectionEventRepository;
import dev.enzo.giacpe.alert.detection.ingestion.application.port.DetectionIngestionNotifier;
import dev.enzo.giacpe.alert.detection.communication.application.port.DetectionInterruptionNotifier;
import dev.enzo.giacpe.alert.detection.tracking.application.port.DetectionTrackingRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.Duration;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
class DetectionCommunicationConfiguration {

    @Bean
    DetectionTrackingService detectionTracking(DetectionTrackingRepository tracking) {
        return new DetectionTrackingService(tracking);
    }

    @Bean
    TransactionalDetectionUseCases detectionUseCases(DetectionEventRepository events, DetectionCameraLookup cameras,
            AlertReviewRepository alerts, DetectionCommunicationRepository repository,
            DetectionIngestionNotifier ingestionNotifier, DetectionInterruptionNotifier interruptionNotifier,
            CaptureRecorder evidence, PlatformTransactionManager transactions,
            @Value("${giacpe.detection-communication.timeout:30s}") Duration timeout,
            @Value("${giacpe.detection-communication.enabled:false}") boolean communicationEnabled) {
        var clock = Clock.systemUTC();
        var communication = new DetectionCommunicationService(repository, cameras, interruptionNotifier, clock, timeout);
        var ingestion = new DetectionIngestionService(events, cameras, alerts, communication,
                ingestionNotifier, clock, evidence, communicationEnabled);
        return new TransactionalDetectionUseCases(ingestion, communication, transactions);
    }
}
