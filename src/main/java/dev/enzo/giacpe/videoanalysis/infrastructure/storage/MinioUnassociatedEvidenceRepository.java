package dev.enzo.giacpe.videoanalysis.infrastructure.storage;

import dev.enzo.giacpe.shared.infrastructure.storage.ObjectStorage;
import dev.enzo.giacpe.videoanalysis.application.port.UnassociatedEvidenceRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@ConditionalOnProperty(name = "giacpe.storage.mode", havingValue = "object-storage")
class MinioUnassociatedEvidenceRepository implements UnassociatedEvidenceRepository {
    private final JdbcClient jdbc;
    private final ObjectStorage storage;
    MinioUnassociatedEvidenceRepository(JdbcClient jdbc, ObjectStorage storage) { this.jdbc = jdbc; this.storage = storage; }

    @Override public boolean insert(Entry entry) {
        String key = "unassociated-evidence/" + entry.jobId() + "/" + entry.id() + "/" + UUID.randomUUID();
        if (jdbc.sql("SELECT EXISTS (SELECT 1 FROM evidence_media.unassociated_video_evidence WHERE id=:id)")
                .param("id", entry.id()).query(Boolean.class).single()) return false;
        try {
            storage.put(key, new ByteArrayInputStream(entry.content()), entry.content().length, entry.mediaType());
            boolean inserted = jdbc.sql("""
                    INSERT INTO evidence_media.unassociated_video_evidence
                        (id, job_id, camera_id, evidence_type, media_type, source, observation, content, object_key)
                    VALUES (:id, :job, :camera, :type, :media, :source, CAST(:observation AS jsonb), NULL, :key)
                    """).param("id", entry.id()).param("job", entry.jobId()).param("camera", entry.cameraId())
                    .param("type", entry.type()).param("media", entry.mediaType()).param("source", entry.source())
                    .param("observation", entry.observation()).param("key", key).update() == 1;
            if (!inserted) storage.delete(key);
            return inserted;
        } catch (Exception failure) {
            try { storage.delete(key); } catch (IOException ignored) { }
            throw new IllegalStateException("Unable to store unassociated evidence in MinIO", failure);
        }
    }

    @Override public Optional<Entry> find(UUID jobId, UUID id) {
        return jdbc.sql("""
                SELECT id, job_id, camera_id, evidence_type, media_type, source, observation::text, content, object_key
                FROM evidence_media.unassociated_video_evidence WHERE job_id=:job AND id=:id
                """).param("job", jobId).param("id", id).query((row, number) -> new StoredEntry(
                new Entry(row.getObject("id", UUID.class), row.getObject("job_id", UUID.class), row.getObject("camera_id", UUID.class),
                        row.getString("evidence_type"), row.getString("media_type"), row.getString("source"),
                        row.getString("observation"), row.getBytes("content")), row.getString("object_key"))).optional().flatMap(this::load);
    }

    @Override public boolean matches(Entry entry) {
        var found = find(entry.jobId(), entry.id());
        return found.isPresent() && entry.cameraId().equals(found.get().cameraId())
                && entry.type().equals(found.get().type()) && entry.mediaType().equals(found.get().mediaType())
                && java.util.Objects.equals(entry.source(), found.get().source())
                && observationMatches(entry)
                && Arrays.equals(entry.content(), found.get().content());
    }

    private boolean observationMatches(Entry entry) {
        return jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM evidence_media.unassociated_video_evidence
                    WHERE id = :id AND job_id = :job
                      AND observation IS NOT DISTINCT FROM CAST(:observation AS jsonb)
                )
                """).param("id", entry.id()).param("job", entry.jobId())
                .param("observation", entry.observation()).query(Boolean.class).single();
    }

    @Override public List<Metadata> list(UUID jobId) {
        return jdbc.sql("""
                SELECT id, evidence_type, media_type, source, observation::text,
                       CASE WHEN content IS NULL THEN NULL ELSE octet_length(content) END AS size,
                       object_key, created_at
                FROM evidence_media.unassociated_video_evidence WHERE job_id=:job ORDER BY created_at,id
                """).param("job", jobId).query((row, number) -> {
            Integer size = row.getObject("size", Integer.class);
            if (size == null) {
                try { size = Math.toIntExact(storage.size(row.getString("object_key"))); }
                catch (IOException failure) { throw new IllegalStateException("Unable to inspect evidence object", failure); }
            }
            return new Metadata(row.getObject("id", UUID.class), row.getString("evidence_type"), row.getString("media_type"),
                    row.getString("source"), row.getString("observation"), size,
                    row.getObject("created_at", OffsetDateTime.class).toInstant());
        }).list();
    }

    private Optional<Entry> load(StoredEntry stored) {
        if (stored.entry().content() != null) return Optional.of(stored.entry());
        try (var input = storage.open(stored.objectKey())) {
            return Optional.of(new Entry(stored.entry().id(), stored.entry().jobId(), stored.entry().cameraId(),
                    stored.entry().type(), stored.entry().mediaType(), stored.entry().source(), stored.entry().observation(), input.readAllBytes()));
        } catch (IOException failure) { throw new IllegalStateException("Unable to read unassociated evidence from MinIO", failure); }
    }
    private record StoredEntry(Entry entry, String objectKey) { }
}
