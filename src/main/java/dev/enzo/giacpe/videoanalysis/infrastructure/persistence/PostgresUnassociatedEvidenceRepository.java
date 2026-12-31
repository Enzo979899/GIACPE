package dev.enzo.giacpe.videoanalysis.infrastructure.persistence;

import dev.enzo.giacpe.videoanalysis.application.port.UnassociatedEvidenceRepository;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@ConditionalOnProperty(name = "giacpe.storage.mode", havingValue = "postgres", matchIfMissing = true)
class PostgresUnassociatedEvidenceRepository implements UnassociatedEvidenceRepository {
    private final JdbcClient jdbc;
    PostgresUnassociatedEvidenceRepository(JdbcClient jdbc) { this.jdbc = jdbc; }

    @Override public boolean insert(Entry entry) {
        return jdbc.sql("""
                INSERT INTO evidence_media.unassociated_video_evidence
                    (id, job_id, camera_id, evidence_type, media_type, source, observation, content)
                VALUES (:id, :job, :camera, :type, :media, :source, CAST(:observation AS jsonb), :content)
                ON CONFLICT (id) DO NOTHING
                """).param("id", entry.id()).param("job", entry.jobId()).param("camera", entry.cameraId())
                .param("type", entry.type()).param("media", entry.mediaType()).param("source", entry.source())
                .param("observation", entry.observation())
                .param("content", entry.content()).update() == 1;
    }

    @Override public Optional<Entry> find(UUID jobId, UUID id) {
        return jdbc.sql("""
                SELECT id, job_id, camera_id, evidence_type, media_type, source, observation::text, content
                FROM evidence_media.unassociated_video_evidence WHERE job_id=:job AND id=:id
                """).param("job", jobId).param("id", id).query((row, number) -> new Entry(
                        row.getObject("id", UUID.class), row.getObject("job_id", UUID.class),
                        row.getObject("camera_id", UUID.class), row.getString("evidence_type"),
                        row.getString("media_type"), row.getString("source"), row.getString("observation"), row.getBytes("content"))).optional();
    }

    @Override public boolean matches(Entry entry) {
        return jdbc.sql("""
                SELECT EXISTS(SELECT 1 FROM evidence_media.unassociated_video_evidence
                    WHERE id=:id AND job_id=:job AND camera_id=:camera AND evidence_type=:type
                      AND media_type=:media AND source IS NOT DISTINCT FROM :source
                      AND observation IS NOT DISTINCT FROM CAST(:observation AS jsonb)
                      AND content=:content)
                """).param("id", entry.id()).param("job", entry.jobId()).param("camera", entry.cameraId())
                .param("type", entry.type()).param("media", entry.mediaType()).param("source", entry.source())
                .param("observation", entry.observation())
                .param("content", entry.content()).query(Boolean.class).single();
    }

    @Override public List<Metadata> list(UUID jobId) {
        return jdbc.sql("""
                SELECT id, evidence_type, media_type, source, observation::text, octet_length(content) AS size,
                       created_at FROM evidence_media.unassociated_video_evidence WHERE job_id=:job ORDER BY created_at,id
                """).param("job", jobId).query((row, number) -> new Metadata(row.getObject("id", UUID.class),
                        row.getString("evidence_type"), row.getString("media_type"), row.getString("source"), row.getString("observation"),
                        row.getInt("size"), row.getObject("created_at", OffsetDateTime.class).toInstant())).list();
    }
}
