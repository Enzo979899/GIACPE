package dev.enzo.giacpe.identity.application;

import dev.enzo.giacpe.identity.domain.model.ActivationStatus;
import dev.enzo.giacpe.identity.domain.model.User;
import dev.enzo.giacpe.identity.domain.model.UserRole;
import dev.enzo.giacpe.identity.domain.repository.UserRepository;
import dev.enzo.giacpe.identity.infrastructure.persistence.AccountEnrollmentRepository;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

@Service
@Transactional
public class AccountEnrollmentService {

    private final UserRepository users;
    private final AccountEnrollmentRepository enrollment;
    private final PasswordEncoder passwordEncoder;
    private final SecureRandom random = new SecureRandom();

    public AccountEnrollmentService(UserRepository users,
                                    AccountEnrollmentRepository enrollment,
                                    PasswordEncoder passwordEncoder) {
        this.users = users;
        this.enrollment = enrollment;
        this.passwordEncoder = passwordEncoder;
    }

    @PreAuthorize("hasRole('GLOBAL_ADMIN')")
    public IssuedInvitation preauthorize(String name, String email, UserRole role) {
        UUID actorId = currentGlobalAdminId();
        User user = User.createPending(name, email, role, Instant.now());

        try {
            enrollment.insertPendingUser(user);
        } catch (DataIntegrityViolationException exception) {
            if (exception.getCause() instanceof ConstraintViolationException constraint
                    && "uq_users_email_normalized".equals(constraint.getConstraintName())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "The email address is already registered");
            }
            throw exception;
        }

        UUID userId = user.getUserId();
        String token = generateToken();
        OffsetDateTime expiresAt = enrollment.issueInvitation(userId, hashToken(token));
        enrollment.appendAuditEvent("USER_PREAUTHORIZED", actorId, userId);
        return new IssuedInvitation(userId, token, expiresAt);
    }

    @PreAuthorize("hasRole('GLOBAL_ADMIN')")
    public IssuedInvitation renewInvitation(UUID userId) {
        UUID actorId = currentGlobalAdminId();
        String token = generateToken();
        OffsetDateTime expiresAt = enrollment.renewExpiredInvitation(userId, hashToken(token))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                        "The account has no expired invitation that can be renewed"));

        enrollment.appendAuditEvent("ACTIVATION_INVITATION_RENEWED", actorId, userId);
        return new IssuedInvitation(userId, token, expiresAt);
    }

    public void activate(String token, String password) {
        if (password.isBlank() || password.length() < 8 || password.length() > 36) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "The password must contain between 8 and 36 characters and cannot be blank");
        }
        if (password.codePoints().anyMatch(codePoint -> codePoint == 0x20E3 || codePoint == 0xFE0F
                || (codePoint > 0x7F && Character.isEmoji(codePoint)))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "The password cannot contain emoji");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "The password exceeds 72 UTF-8 bytes. Use fewer multibyte characters");
        }

        UUID userId = enrollment.consumeInvitation(hashToken(token))
                .orElseThrow(this::unavailableInvitation);
        User user = users.findById(userId)
                .filter(account -> account.getActivationStatus() == ActivationStatus.PENDING)
                .orElseThrow(this::unavailableInvitation);

        users.save(user.activate(passwordEncoder.encode(password), Instant.now()));
        enrollment.appendAuditEvent("USER_ACTIVATED", userId, userId);
    }

    private UUID currentGlobalAdminId() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();

        return users.findByEmail(email)
                .filter(user -> user.isEnabled()
                        && user.getActivationStatus() == ActivationStatus.ACTIVATED
                        && user.getUserRole() == UserRole.GLOBAL_ADMIN)
                .map(User::getUserId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));
    }

    private String generateToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String hashToken(String token) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private ResponseStatusException unavailableInvitation() {
        return new ResponseStatusException(HttpStatus.GONE,
                "The invitation is invalid or no longer available");
    }

    public record IssuedInvitation(UUID userId, String token, OffsetDateTime expiresAt) {}
}
