package dev.enzo.giacpe.alert.application.port;

import dev.enzo.giacpe.alert.application.port.DetectionEventRepository.AcceptedEvent;
import dev.enzo.giacpe.alert.domain.model.DetectionEvent;

import java.util.UUID;

public interface DetectionIngestion {

    Receipt ingest(DetectionEvent event, UUID authorizedCameraId);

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
