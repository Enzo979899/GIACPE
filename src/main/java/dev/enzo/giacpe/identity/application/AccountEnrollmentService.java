package dev.enzo.giacpe.identity.application;

import dev.enzo.giacpe.identity.application.port.AccountEnrollmentRepository;
import dev.enzo.giacpe.identity.application.port.ActivationInvitationEmail;
import dev.enzo.giacpe.identity.application.port.UserAccessRepository;
import dev.enzo.giacpe.identity.domain.model.ActivationStatus;
import dev.enzo.giacpe.identity.domain.model.User;
import dev.enzo.giacpe.identity.domain.model.UserRole;
import dev.enzo.giacpe.identity.domain.repository.UserRepository;
import dev.enzo.giacpe.shared.application.ApplicationException;
import dev.enzo.giacpe.shared.application.ApplicationException.Kind;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
    private final ActivationInvitationEmail invitationEmail;
    private final UserAccessRepository access;
    private final PasswordEncoder passwordEncoder;
    private final ActiveGlobalAdministratorLookup administrators;
    private final SecureRandom random = new SecureRandom();

    public AccountEnrollmentService(UserRepository users,
                                    AccountEnrollmentRepository enrollment,
                                    ActivationInvitationEmail invitationEmail,
                                    UserAccessRepository access, PasswordEncoder passwordEncoder,
                                    ActiveGlobalAdministratorLookup administrators) {
        this.users = users;
        this.enrollment = enrollment;
        this.invitationEmail = invitationEmail;
        this.access = access;
        this.passwordEncoder = passwordEncoder;
        this.administrators = administrators;
    }

    @PreAuthorize("hasRole('GLOBAL_ADMIN')")
    public IssuedInvitation invite(String name, String email, UserRole role) {
        UUID actorId = currentGlobalAdminId();
        User user = User.createPending(name, email, role, Instant.now());

        try {
            enrollment.insertPendingUser(user);
        } catch (AccountEnrollmentRepository.EmailAlreadyRegisteredException exception) {
            throw new ApplicationException(Kind.CONFLICT,
                    "The email address is already registered", exception);
        }

        UUID userId = user.getUserId();
        String token = generateToken();
        OffsetDateTime expiresAt = enrollment.issueInvitation(userId, hashToken(token));
        enrollment.appendAuditEvent("USER_PREAUTHORIZED", actorId, userId);
        invitationEmail.send(user.getEmail(), token, expiresAt);
        return new IssuedInvitation(userId, token, expiresAt);
    }

    @PreAuthorize("hasRole('GLOBAL_ADMIN')")
    public IssuedInvitation renewInvitation(UUID userId) {
        access.lockAccessChanges();
        UUID actorId = currentGlobalAdminId();
        String token = generateToken();
        var renewed = enrollment.renewExpiredInvitation(userId, hashToken(token))
                .orElseThrow(() -> new ApplicationException(Kind.CONFLICT,
                        "The account has no expired invitation that can be renewed"));

        enrollment.appendAuditEvent("ACTIVATION_INVITATION_RENEWED", actorId, userId);
        invitationEmail.send(renewed.email(), token, renewed.expiresAt());
        return new IssuedInvitation(userId, token, renewed.expiresAt());
    }

    public void activate(String token, String password) {
        PasswordPolicy.validate(password);
        access.lockAccessChanges();

        UUID userId = enrollment.consumeInvitation(hashToken(token))
                .orElseThrow(this::unavailableInvitation);
        User user = users.findById(userId)
                .filter(account -> account.getActivationStatus() == ActivationStatus.PENDING)
                .orElseThrow(this::unavailableInvitation);

        users.save(user.activate(passwordEncoder.encode(password), Instant.now()));
        enrollment.appendAuditEvent("USER_ACTIVATED", userId, userId);
    }

    private UUID currentGlobalAdminId() {
        return administrators.currentId()
                .orElseThrow(() -> new ApplicationException(Kind.FORBIDDEN, null));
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

    private ApplicationException unavailableInvitation() {
        return new ApplicationException(Kind.NO_LONGER_AVAILABLE,
                "The invitation is invalid or no longer available");
    }

    public record IssuedInvitation(UUID userId, String token, OffsetDateTime expiresAt) {}
}
