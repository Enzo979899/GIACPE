package dev.enzo.giacpe.alert.evidence.application.port;

import java.util.Optional;
import java.util.UUID;

public interface EvidenceMediaStore {

    Optional<String> store(UUID evidenceId, UUID eventId, String mediaType, byte[] bytes);

    Optional<byte[]> read(UUID evidenceId, String storageKey);

    void delete(UUID evidenceId, String storageKey);
}
