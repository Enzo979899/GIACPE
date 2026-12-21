package dev.enzo.giacpe.videoanalysis.application.port;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UnassociatedEvidenceRepository {
    boolean insert(Entry entry);
    boolean matches(Entry entry);
    Optional<Entry> find(UUID jobId, UUID id);
    List<Metadata> list(UUID jobId);

    record Entry(UUID id, UUID jobId, UUID cameraId, String type, String mediaType, String source,
                 String observation, byte[] content) {}
    record Metadata(UUID id, String type, String mediaType, String source, String observation, int sizeBytes, Instant createdAt) {}
}
