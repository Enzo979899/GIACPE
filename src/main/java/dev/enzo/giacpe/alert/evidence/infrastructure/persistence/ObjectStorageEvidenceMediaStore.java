package dev.enzo.giacpe.alert.evidence.infrastructure.persistence;

import dev.enzo.giacpe.alert.evidence.application.port.EvidenceMediaStore;
import dev.enzo.giacpe.shared.application.port.BinaryObjectStorage;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

@Component
@ConditionalOnProperty(prefix = "giacpe.object-storage", name = "enabled", havingValue = "true",
        matchIfMissing = true)
class ObjectStorageEvidenceMediaStore implements EvidenceMediaStore {

    private static final String PREFIX = "evidence/";

    private final BinaryObjectStorage storage;
    private final JdbcClient jdbc;

    ObjectStorageEvidenceMediaStore(BinaryObjectStorage storage, JdbcClient jdbc) {
        this.storage = storage;
        this.jdbc = jdbc;
    }

    @Override
    public boolean store(UUID evidenceId, UUID eventId, byte[] bytes) {
        return storage.put(key(evidenceId), "application/octet-stream", bytes);
    }

    @Override
    public Optional<byte[]> read(UUID evidenceId) {
        return storage.get(key(evidenceId)).or(() -> legacyRead(evidenceId));
    }

    @Override
    public void delete(UUID evidenceId) {
        if (!storage.delete(key(evidenceId))) {
            throw new IllegalStateException("Unable to delete evidence object");
        }
        jdbc.sql("DELETE FROM evidence_media.assets WHERE id = :id").param("id", evidenceId).update();
    }

    private Optional<byte[]> legacyRead(UUID evidenceId) {
        return jdbc.sql("SELECT content FROM evidence_media.assets WHERE id = :id")
                .param("id", evidenceId).query((row, number) -> row.getBytes("content")).optional();
    }

    private static String key(UUID evidenceId) {
        return PREFIX + evidenceId;
    }

}
