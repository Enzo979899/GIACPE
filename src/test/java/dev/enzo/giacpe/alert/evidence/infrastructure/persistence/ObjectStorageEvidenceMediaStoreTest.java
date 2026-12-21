package dev.enzo.giacpe.alert.evidence.infrastructure.persistence;

import dev.enzo.giacpe.shared.application.port.BinaryObjectStorage;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ObjectStorageEvidenceMediaStoreTest {

    @Test
    void propagatesObjectDeletionFailureBeforeUpdatingDatabase() {
        BinaryObjectStorage storage = mock(BinaryObjectStorage.class);
        JdbcClient jdbc = mock(JdbcClient.class);
        UUID evidenceId = UUID.randomUUID();
        when(storage.delete("evidence/" + evidenceId)).thenReturn(false);

        var media = new ObjectStorageEvidenceMediaStore(storage, jdbc);

        assertThrows(IllegalStateException.class, () -> media.delete(evidenceId));
        verifyNoInteractions(jdbc);
    }

    @Test
    void removesUploadedObjectWhenTransactionRollsBack() {
        BinaryObjectStorage storage = mock(BinaryObjectStorage.class);
        JdbcClient jdbc = mock(JdbcClient.class);
        UUID evidenceId = UUID.randomUUID();
        when(storage.put("evidence/" + evidenceId, "application/octet-stream", new byte[]{1, 2, 3}))
                .thenReturn(true);
        when(storage.delete("evidence/" + evidenceId)).thenReturn(true);

        var media = new ObjectStorageEvidenceMediaStore(storage, jdbc);
        TransactionSynchronizationManager.initSynchronization();
        try {
            assertTrue(media.store(evidenceId, UUID.randomUUID(), new byte[]{1, 2, 3}));
            TransactionSynchronizationManager.getSynchronizations().forEach(
                    synchronization -> synchronization.afterCompletion(
                            org.springframework.transaction.support.TransactionSynchronization.STATUS_ROLLED_BACK));
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }

        verify(storage).delete("evidence/" + evidenceId);
        verifyNoInteractions(jdbc);
    }
}
