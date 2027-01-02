package dev.enzo.giacpe.videoanalysis.application.port;

import dev.enzo.giacpe.videoanalysis.domain.model.AnalysisJob;

import java.util.Optional;
import java.util.List;
import java.util.UUID;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.IOException;

public interface AnalysisJobRepository {

    void save(AnalysisJob job, InputStream content, byte[] downloadTokenHash);

    Optional<AnalysisJob> findById(UUID id);

    List<AnalysisJob> findAll();

    boolean streamContent(UUID id, byte[] downloadTokenHash, OutputStream output) throws IOException;

    void streamPlayback(UUID id, long start, long length, OutputStream output) throws IOException;

    boolean hasValidDownloadToken(UUID id, byte[] downloadTokenHash);

    void markDispatched(UUID id);

    boolean markStatus(UUID id, byte[] tokenHash, AnalysisJob.Status status, String result, String errorMessage);

    void markDispatchFailed(UUID id, String errorMessage);

    boolean completeForCamera(UUID id, UUID cameraId, String result);

    boolean rotateForRecovery(UUID id, UUID cameraId, byte[] tokenHash);

}
