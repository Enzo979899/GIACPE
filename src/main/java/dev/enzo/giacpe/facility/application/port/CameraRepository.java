package dev.enzo.giacpe.facility.application.port;

import dev.enzo.giacpe.facility.domain.model.Camera;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CameraRepository {

    List<Camera> findAll();

    Optional<Camera> findById(UUID id);

    Optional<Camera> findByIdForUpdate(UUID id);

    void insert(Camera camera);

    void update(Camera camera);

    void archive(UUID id);

    boolean hasEnabledPlan(UUID id);

    void delete(UUID id);

    void appendAuditEvent(String eventType, UUID actorId, Camera before, Camera after);

    class DuplicateTechnicalReferenceException extends RuntimeException {
        public DuplicateTechnicalReferenceException(Throwable cause) {
            super(cause);
        }
    }
}
