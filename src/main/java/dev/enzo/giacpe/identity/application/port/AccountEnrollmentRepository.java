package dev.enzo.giacpe.identity.application.port;

import dev.enzo.giacpe.identity.domain.model.User;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

public interface AccountEnrollmentRepository {

    void insertPendingUser(User user);

    OffsetDateTime issueInvitation(UUID userId, String tokenHash);

    Optional<RenewedInvitation> renewExpiredInvitation(UUID userId, String tokenHash);

    Optional<UUID> consumeInvitation(String tokenHash);

    void appendAuditEvent(String eventType, UUID actorId, UUID subjectId);

    record RenewedInvitation(String email, OffsetDateTime expiresAt) {}

    class EmailAlreadyRegisteredException extends RuntimeException {
        public EmailAlreadyRegisteredException(Throwable cause) {
            super(cause);
        }
    }
}
