package dev.enzo.giacpe.alert.application.port;

import java.util.Optional;
import java.util.UUID;

public interface EvidenceMediaStore {

    boolean store(UUID evidenceId, UUID eventId, byte[] bytes);

    Optional<byte[]> read(UUID evidenceId);

    void delete(UUID evidenceId);
}
