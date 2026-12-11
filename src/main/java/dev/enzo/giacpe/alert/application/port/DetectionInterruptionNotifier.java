package dev.enzo.giacpe.alert.application.port;

import dev.enzo.giacpe.alert.application.port.DetectionCommunicationRepository.AffectedTracking;
import dev.enzo.giacpe.alert.application.port.DetectionCommunicationRepository.Outage;

public interface DetectionInterruptionNotifier {
    void notify(Outage outage, AffectedTracking tracking);
}
