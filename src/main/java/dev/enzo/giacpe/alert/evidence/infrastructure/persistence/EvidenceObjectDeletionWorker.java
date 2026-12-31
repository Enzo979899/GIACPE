package dev.enzo.giacpe.alert.evidence.infrastructure.persistence;

import dev.enzo.giacpe.shared.application.port.BinaryObjectStorage;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(prefix = "giacpe.object-storage", name = "enabled", havingValue = "true",
        matchIfMissing = true)
class EvidenceObjectDeletionWorker {
    private final JdbcClient jdbc;
    private final BinaryObjectStorage storage;

    EvidenceObjectDeletionWorker(JdbcClient jdbc, BinaryObjectStorage storage) {
        this.jdbc = jdbc;
        this.storage = storage;
    }

    @Scheduled(fixedDelayString = "${giacpe.object-storage.deletion-interval:5s}",
            initialDelayString = "${giacpe.object-storage.deletion-interval:5s}")
    @Transactional
    public void processPending() {
        var keys = jdbc.sql("""
                SELECT object_key FROM evidence_object_deletions
                WHERE next_attempt_at <= CURRENT_TIMESTAMP
                ORDER BY next_attempt_at, object_key
                LIMIT 10 FOR UPDATE SKIP LOCKED
                """).query(String.class).list();
        for (String key : keys) {
            if (storage.delete(key)) {
                jdbc.sql("DELETE FROM evidence_object_deletions WHERE object_key = :key")
                        .param("key", key).update();
            } else {
                jdbc.sql("""
                        UPDATE evidence_object_deletions SET next_attempt_at = clock_timestamp() + INTERVAL '1 minute'
                        WHERE object_key = :key
                        """).param("key", key).update();
            }
        }
    }
}
