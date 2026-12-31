package dev.enzo.giacpe.shared.application;

public final class ApplicationException extends RuntimeException {

    private final Kind kind;

    public ApplicationException(Kind kind, String message) {
        this(kind, message, null);
    }

    public ApplicationException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }

    public enum Kind {
        INVALID_INPUT,
        NOT_FOUND,
        CONFLICT,
        FORBIDDEN,
        NO_LONGER_AVAILABLE
    }
}
