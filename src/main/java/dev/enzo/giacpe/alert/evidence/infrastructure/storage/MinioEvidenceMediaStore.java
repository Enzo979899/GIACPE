package dev.enzo.giacpe.alert.evidence.infrastructure.storage;

import dev.enzo.giacpe.alert.evidence.application.port.EvidenceMediaStore;
import dev.enzo.giacpe.shared.infrastructure.storage.ObjectStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Optional;
import java.util.UUID;

@Repository
@ConditionalOnProperty(name = "giacpe.storage.mode", havingValue = "minio")
class MinioEvidenceMediaStore implements EvidenceMediaStore {
    private static final Logger LOG = LoggerFactory.getLogger(MinioEvidenceMediaStore.class);
    private final JdbcClient jdbc;
    private final ObjectStorage storage;

    MinioEvidenceMediaStore(JdbcClient jdbc, ObjectStorage storage) { this.jdbc = jdbc; this.storage = storage; }

    @Override
    public boolean store(UUID evidenceId, UUID eventId, byte[] bytes) {
        String key = "evidence/" + eventId + "/" + evidenceId;
        try {
            storage.put(key, new ByteArrayInputStream(bytes), bytes.length, "application/octet-stream");
            boolean inserted = jdbc.sql("""
                    INSERT INTO evidence_media.assets (id, event_id, content, object_key)
                    VALUES (:id, :event, NULL, :key)
                    """).param("id", evidenceId).param("event", eventId).param("key", key).update() == 1;
            if (!inserted) storage.delete(key);
            return inserted;
        } catch (Exception failure) {
            try { storage.delete(key); } catch (IOException ignored) { }
            LOG.warn("Unable to store media for event {} in MinIO", eventId, failure);
            return false;
        }
    }

    @Override
    public void delete(UUID evidenceId) {
        var key = jdbc.sql("SELECT object_key FROM evidence_media.assets WHERE id = :id")
                .param("id", evidenceId).query(String.class).optional();
        jdbc.sql("DELETE FROM evidence_media.assets WHERE id = :id").param("id", evidenceId).update();
        key.ifPresent(value -> { try { storage.delete(value); } catch (IOException failure) {
            LOG.warn("Unable to delete MinIO object {}", value, failure); }
        });
    }

    @Override
    public Optional<byte[]> read(UUID evidenceId) {
        var stored = jdbc.sql("SELECT content, object_key FROM evidence_media.assets WHERE id = :id")
                .param("id", evidenceId).query((row, number) -> new Stored(row.getBytes("content"), row.getString("object_key"))).optional();
        if (stored.isEmpty()) return Optional.empty();
        if (stored.get().content() != null) return stored.map(Stored::content);
        try (var input = storage.open(stored.get().objectKey())) { return Optional.of(input.readAllBytes()); }
        catch (IOException failure) { LOG.warn("Unable to read MinIO object for evidence {}", evidenceId, failure); return Optional.empty(); }
    }

    private record Stored(byte[] content, String objectKey) { }
}
