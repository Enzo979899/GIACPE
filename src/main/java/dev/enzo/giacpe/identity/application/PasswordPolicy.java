package dev.enzo.giacpe.identity.application;

import dev.enzo.giacpe.shared.application.ApplicationException;
import dev.enzo.giacpe.shared.application.ApplicationException.Kind;

import java.nio.charset.StandardCharsets;

public final class PasswordPolicy {

    private PasswordPolicy() {}

    public static void validate(String password) {
        if (password == null || password.isBlank() || password.length() < 8 || password.length() > 36) {
            throw new ApplicationException(Kind.INVALID_INPUT,
                    "The password must contain between 8 and 36 characters and cannot be blank");
        }
        if (password.codePoints().anyMatch(codePoint -> codePoint == 0x20E3 || codePoint == 0xFE0F
                || (codePoint > 0x7F && Character.isEmoji(codePoint)))) {
            throw new ApplicationException(Kind.INVALID_INPUT,
                    "The password cannot contain emoji");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ApplicationException(Kind.INVALID_INPUT,
                    "The password exceeds 72 UTF-8 bytes. Use fewer multibyte characters");
        }
    }
}
