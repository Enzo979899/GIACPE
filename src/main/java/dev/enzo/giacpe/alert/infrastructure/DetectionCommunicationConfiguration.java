package dev.enzo.giacpe.alert.infrastructure;

import dev.enzo.giacpe.alert.application.DetectionCommunicationService;
import dev.enzo.giacpe.alert.application.DetectionIngestionService;
import dev.enzo.giacpe.alert.application.DetectionTrackingService;
import dev.enzo.giacpe.alert.application.InitialEvidenceService;
import dev.enzo.giacpe.alert.application.port.EvidenceMediaStore;
import dev.enzo.giacpe.alert.application.port.EvidenceRepository;
import dev.enzo.giacpe.alert.application.port.AlertReviewRepository;
import dev.enzo.giacpe.alert.application.port.DetectionCameraLookup;
import dev.enzo.giacpe.alert.application.port.DetectionCommunicationRepository;
import dev.enzo.giacpe.alert.application.port.DetectionEventRepository;
import dev.enzo.giacpe.alert.application.port.DetectionIngestionNotifier;
import dev.enzo.giacpe.alert.application.port.DetectionInterruptionNotifier;
import dev.enzo.giacpe.alert.application.port.DetectionTrackingRepository;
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
            EvidenceRepository evidence, EvidenceMediaStore media, PlatformTransactionManager transactions,
            @Value("${giacpe.detection-communication.timeout:30s}") Duration timeout) {
        var clock = Clock.systemUTC();
        var communication = new DetectionCommunicationService(repository, cameras, interruptionNotifier, clock, timeout);
        var ingestion = new DetectionIngestionService(events, cameras, alerts, repository, communication,
                ingestionNotifier, clock, new InitialEvidenceService(evidence, media));
        return new TransactionalDetectionUseCases(ingestion, communication, transactions);
    }
}
