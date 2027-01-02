package dev.enzo.giacpe.videoanalysis.application;

import dev.enzo.giacpe.facility.application.port.CameraRepository;
import dev.enzo.giacpe.shared.application.ApplicationException;
import dev.enzo.giacpe.videoanalysis.application.port.AnalysisJobRepository;
import dev.enzo.giacpe.videoanalysis.domain.model.AnalysisJob;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.Optional;

import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.*;

@Service
public class VideoAnalysisService {

    static final int MAX_BYTES = 1024 * 1024 * 1024;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final CameraRepository cameras;
    private final AnalysisJobRepository jobs;
    private final ApplicationEventPublisher events;

    public VideoAnalysisService(CameraRepository cameras, AnalysisJobRepository jobs, ApplicationEventPublisher events) {
        this.cameras = cameras;
        this.jobs = jobs;
        this.events = events;
    }

    @PreAuthorize("hasRole('GLOBAL_ADMIN')")
    @Transactional
    public AnalysisJob create(UUID cameraId, MultipartFile video) throws IOException {
        var camera = cameras.findByIdForUpdate(cameraId)
                .orElseThrow(() -> new ApplicationException(NOT_FOUND, "Camera not found"));
        if (!camera.status().name().equals("ACTIVE")) {
            throw new ApplicationException(FORBIDDEN, "The camera is inactive");
        }
        if (video == null || video.isEmpty() || video.getSize() > MAX_BYTES
                || !"video/mp4".equalsIgnoreCase(video.getContentType())) {
            throw new ApplicationException(INVALID_INPUT, "Only non-empty MP4 videos up to 1 GB are supported");
        }
        UUID id = UUID.randomUUID();
        UUID videoId = UUID.randomUUID();
        String downloadToken = token();
        var job = new AnalysisJob(id, videoId, cameraId,
                safeFileName(video.getOriginalFilename()), "video/mp4", Math.toIntExact(video.getSize()), downloadToken,
                AnalysisJob.Status.QUEUED, null, null, null, null);
        try (var content = video.getInputStream()) {
            jobs.save(job, content, hash(downloadToken));
        }
        events.publishEvent(new AnalysisJobCreated(job));
        return jobs.findById(id).orElseThrow(() -> new IllegalStateException("Analysis job disappeared"));
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    public AnalysisJob find(UUID id) {
        return jobs.findById(id).orElseThrow(() -> new ApplicationException(NOT_FOUND, "Analysis job not found"));
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    public void playback(UUID id, long start, long length, OutputStream output) throws IOException {
        find(id);
        jobs.streamPlayback(id, start, length, output);
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    public List<AnalysisJob> findAll() {
        return jobs.findAll();
    }

    public AnalysisJob authorizeDownload(UUID id, String token) {
        if (token == null || token.isBlank() || !jobs.hasValidDownloadToken(id, hash(token))) {
            throw new ApplicationException(FORBIDDEN, "A download token is required");
        }
        return jobs.findById(id)
                .orElseThrow(() -> new ApplicationException(FORBIDDEN, "Invalid video download token"));
    }

    public void downloadTo(UUID id, String token, OutputStream output) throws IOException {
        if (token == null || token.isBlank() || !jobs.streamContent(id, hash(token), output)) {
            throw new IOException("Video unavailable or invalid download token");
        }
    }

    public void updateStatus(UUID id, String token, StatusUpdate update) {
        if (token == null || !jobs.hasValidDownloadToken(id, hash(token))) {
            throw new ApplicationException(FORBIDDEN, "Invalid analysis job token");
        }
        if (update == null || update.status() == null) {
            throw new ApplicationException(INVALID_INPUT, "Analysis job status is required");
        }
        AnalysisJob.Status status;
        try {
            status = AnalysisJob.Status.valueOf(update.status());
        } catch (IllegalArgumentException exception) {
            throw new ApplicationException(INVALID_INPUT, "Invalid analysis job status");
        }
        if (status == AnalysisJob.Status.QUEUED || status == AnalysisJob.Status.DISPATCHED) {
            throw new ApplicationException(INVALID_INPUT, "Invalid analysis status transition");
        }
        if (!jobs.markStatus(id, hash(token), status, update.result(), cleanError(update.error()))) {
            throw new ApplicationException(CONFLICT, "Invalid analysis status transition");
        }
    }

    public Optional<UUID> authenticateJobToken(UUID id, String token) {
        if (id == null || token == null || token.isBlank()
                || !jobs.hasValidDownloadToken(id, hash(token))) {
            return Optional.empty();
        }
        return jobs.findById(id).map(AnalysisJob::cameraId);
    }

    @Transactional
    public void completeDelivery(UUID id, UUID cameraId, String result) {
        if (result == null || !jobs.completeForCamera(id, cameraId, result)) {
            throw new ApplicationException(FORBIDDEN, "Cannot complete analysis delivery for this camera or state");
        }
    }

    @Transactional
    public RecoveryToken recover(UUID id, UUID cameraId) {
        var existing = jobs.findById(id)
                .filter(job -> job.cameraId().equals(cameraId))
                .orElseThrow(() -> new ApplicationException(
                        FORBIDDEN, "Cannot recover analysis for this camera"));

        if (existing.status() == AnalysisJob.Status.SUCCEEDED
                || (existing.status() == AnalysisJob.Status.FAILED
                    && (existing.errorMessage() == null
                        || !existing.errorMessage().startsWith("DISPATCH_FAILED:")))) {
            return new RecoveryToken("TERMINAL", null);
        }

        var camera = cameras.findByIdForUpdate(cameraId)
                .orElseThrow(() -> new ApplicationException(NOT_FOUND, "Camera not found"));

        if (camera.status() != dev.enzo.giacpe.facility.domain.model.CameraStatus.ACTIVE) {
            throw new ApplicationException(FORBIDDEN, "The camera is inactive");
        }

        String fresh = token();
        if (jobs.rotateForRecovery(id, cameraId, hash(fresh))) {
            return new RecoveryToken("READY", fresh);
        }

        throw new ApplicationException(CONFLICT, "Cannot recover analysis in its current state");
    }

    public record RecoveryToken(String status, String videoToken) {}

    private static String safeFileName(String fileName) {
        String value = fileName == null ? "video.mp4" : fileName.replace('\\', '/');
        value = value.substring(value.lastIndexOf('/') + 1).strip();
        return value.isEmpty() ? "video.mp4" : value.substring(0, Math.min(value.length(), 255));
    }

    private static String cleanError(String error) {
        return error == null ? null : error.substring(0, Math.min(error.length(), 500));
    }

    private static String token() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private static byte[] hash(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.US_ASCII));
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is required", exception);
        }
    }

    public record StatusUpdate(String status, String result, String error) {}
}
