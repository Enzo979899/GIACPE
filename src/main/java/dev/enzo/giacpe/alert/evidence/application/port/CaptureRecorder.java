package dev.enzo.giacpe.alert.evidence.application.port;

import dev.enzo.giacpe.alert.detection.ingestion.application.port.DetectionEventRepository.AcceptedEvent;
import dev.enzo.giacpe.alert.detection.ingestion.application.port.DetectionIngestion.Capture;
import dev.enzo.giacpe.alert.evidence.domain.model.DetectionEvidence.Type;

public interface CaptureRecorder {

    boolean record(AcceptedEvent accepted, Type type, Capture capture);
}
