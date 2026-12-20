package dev.enzo.giacpe.videoanalysis.application.port;

import dev.enzo.giacpe.videoanalysis.domain.model.AnalysisJob;

import java.util.Optional;
import java.util.List;
import java.util.UUID;

public interface AnalysisJobRepository {

    void save(AnalysisJob job, byte[] content, byte[] downloadTokenHash);

    Optional<AnalysisJob> findById(UUID id);

    List<AnalysisJob> findAll();

    Optional<VideoContent> findContent(UUID id, byte[] downloadTokenHash);

    boolean hasValidDownloadToken(UUID id, byte[] downloadTokenHash);

    void markDispatched(UUID id);

    void markStatus(UUID id, AnalysisJob.Status status, String result, String errorMessage);

    record VideoContent(String fileName, String mediaType, byte[] content) {}
}
