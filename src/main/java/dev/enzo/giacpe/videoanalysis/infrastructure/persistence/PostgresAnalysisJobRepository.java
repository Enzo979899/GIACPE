package dev.enzo.giacpe.videoanalysis.infrastructure.persistence;

import dev.enzo.giacpe.videoanalysis.application.port.AnalysisJobRepository;
import dev.enzo.giacpe.videoanalysis.domain.model.AnalysisJob;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.stereotype.Repository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.List;
import java.util.UUID;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;

@Repository
@ConditionalOnProperty(name = "giacpe.storage.mode", havingValue = "postgres", matchIfMissing = true)
class PostgresAnalysisJobRepository implements AnalysisJobRepository {

    private static final String SELECT = """
            SELECT id, video_id, camera_id, file_name, media_type, size_bytes,
                   status, result::text AS result, error_message, created_at, updated_at
            FROM video_analysis.jobs
            """;

    private static final RowMapper<AnalysisJob> JOB = (row, number) -> new AnalysisJob(
            row.getObject("id", UUID.class), row.getObject("video_id", UUID.class),
            row.getObject("camera_id", UUID.class), row.getString("file_name"),
            row.getString("media_type"), row.getInt("size_bytes"), null,
            AnalysisJob.Status.valueOf(row.getString("status")), row.getString("result"),
            row.getString("error_message"), row.getObject("created_at", OffsetDateTime.class).toInstant(),
            row.getObject("updated_at", OffsetDateTime.class).toInstant());

    private final JdbcClient jdbc;
    private final JdbcTemplate template;

    PostgresAnalysisJobRepository(JdbcClient jdbc, JdbcTemplate template) {
        this.jdbc = jdbc;
        this.template = template;
    }

    @Override
    public void save(AnalysisJob job, InputStream content, byte[] downloadTokenHash) {
        template.execute((ConnectionCallback<Void>) connection -> {
            try (var statement = connection.prepareStatement("""
                INSERT INTO video_analysis.jobs
                    (id, video_id, camera_id, file_name, media_type, size_bytes, content,
                     download_token_hash, status)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
                statement.setObject(1, job.id());
                statement.setObject(2, job.videoId());
                statement.setObject(3, job.cameraId());
                statement.setString(4, job.fileName());
                statement.setString(5, job.mediaType());
                statement.setInt(6, job.sizeBytes());
                statement.setBinaryStream(7, content, job.sizeBytes());
                statement.setBytes(8, downloadTokenHash);
                statement.setString(9, job.status().name());
                statement.executeUpdate();
            }
            return null;
        });
    }

    @Override
    public Optional<AnalysisJob> findById(UUID id) {
        return jdbc.sql(SELECT + " WHERE id = :id").param("id", id).query(JOB).optional();
    }

    @Override
    public List<AnalysisJob> findAll() {
        return jdbc.sql(SELECT + " ORDER BY created_at DESC").query(JOB).list();
    }

    @Override
    public boolean streamContent(UUID id, byte[] downloadTokenHash, OutputStream output) throws IOException {
        try {
            return Boolean.TRUE.equals(template.execute((ConnectionCallback<Boolean>) connection -> {
                try (var statement = connection.prepareStatement("""
                        SELECT size_bytes, substring(content from ? for ?) AS part
                        FROM video_analysis.jobs WHERE id = ? AND download_token_hash = ?
                        """)) {
                    int offset = 1;
                    int size = -1;
                    do {
                        statement.setInt(1, offset);
                        statement.setInt(2, 1024 * 1024);
                        statement.setObject(3, id);
                        statement.setBytes(4, downloadTokenHash);
                        try (var result = statement.executeQuery()) {
                            if (!result.next()) {
                                if (offset == 1) return false;
                                throw new UncheckedIOException(new IOException("Video disappeared while downloading"));
                            }
                            size = result.getInt("size_bytes");
                            byte[] part = result.getBytes("part");
                            if (part == null || part.length == 0) {
                                throw new UncheckedIOException(new IOException("Unexpected end of video content"));
                            }
                            try {
                                output.write(part);
                            } catch (IOException error) {
                                throw new UncheckedIOException(error);
                            }
                            offset += part.length;
                        }
                    } while (offset <= size);
                    return true;
                }
            }));
        } catch (UncheckedIOException error) {
            throw error.getCause();
        }
    }

    @Override
    public void streamPlayback(UUID id, long start, long length, OutputStream output) throws IOException {
        try {
            long offset = start;
            long end = start + length;
            while (offset < end) {
                int chunk = (int) Math.min(1024 * 1024, end - offset);
                byte[] part = jdbc.sql("""
                        SELECT substring(content from :offset for :chunk)
                        FROM video_analysis.jobs WHERE id = :id
                        """).param("offset", Math.toIntExact(offset + 1)).param("chunk", chunk).param("id", id)
                        .query(byte[].class).optional()
                        .orElseThrow(() -> new IOException("Video unavailable"));
                if (part.length == 0) throw new IOException("Unexpected end of video");
                output.write(part);
                offset += part.length;
            }
        } catch (UncheckedIOException error) {
            throw error.getCause();
        }
    }

    @Override
    public boolean hasValidDownloadToken(UUID id, byte[] downloadTokenHash) {
        return jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1
                    FROM video_analysis.jobs
                    WHERE id = :id AND download_token_hash = :tokenHash
                )
                """).param("id", id).param("tokenHash", downloadTokenHash)
                .query(Boolean.class).single();
    }

    @Override
    public void markDispatched(UUID id) {
        jdbc.sql("""
                UPDATE video_analysis.jobs SET status = 'DISPATCHED', updated_at = clock_timestamp()
                WHERE id = :id AND status = 'QUEUED'
                """).param("id", id).update();
    }

    @Override
    public boolean markStatus(UUID id, byte[] tokenHash, AnalysisJob.Status status, String result, String errorMessage) {
        return jdbc.sql("""
                UPDATE video_analysis.jobs
                SET status = :status, result = CAST(:result AS jsonb), error_message = :error,
                    updated_at = clock_timestamp()
                WHERE id = :id AND download_token_hash = :tokenHash
                  AND ((:status = 'RUNNING' AND status IN ('QUEUED', 'DISPATCHED'))
                    OR (:status IN ('SUCCEEDED', 'FAILED') AND status = 'RUNNING'))
                """).param("id", id).param("status", status.name()).param("result", result)
                .param("tokenHash", tokenHash).param("error", errorMessage).update() == 1;
    }

    @Override
    public void markDispatchFailed(UUID id, String errorMessage) {
        jdbc.sql("""
                UPDATE video_analysis.jobs SET status = 'FAILED',
                    error_message = left('DISPATCH_FAILED: ' || :error, 500), updated_at = clock_timestamp()
                WHERE id = :id AND status = 'QUEUED'
                """).param("id", id).param("error", errorMessage).update();
    }

    @Override
    public boolean completeForCamera(UUID id, UUID cameraId, String result) {
        return jdbc.sql("""
                UPDATE video_analysis.jobs
                SET status = 'SUCCEEDED', result = CAST(:result AS jsonb), error_message = NULL,
                    updated_at = clock_timestamp()
                WHERE id = :id AND camera_id = :camera
                  AND (status = 'RUNNING'
                       OR (status = 'SUCCEEDED' AND result = CAST(:result AS jsonb)))
                """).param("id", id).param("camera", cameraId).param("result", result).update() == 1;
    }

    @Override
    public boolean rotateForRecovery(UUID id, UUID cameraId, byte[] tokenHash) {
        return jdbc.sql("""
                UPDATE video_analysis.jobs SET status = 'DISPATCHED', download_token_hash = :tokenHash,
                    error_message = NULL, updated_at = clock_timestamp()
                WHERE id = :id AND camera_id = :camera
                  AND (status IN ('QUEUED', 'DISPATCHED', 'RUNNING')
                       OR (status = 'FAILED' AND error_message LIKE 'DISPATCH_FAILED:%'))
                """).param("id", id).param("camera", cameraId).param("tokenHash", tokenHash).update() == 1;
    }
}
