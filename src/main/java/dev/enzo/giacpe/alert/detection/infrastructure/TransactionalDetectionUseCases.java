package dev.enzo.giacpe.alert.detection.infrastructure;

import dev.enzo.giacpe.alert.detection.communication.application.port.DetectionCommunication;
import dev.enzo.giacpe.alert.detection.ingestion.application.port.DetectionIngestion;
import dev.enzo.giacpe.alert.detection.ingestion.domain.model.DetectionEvent;
import dev.enzo.giacpe.alert.evidence.application.port.CaptureRecorder.Capture;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

final class TransactionalDetectionUseCases implements DetectionIngestion, DetectionCommunication {

    private final DetectionIngestion ingestion;
    private final DetectionCommunication communication;
    private final TransactionTemplate transactions;

    TransactionalDetectionUseCases(DetectionIngestion ingestion, DetectionCommunication communication,
                                   PlatformTransactionManager manager) {
        this.ingestion = ingestion;
        this.communication = communication;
        this.transactions = new TransactionTemplate(manager);
        this.transactions.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Override
    public Receipt ingest(DetectionEvent event, UUID authorizedCameraId, Capture capture) {
        return transactions.execute(status -> ingestion.ingest(event, authorizedCameraId, capture));
    }

    @Override
    public void heartbeat(UUID cameraId) {
        transactions.executeWithoutResult(status -> communication.heartbeat(cameraId));
    }

    @Override
    public void reportFailure(UUID cameraId, UUID failureId, String cause) {
        transactions.executeWithoutResult(status -> communication.reportFailure(cameraId, failureId, cause));
    }

    @Override
    public List<UUID> expiredCameras() {
        return communication.expiredCameras();
    }

    @Override
    public void expire(UUID cameraId) {
        transactions.executeWithoutResult(status -> communication.expire(cameraId));
    }
}
