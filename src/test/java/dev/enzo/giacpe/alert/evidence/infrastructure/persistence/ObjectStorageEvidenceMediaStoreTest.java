package dev.enzo.giacpe.alert.evidence.infrastructure.persistence;

import dev.enzo.giacpe.shared.application.port.BinaryObjectStorage;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ObjectStorageEvidenceMediaStoreTest {

    @Test
    void lateRollbackRemovesOnlyItsOwnUploadAfterRetryCommits() {
        BinaryObjectStorage storage = mock(BinaryObjectStorage.class);
        JdbcClient jdbc = mock(JdbcClient.class);
        UUID evidenceId = UUID.randomUUID();
        when(storage.put(anyString(), eq("image/jpeg"), any(byte[].class))).thenReturn(true);
        when(storage.delete(anyString())).thenReturn(true);

        var media = new ObjectStorageEvidenceMediaStore(storage, jdbc);
        UUID eventId = UUID.randomUUID();
        var first = upload(media, evidenceId, eventId);
        var retry = upload(media, evidenceId, eventId);
        retry.callback().afterCompletion(TransactionSynchronization.STATUS_COMMITTED);
        first.callback().afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);

        assertNotEquals(first.key(), retry.key());
        assertTrue(first.key().endsWith(".jpg"));
        verify(storage).put(eq(retry.key()), eq("image/jpeg"), any(byte[].class));
        verify(storage).delete(first.key());
        verify(storage, never()).delete(retry.key());
        verifyNoInteractions(jdbc);
    }

    @Test
    void storesSupportedMediaTypesWithMatchingExtensions() {
        BinaryObjectStorage storage = mock(BinaryObjectStorage.class);
        JdbcClient jdbc = mock(JdbcClient.class);
        when(storage.put(anyString(), anyString(), any(byte[].class))).thenReturn(true);
        var media = new ObjectStorageEvidenceMediaStore(storage, jdbc);
        UUID evidenceId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        byte[] bytes = {1, 2, 3};

        for (String[] typeAndExtension : new String[][]{
                {"image/jpeg", ".jpg"}, {"image/png", ".png"}, {"video/mp4", ".mp4"}}) {
            String mediaType = typeAndExtension[0];
            String key = media.store(evidenceId, eventId, mediaType, bytes).orElseThrow();

            assertTrue(key.matches("evidence/" + evidenceId + "/[0-9a-f-]{36}\\" + typeAndExtension[1]));
            verify(storage).put(key, mediaType, bytes);
        }
        verifyNoInteractions(jdbc);
    }

    private Upload upload(ObjectStorageEvidenceMediaStore media, UUID id, UUID eventId) {
        TransactionSynchronizationManager.initSynchronization();
        try {
            String key = media.store(id, eventId, "image/jpeg", new byte[]{1, 2, 3}).orElseThrow();
            return new Upload(key, TransactionSynchronizationManager.getSynchronizations().getFirst());
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }

    }

    private record Upload(String key, TransactionSynchronization callback) {}
}
