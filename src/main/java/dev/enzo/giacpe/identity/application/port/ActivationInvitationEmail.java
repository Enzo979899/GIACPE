package dev.enzo.giacpe.identity.application.port;

import java.time.OffsetDateTime;

public interface ActivationInvitationEmail {

    void send(String recipient, String token, OffsetDateTime expiresAt);

    class DeliveryFailedException extends RuntimeException {
        public DeliveryFailedException() {
            super("The activation invitation email could not be sent");
        }
    }
}
