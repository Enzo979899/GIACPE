package dev.enzo.giacpe.identity.application.port;

public interface UserSessionRevocation {

    void revokeAllSessions(String email);
}
