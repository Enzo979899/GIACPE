package dev.enzo.giacpe.videoanalysis.infrastructure.storage;

import dev.enzo.giacpe.shared.infrastructure.storage.ObjectStorage;
import dev.enzo.giacpe.videoanalysis.application.port.AnalysisJobRepository;
import dev.enzo.giacpe.videoanalysis.domain.model.AnalysisJob;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@ConditionalOnProperty(name = "giacpe.storage.mode", havingValue = "object-storage")
class MinioAnalysisJobRepository implements AnalysisJobRepository {
    private static final String SELECT = """
            SELECT id, video_id, camera_id, file_name, media_type, size_bytes,
                   status, result::text AS result, error_message, created_at, updated_at
            FROM video_analysis.jobs
            """;
    private static final RowMapper<AnalysisJob> JOB = (row, number) -> new AnalysisJob(
            row.getObject("id", UUID.class), row.getObject("video_id", UUID.class),
            row.getObject("camera_id", UUID.class), row.getString("file_name"), row.getString("media_type"),
            row.getInt("size_bytes"), null, AnalysisJob.Status.valueOf(row.getString("status")),
            row.getString("result"), row.getString("error_message"),
            row.getObject("created_at", OffsetDateTime.class).toInstant(),
            row.getObject("updated_at", OffsetDateTime.class).toInstant());

    private final JdbcClient jdbc;
    private final ObjectStorage storage;

    MinioAnalysisJobRepository(JdbcClient jdbc, ObjectStorage storage) { this.jdbc = jdbc; this.storage = storage; }

    @Override
    public void save(AnalysisJob job, InputStream content, byte[] downloadTokenHash) {
        String key = "videos/" + job.id() + "/" + job.fileName();
        try {
            storage.put(key, content, job.sizeBytes(), job.mediaType());
            int inserted = jdbc.sql("""
                    INSERT INTO video_analysis.jobs
                        (id, video_id, camera_id, file_name, media_type, size_bytes, content,
                         object_key, download_token_hash, status)
                    VALUES (:id, :video, :camera, :file, :media, :size, NULL,
                            :key, :token, :status)
                    """).param("id", job.id()).param("video", job.videoId()).param("camera", job.cameraId())
                    .param("file", job.fileName()).param("media", job.mediaType()).param("size", job.sizeBytes())
                    .param("key", key).param("token", downloadTokenHash).param("status", job.status().name()).update();
            if (inserted != 1) throw new IllegalStateException("Analysis job was not inserted");
        } catch (Exception failure) {
            try { storage.delete(key); } catch (IOException ignored) { }
            throw new IllegalStateException("Unable to store analysis video in MinIO", failure);
        }
    }

    @Override public Optional<AnalysisJob> findById(UUID id) {
        return jdbc.sql(SELECT + " WHERE id = :id").param("id", id).query(JOB).optional();
    }

    @Override public List<AnalysisJob> findAll() {
        return jdbc.sql(SELECT + " ORDER BY created_at DESC").query(JOB).list();
    }

    @Override
    public boolean streamContent(UUID id, byte[] downloadTokenHash, OutputStream output) throws IOException {
        var metadata = jdbc.sql("""
                SELECT size_bytes, object_key FROM video_analysis.jobs
                WHERE id = :id AND download_token_hash = :token
                """).param("id", id).param("token", downloadTokenHash)
                .query((row, number) -> new Stored(row.getInt("size_bytes"), row.getString("object_key"))).optional();
        if (metadata.isEmpty()) return false;
        if (metadata.get().objectKey() != null) {
            try (var input = storage.open(metadata.get().objectKey())) { input.transferTo(output); return true; }
        }
        int offset = 1;
        while (offset <= metadata.get().sizeBytes()) {
            byte[] part = jdbc.sql("""
                    SELECT substring(content from :offset for :chunk) FROM video_analysis.jobs
                    WHERE id = :id AND download_token_hash = :token
                    """).param("offset", offset).param("chunk", 1024 * 1024).param("id", id)
                    .param("token", downloadTokenHash).query(byte[].class).optional()
                    .orElseThrow(() -> new IOException("Video disappeared while downloading"));
            if (part.length == 0) throw new IOException("Unexpected end of video content");
            output.write(part);
            offset += part.length;
        }
        return true;
    }

    @Override
    public void streamPlayback(UUID id, long start, long length, OutputStream output) throws IOException {
        String key = jdbc.sql("SELECT object_key FROM video_analysis.jobs WHERE id = :id")
                .param("id", id).query(String.class).optional().orElse(null);
        if (key == null) {
            long offset = start;
            while (offset < start + length) {
                int chunk = (int) Math.min(1024 * 1024, start + length - offset);
                byte[] part = jdbc.sql("""
                        SELECT substring(content from :offset for :chunk)
                        FROM video_analysis.jobs WHERE id = :id
                        """).param("offset", Math.toIntExact(offset + 1)).param("chunk", chunk).param("id", id)
                        .query(byte[].class).optional().orElseThrow(() -> new IOException("Video unavailable"));
                if (part.length == 0) throw new IOException("Unexpected end of video");
                output.write(part);
                offset += part.length;
            }
            return;
        }
        try (var input = storage.open(key)) {
            input.skipNBytes(start);
            long remaining = length;
            byte[] buffer = new byte[1024 * 1024];
            while (remaining > 0) {
                int read = input.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                if (read < 0) throw new IOException("Unexpected end of video");
                output.write(buffer, 0, read);
                remaining -= read;
            }
        }
    }

    @Override public boolean hasValidDownloadToken(UUID id, byte[] token) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM video_analysis.jobs WHERE id=:id AND download_token_hash=:token)")
                .param("id", id).param("token", token).query(Boolean.class).single();
    }
    @Override public void markDispatched(UUID id) {
        jdbc.sql("""
                UPDATE video_analysis.jobs SET status='DISPATCHED', updated_at=clock_timestamp()
                WHERE id=:id AND status='QUEUED'
                """).param("id", id).update();
    }
    @Override public boolean markStatus(UUID id, byte[] token, AnalysisJob.Status status, String result, String error) {
        return jdbc.sql("""
                UPDATE video_analysis.jobs SET status=:status, result=CAST(:result AS jsonb), error_message=:error,
                    updated_at=clock_timestamp()
                WHERE id=:id AND download_token_hash=:token
                  AND ((:status='RUNNING' AND status IN ('QUEUED','DISPATCHED'))
                    OR (:status IN ('SUCCEEDED','FAILED') AND status='RUNNING'))
                """).param("id", id).param("status", status.name()).param("result", result)
                .param("token", token).param("error", error).update() == 1;
    }
    @Override public void markDispatchFailed(UUID id, String error) {
        jdbc.sql("""
                UPDATE video_analysis.jobs SET status='FAILED',
                    error_message=left('DISPATCH_FAILED: ' || :error, 500), updated_at=clock_timestamp()
                WHERE id=:id AND status='QUEUED'
                """).param("id", id).param("error", error).update();
    }
    @Override public boolean completeForCamera(UUID id, UUID cameraId, String result) {
        return jdbc.sql("""
                UPDATE video_analysis.jobs SET status='SUCCEEDED', result=CAST(:result AS jsonb), error_message=NULL,
                    updated_at=clock_timestamp()
                WHERE id=:id AND camera_id=:camera
                  AND (status='RUNNING' OR (status='SUCCEEDED' AND result=CAST(:result AS jsonb)))
                """).param("id", id).param("camera", cameraId).param("result", result).update() == 1;
    }
    @Override public boolean rotateForRecovery(UUID id, UUID cameraId, byte[] token) {
        return jdbc.sql("""
                UPDATE video_analysis.jobs SET status='DISPATCHED', download_token_hash=:token,
                    error_message=NULL, updated_at=clock_timestamp()
                WHERE id=:id AND camera_id=:camera
                  AND (status IN ('QUEUED','DISPATCHED','RUNNING')
                       OR (status='FAILED' AND error_message LIKE 'DISPATCH_FAILED:%'))
                """).param("id", id).param("camera", cameraId).param("token", token).update() == 1;
    }
    private record Stored(int sizeBytes, String objectKey) { }
}
