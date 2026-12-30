package dev.enzo.giacpe.identity.infrastructure.mail;

import dev.enzo.giacpe.identity.application.port.ActivationInvitationEmail;
import dev.enzo.giacpe.identity.infrastructure.ActivationInvitationLink;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;

@Component
public class SmtpActivationInvitationEmail implements ActivationInvitationEmail {

    private final JavaMailSender mailSender;
    private final ActivationInvitationLink activationLink;
    private final String from;
    private final boolean smtpConfigured;

    public SmtpActivationInvitationEmail(JavaMailSender mailSender, ActivationInvitationLink activationLink,
                                         @Value("${giacpe.mail.from}") String from,
                                         @Value("${spring.mail.host}") String smtpHost) {
        this.mailSender = mailSender;
        this.activationLink = activationLink;
        this.from = from;
        this.smtpConfigured = !smtpHost.isBlank();
        if (smtpConfigured) {
            activationLink.requireConfigured();
        }
    }

    @Override
    public void send(String recipient, String token, OffsetDateTime expiresAt) {
        if (!smtpConfigured) {
            throw new DeliveryFailedException();
        }

        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(recipient);
        message.setSubject("Activate your GIACPE account");
        message.setText("""
                You have been invited to GIACPE. Open this link to set your password and activate your account:

                %s

                This invitation expires at %s.
                """.formatted(activationLink.forToken(token), expiresAt));

        try {
            mailSender.send(message);
        } catch (MailException exception) {
            throw new DeliveryFailedException();
        }
    }
}
