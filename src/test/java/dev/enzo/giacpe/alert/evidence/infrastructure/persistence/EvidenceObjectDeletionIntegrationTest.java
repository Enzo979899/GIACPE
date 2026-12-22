package dev.enzo.giacpe.alert.evidence.infrastructure.persistence;

import dev.enzo.giacpe.TestcontainersConfiguration;
import dev.enzo.giacpe.alert.evidence.application.port.EvidenceMediaStore;
import dev.enzo.giacpe.shared.application.port.BinaryObjectStorage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {"giacpe.object-storage.enabled=true", "giacpe.object-storage.deletion-interval=1h"})
class EvidenceObjectDeletionIntegrationTest {
    @Autowired private EvidenceMediaStore media;
    @Autowired private EvidenceObjectDeletionWorker worker;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired private JdbcClient jdbc;
    @MockitoBean private BinaryObjectStorage storage;

    @Test
    void rollbackCancelsDeletion() {
        UUID id = UUID.randomUUID();
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            media.delete(id, "evidence/" + id);
            status.setRollbackOnly();
        });
        worker.processPending();
        assertEquals(0, pending("evidence/" + id));
        verifyNoInteractions(storage);
    }

    @Test
    void committedDeletionSurvivesFailureAndIsRetried() {
        UUID id = UUID.randomUUID();
        String key = "evidence/" + id + "/" + UUID.randomUUID();
        media.delete(id, key);
        assertEquals(1, pending(key));
        verifyNoInteractions(storage);

        when(storage.delete(key)).thenReturn(false, true);
        worker.processPending();
        assertEquals(1, pending(key));
        jdbc.sql("UPDATE evidence_object_deletions SET next_attempt_at = CURRENT_TIMESTAMP WHERE object_key = :key")
                .param("key", key).update();
        worker.processPending();
        worker.processPending();
        assertEquals(0, pending(key));
        verify(storage, times(2)).delete(key);
    }

    private int pending(String key) {
        return jdbc.sql("SELECT count(*) FROM evidence_object_deletions WHERE object_key = :key")
                .param("key", key).query(Integer.class).single();
    }
}
