package dev.enzo.giacpe.integration;

import dev.enzo.giacpe.alert.casehistory.infrastructure.web.CaseHistoryController;
import dev.enzo.giacpe.alert.evidence.infrastructure.web.EvidenceController;
import dev.enzo.giacpe.alert.review.infrastructure.web.AlertReviewController;
import dev.enzo.giacpe.operations.infrastructure.web.ActiveAttentionResponse;
import dev.enzo.giacpe.shared.application.ApplicationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(basePackageClasses = {AlertReviewController.class, ActiveAttentionResponse.class,
        CaseHistoryController.class, EvidenceController.class},
        basePackages = {"dev.enzo.giacpe.alert.incident", "dev.enzo.giacpe.alert.detection.infrastructure.web"})
public class OperationalApplicationErrorHandler {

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
