package dev.enzo.giacpe.identity.infrastructure.mail;

import dev.enzo.giacpe.identity.application.port.ActivationInvitationEmail.DeliveryFailedException;
import dev.enzo.giacpe.identity.infrastructure.ActivationInvitationLink;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.env.MockEnvironment;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SmtpActivationInvitationEmailTest {

    private static final String FROM = "no-reply@example.com";
    private static final String RECIPIENT = "invitee@example.com";
    private static final String ACTIVATION_PAGE = "https://giacpe.example.com/activate";
    private static final OffsetDateTime EXPIRY = OffsetDateTime.parse("2026-10-01T10:00:00Z");

    private final JavaMailSender mailSender = mock(JavaMailSender.class);
    private final SmtpActivationInvitationEmail invitationEmail = new SmtpActivationInvitationEmail(
            mailSender, new ActivationInvitationLink(ACTIVATION_PAGE, new MockEnvironment()), FROM, "smtp.example.com");

    @Test
    void shouldSendTheActivationLinkAndExpiryToTheInvitee() {
        String fragmentValue = UUID.randomUUID().toString();

        invitationEmail.send(RECIPIENT, fragmentValue, EXPIRY);

        var sent = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(sent.capture());
        SimpleMailMessage message = sent.getValue();
        assertEquals(FROM, message.getFrom());
        assertArrayEquals(new String[]{RECIPIENT}, message.getTo());
        assertEquals("Activate your GIACPE account", message.getSubject());
        assertTrue(message.getText().contains(ACTIVATION_PAGE + "#token=" + fragmentValue));
        assertTrue(message.getText().contains(EXPIRY.toString()));
    }

    @Test
    void shouldReportMailFailureWithoutExposingProviderDetails() {
        String fragmentValue = UUID.randomUUID().toString();
        doThrow(new MailSendException("Rejected message: " + fragmentValue))
                .when(mailSender).send(any(SimpleMailMessage.class));

        var exception = assertThrows(DeliveryFailedException.class,
                () -> invitationEmail.send(RECIPIENT, fragmentValue, EXPIRY));

        assertFalse(exception.getMessage().contains(fragmentValue));
        assertNull(exception.getCause());
    }

    @Test
    void shouldRequireAnActivationPageWhenSmtpIsConfiguredOutsideDevelopment() {
        var activationLink = new ActivationInvitationLink("", new MockEnvironment());

        var error = assertThrows(IllegalArgumentException.class,
                () -> new SmtpActivationInvitationEmail(mailSender, activationLink, FROM, "smtp.example.com"));

        assertTrue(error.getMessage().contains("GIACPE_ACTIVATION_PAGE_URL"));
        verifyNoInteractions(mailSender);
    }

    @Test
    void shouldRejectDeliveryWhenSmtpHostIsMissing() {
        var activationLink = new ActivationInvitationLink("", new MockEnvironment());
        var disabledInvitationEmail = new SmtpActivationInvitationEmail(mailSender, activationLink, FROM, "");

        assertThrows(DeliveryFailedException.class,
                () -> disabledInvitationEmail.send(RECIPIENT, UUID.randomUUID().toString(), EXPIRY));
        verifyNoInteractions(mailSender);
    }
}
