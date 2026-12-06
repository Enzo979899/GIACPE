package dev.enzo.giacpe.alert.infrastructure.web;

import dev.enzo.giacpe.shared.application.ApplicationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(basePackageClasses = AlertReviewController.class)
public class AlertApplicationErrorHandler {

    @ExceptionHandler(ApplicationException.class)
    public ProblemDetail applicationError(ApplicationException exception) {
        HttpStatus status = switch (exception.kind()) {
            case INVALID_INPUT -> HttpStatus.BAD_REQUEST;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case NO_LONGER_AVAILABLE -> HttpStatus.GONE;
        };
        return ProblemDetail.forStatusAndDetail(status, exception.getMessage());
    }
}
