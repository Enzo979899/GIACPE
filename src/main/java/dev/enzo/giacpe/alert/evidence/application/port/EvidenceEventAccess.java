package dev.enzo.giacpe.alert.evidence.application.port;

import dev.enzo.giacpe.alert.evidence.application.EvidenceOrigin;

import java.util.Optional;
import java.util.UUID;

public interface EvidenceEventAccess {

    Optional<SourceEvent> findByEventId(UUID eventId);

    void markEvidenceAvailable(UUID alertId);

    record SourceEvent(EvidenceOrigin origin, UUID alertId, Kind kind) {}

    enum Kind { START, UPDATE, END }
}
