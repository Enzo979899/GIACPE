package dev.enzo.giacpe.alert.evidence.infrastructure.persistence;

import dev.enzo.giacpe.alert.evidence.application.port.EvidenceMediaStore;
import dev.enzo.giacpe.shared.application.port.BinaryObjectStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Optional;
import java.util.UUID;

@Component
@ConditionalOnProperty(prefix = "giacpe.object-storage", name = "enabled", havingValue = "true",
        matchIfMissing = true)
class ObjectStorageEvidenceMediaStore implements EvidenceMediaStore {

    private static final String PREFIX = "evidence/";
    private static final Logger LOG = LoggerFactory.getLogger(ObjectStorageEvidenceMediaStore.class);

    private final BinaryObjectStorage storage;
    private final JdbcClient jdbc;

    ObjectStorageEvidenceMediaStore(BinaryObjectStorage storage, JdbcClient jdbc) {
        this.storage = storage;
        this.jdbc = jdbc;
    }

    @Override
    public boolean store(UUID evidenceId, UUID eventId, byte[] bytes) {
        if (!storage.put(key(evidenceId), "application/octet-stream", bytes)) {
            return false;
        }
        registerRollbackCleanup(evidenceId);
        return true;
    }

    @Override
    public Optional<byte[]> read(UUID evidenceId) {
        return storage.get(key(evidenceId)).or(() -> legacyRead(evidenceId));
    }

    @Override
    @Transactional
    public void delete(UUID evidenceId) {
        jdbc.sql("""
                INSERT INTO evidence_object_deletions (object_key) VALUES (:key)
                ON CONFLICT (object_key) DO NOTHING
                """).param("key", key(evidenceId)).update();
        jdbc.sql("DELETE FROM evidence_media.assets WHERE id = :id").param("id", evidenceId).update();
    }

    private Optional<byte[]> legacyRead(UUID evidenceId) {
        return jdbc.sql("SELECT content FROM evidence_media.assets WHERE id = :id")
                .param("id", evidenceId).query((row, number) -> row.getBytes("content")).optional();
    }

    private void registerRollbackCleanup(UUID evidenceId) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK && !storage.delete(key(evidenceId))) {
                    // The transaction has already rolled back; leave the failure visible for reconciliation.
                    LOG.warn("Unable to remove evidence object {} after transaction rollback", key(evidenceId));
                }
            }
        });
    }

    private static String key(UUID evidenceId) {
        return PREFIX + evidenceId;
    }

}
