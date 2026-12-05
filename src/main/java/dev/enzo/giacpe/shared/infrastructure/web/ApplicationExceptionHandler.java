package dev.enzo.giacpe.shared.infrastructure.web;

import dev.enzo.giacpe.shared.application.ApplicationException;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;

import java.io.IOException;

@ControllerAdvice
public class ApplicationExceptionHandler {

    @ExceptionHandler(ApplicationException.class)
    public void handle(ApplicationException exception, HttpServletResponse response) throws IOException {
        HttpStatus status = switch (exception.kind()) {
            case INVALID_INPUT -> HttpStatus.BAD_REQUEST;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case NO_LONGER_AVAILABLE -> HttpStatus.GONE;
        };
        response.sendError(status.value(), exception.getMessage());
    }
}
