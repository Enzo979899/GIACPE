package dev.enzo.giacpe.alert.evidence.infrastructure.persistence;

import dev.enzo.giacpe.shared.application.port.BinaryObjectStorage;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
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
}
