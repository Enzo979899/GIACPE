package dev.enzo.giacpe.alert.evidence.application.port;

import dev.enzo.giacpe.alert.evidence.application.EvidenceOrigin;
import dev.enzo.giacpe.alert.evidence.domain.model.DetectionEvidence.Failure;
import dev.enzo.giacpe.alert.evidence.domain.model.DetectionEvidence.Type;

public interface CaptureRecorder {

    boolean record(EvidenceOrigin origin, Type type, Capture capture);

    sealed interface Capture {
        record Image(String mediaType, byte[] bytes) implements Capture {}
        record Failed(Failure reason) implements Capture {}
    }
}
