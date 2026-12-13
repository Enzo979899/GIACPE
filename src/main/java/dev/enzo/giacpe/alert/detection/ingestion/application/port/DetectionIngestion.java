package dev.enzo.giacpe.alert.detection.ingestion.application.port;

import dev.enzo.giacpe.alert.detection.ingestion.application.port.DetectionEventRepository.AcceptedEvent;
import dev.enzo.giacpe.alert.detection.ingestion.domain.model.DetectionEvent;
import dev.enzo.giacpe.alert.evidence.domain.model.DetectionEvidence.Failure;

import java.util.UUID;

public interface DetectionIngestion {

    default Receipt ingest(DetectionEvent event, UUID authorizedCameraId) {
        return ingest(event, authorizedCameraId, null);
    }

    Receipt ingest(DetectionEvent event, UUID authorizedCameraId, Capture capture);

    sealed interface Capture {
        record Image(String mediaType, byte[] bytes) implements Capture {}
        record Failed(Failure reason) implements Capture {}
    }

    record Receipt(AcceptedEvent accepted, boolean replay) {}

    class UnexpectedSequence extends RuntimeException {
        private final long expectedSequence;

        public UnexpectedSequence(long expectedSequence) {
            this.expectedSequence = expectedSequence;
        }

        public long expectedSequence() {
            return expectedSequence;
        }
    }
}
