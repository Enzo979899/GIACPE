package dev.enzo.giacpe.identity.infrastructure.persistence;

import dev.enzo.giacpe.identity.application.port.AccountEnrollmentRepository;
import dev.enzo.giacpe.identity.domain.model.User;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

@Repository
public class PostgresAccountEnrollmentRepositoryAdapter implements AccountEnrollmentRepository {

    private final SpringDataUserRepository users;
    private final JdbcClient jdbc;

    public PostgresAccountEnrollmentRepositoryAdapter(SpringDataUserRepository users, JdbcClient jdbc) {
        this.users = users;
        this.jdbc = jdbc;
    }

    @Override
    public void insertPendingUser(User user) {
        try {
            users.saveAndFlush(UserPersistenceMapper.toEntity(user));
        } catch (DataIntegrityViolationException exception) {
            if (exception.getCause() instanceof ConstraintViolationException constraint
                    && "uq_users_email_normalized".equals(constraint.getConstraintName())) {
                throw new EmailAlreadyRegisteredException(exception);
            }
            throw exception;
        }
    }

    @Override
    public OffsetDateTime issueInvitation(UUID userId, String tokenHash) {
        return jdbc.sql("""
                INSERT INTO activation_invitations (user_id, token_hash, expires_at)
                VALUES (:userId, :tokenHash, clock_timestamp() + INTERVAL '24 hours')
                RETURNING expires_at
                """)
                .param("userId", userId)
                .param("tokenHash", tokenHash)
                .query((row, index) -> row.getObject("expires_at", OffsetDateTime.class))
                .single();
    }

    @Override
    public Optional<RenewedInvitation> renewExpiredInvitation(UUID userId, String tokenHash) {
        return jdbc.sql("""
                UPDATE activation_invitations AS invitation
                SET token_hash = :tokenHash,
                    expires_at = clock_timestamp() + INTERVAL '24 hours'
                FROM users AS account
                WHERE invitation.user_id = :userId
                  AND account.id = invitation.user_id
                  AND account.activation_status = 'PENDING'
                  AND NOT account.archived
                  AND invitation.consumed_at IS NULL
                  AND invitation.expires_at <= clock_timestamp()
                RETURNING account.email, invitation.expires_at
                """)
                .param("userId", userId)
                .param("tokenHash", tokenHash)
                .query((row, index) -> new RenewedInvitation(row.getString("email"),
                        row.getObject("expires_at", OffsetDateTime.class)))
                .optional();
    }

    @Override
    public Optional<UUID> consumeInvitation(String tokenHash) {
        return jdbc.sql("""
                UPDATE activation_invitations
                SET consumed_at = clock_timestamp()
                WHERE token_hash = :tokenHash
                  AND consumed_at IS NULL
                  AND expires_at > clock_timestamp()
                RETURNING user_id
                """)
                .param("tokenHash", tokenHash)
                .query((row, index) -> row.getObject("user_id", UUID.class))
                .optional();
    }

    @Override
    public void appendAuditEvent(String eventType, UUID actorId, UUID subjectId) {
        jdbc.sql("""
                INSERT INTO audit_events (event_type, actor_user_id, subject_user_id)
                VALUES (:eventType, :actorId, :subjectId)
                """)
                .param("eventType", eventType)
                .param("actorId", actorId)
                .param("subjectId", subjectId)
                .update();
    }
}
