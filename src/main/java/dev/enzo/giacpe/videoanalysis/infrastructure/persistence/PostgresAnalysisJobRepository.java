package dev.enzo.giacpe.videoanalysis.infrastructure.persistence;

import dev.enzo.giacpe.videoanalysis.application.port.AnalysisJobRepository;
import dev.enzo.giacpe.videoanalysis.domain.model.AnalysisJob;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.List;
import java.util.UUID;

@Repository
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

    PostgresAnalysisJobRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(AnalysisJob job, byte[] content, byte[] downloadTokenHash) {
        jdbc.sql("""
                INSERT INTO video_analysis.jobs
                    (id, video_id, camera_id, file_name, media_type, size_bytes, content,
                     download_token_hash, status)
                VALUES (:id, :videoId, :cameraId, :fileName, :mediaType, :size, :content,
                        :tokenHash, :status)
                """).param("id", job.id()).param("videoId", job.videoId()).param("cameraId", job.cameraId())
                .param("fileName", job.fileName()).param("mediaType", job.mediaType()).param("size", job.sizeBytes())
                .param("content", content).param("tokenHash", downloadTokenHash)
                .param("status", job.status().name()).update();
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
    public Optional<VideoContent> findContent(UUID id, byte[] downloadTokenHash) {
        return jdbc.sql("""
                SELECT file_name, media_type, content
                FROM video_analysis.jobs
                WHERE id = :id AND download_token_hash = :tokenHash
                """).param("id", id).param("tokenHash", downloadTokenHash)
                .query((row, number) -> new VideoContent(row.getString("file_name"),
                        row.getString("media_type"), row.getBytes("content"))).optional();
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
    public void markStatus(UUID id, AnalysisJob.Status status, String result, String errorMessage) {
        jdbc.sql("""
                UPDATE video_analysis.jobs
                SET status = :status, result = CAST(:result AS jsonb), error_message = :error,
                    updated_at = clock_timestamp()
                WHERE id = :id
                """).param("id", id).param("status", status.name()).param("result", result)
                .param("error", errorMessage).update();
    }
}
