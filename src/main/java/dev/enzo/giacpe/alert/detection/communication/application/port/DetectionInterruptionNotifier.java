package dev.enzo.giacpe.alert.detection.communication.application.port;

import dev.enzo.giacpe.alert.detection.communication.application.port.DetectionCommunicationRepository.AffectedTracking;
import dev.enzo.giacpe.alert.detection.communication.application.port.DetectionCommunicationRepository.Outage;

public interface DetectionInterruptionNotifier {
    void notify(Outage outage, AffectedTracking tracking);
}
