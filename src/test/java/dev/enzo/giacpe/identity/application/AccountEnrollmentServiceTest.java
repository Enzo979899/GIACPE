package dev.enzo.giacpe.identity.application;

import dev.enzo.giacpe.identity.application.port.AccountEnrollmentRepository;
import dev.enzo.giacpe.identity.application.port.AccountEnrollmentRepository.EmailAlreadyRegisteredException;
import dev.enzo.giacpe.identity.application.port.AccountEnrollmentRepository.RenewedInvitation;
import dev.enzo.giacpe.identity.application.port.ActivationInvitationEmail;
import dev.enzo.giacpe.identity.application.port.UserAccessRepository;
import dev.enzo.giacpe.identity.domain.model.ActivationStatus;
import dev.enzo.giacpe.identity.domain.model.User;
import dev.enzo.giacpe.identity.domain.model.UserRole;
import dev.enzo.giacpe.identity.domain.repository.UserRepository;
import dev.enzo.giacpe.shared.application.ApplicationException;
import dev.enzo.giacpe.shared.application.ApplicationException.Kind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AccountEnrollmentServiceTest {

    private static final String EMAIL = "invitee@example.com";
    private static final OffsetDateTime EXPIRY = OffsetDateTime.parse("2026-10-01T10:00:00Z");

    private final AccountEnrollmentRepository enrollment = mock(AccountEnrollmentRepository.class);
    private final ActivationInvitationEmail invitationEmail = mock(ActivationInvitationEmail.class);
    private final ActiveGlobalAdministratorLookup administrators = mock(ActiveGlobalAdministratorLookup.class);
    private final AccountEnrollmentService service = new AccountEnrollmentService(mock(UserRepository.class),
            enrollment, invitationEmail, mock(UserAccessRepository.class), mock(PasswordEncoder.class), administrators);

    @ParameterizedTest
    @EnumSource(UserRole.class)
    void shouldSendInvitationForTheNewPendingAccount(UserRole role) {
        UUID actorId = UUID.randomUUID();
        when(administrators.currentId()).thenReturn(Optional.of(actorId));
        when(enrollment.issueInvitation(any(), anyString())).thenReturn(EXPIRY);

        var invitation = service.invite("Invitee", "Invitee@Example.com", role);

        var insertion = ArgumentCaptor.forClass(User.class);
        var order = inOrder(enrollment, invitationEmail);
        order.verify(enrollment).insertPendingUser(insertion.capture());
        order.verify(enrollment).issueInvitation(eq(invitation.userId()), matches("[a-f0-9]{64}"));
        order.verify(enrollment).appendAuditEvent("USER_PREAUTHORIZED", actorId, invitation.userId());
        order.verify(invitationEmail).send(EMAIL, invitation.token(), EXPIRY);
        verifyNoMoreInteractions(invitationEmail);

        User pending = insertion.getValue();
        assertEquals(invitation.userId(), pending.getUserId());
        assertEquals(role, pending.getUserRole());
        assertEquals(ActivationStatus.PENDING, pending.getActivationStatus());
        assertFalse(pending.isEnabled());
        assertNull(pending.getPasswordHash());
        assertEquals(EXPIRY, invitation.expiresAt());
    }

    @Test
    void shouldNotSendIfTheActorIsNotAnActiveGlobalAdmin() {
        when(administrators.currentId()).thenReturn(Optional.empty());

        var initial = assertThrows(ApplicationException.class,
                () -> service.invite("Invitee", EMAIL, UserRole.MANAGER));
        var renewal = assertThrows(ApplicationException.class, () -> service.renewInvitation(UUID.randomUUID()));

        assertEquals(Kind.FORBIDDEN, initial.kind());
        assertEquals(Kind.FORBIDDEN, renewal.kind());
        verifyNoInteractions(enrollment, invitationEmail);
    }

    @Test
    void shouldNotSendIfTheEmailIsAlreadyRegistered() {
        when(administrators.currentId()).thenReturn(Optional.of(UUID.randomUUID()));
        doThrow(new EmailAlreadyRegisteredException(null)).when(enrollment).insertPendingUser(any());

        var exception = assertThrows(ApplicationException.class,
                () -> service.invite("Invitee", EMAIL, UserRole.FIELD_OFFICER));

        assertEquals(Kind.CONFLICT, exception.kind());
        verifyNoInteractions(invitationEmail);
    }

    @Test
    void shouldSendRenewalToTheStoredEmail() {
        UUID actorId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        when(administrators.currentId()).thenReturn(Optional.of(actorId));
        when(enrollment.renewExpiredInvitation(eq(userId), anyString()))
                .thenReturn(Optional.of(new RenewedInvitation(EMAIL, EXPIRY)));

        var renewed = service.renewInvitation(userId);

        var order = inOrder(enrollment, invitationEmail);
        order.verify(enrollment).renewExpiredInvitation(eq(userId), matches("[a-f0-9]{64}"));
        order.verify(enrollment).appendAuditEvent("ACTIVATION_INVITATION_RENEWED", actorId, userId);
        order.verify(invitationEmail).send(EMAIL, renewed.token(), EXPIRY);
        verifyNoMoreInteractions(invitationEmail);
        assertEquals(EXPIRY, renewed.expiresAt());
    }

    @Test
    void shouldNotSendIfTheInvitationCannotBeRenewed() {
        UUID userId = UUID.randomUUID();
        when(administrators.currentId()).thenReturn(Optional.of(UUID.randomUUID()));
        when(enrollment.renewExpiredInvitation(eq(userId), anyString())).thenReturn(Optional.empty());

        var exception = assertThrows(ApplicationException.class, () -> service.renewInvitation(userId));

        assertEquals(Kind.CONFLICT, exception.kind());
        verifyNoInteractions(invitationEmail);
    }
}
