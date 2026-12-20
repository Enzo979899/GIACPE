package dev.enzo.giacpe.videoanalysis.domain.model;

import java.time.Instant;
import java.util.UUID;

public record AnalysisJob(UUID id, UUID videoId, UUID cameraId, String fileName, String mediaType,
                          int sizeBytes, String downloadToken, Status status, String result,
                          String errorMessage, Instant createdAt, Instant updatedAt) {

    public enum Status { QUEUED, DISPATCHED, RUNNING, SUCCEEDED, FAILED }
}
