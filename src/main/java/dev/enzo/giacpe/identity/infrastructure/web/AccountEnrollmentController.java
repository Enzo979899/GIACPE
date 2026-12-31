package dev.enzo.giacpe.identity.infrastructure.web;

import dev.enzo.giacpe.identity.application.AccountEnrollmentService;
import dev.enzo.giacpe.identity.application.port.ActivationInvitationEmail.DeliveryFailedException;
import dev.enzo.giacpe.identity.domain.model.UserRole;
import dev.enzo.giacpe.identity.infrastructure.ActivationInvitationLink;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.UUID;

@RestController
@RequestMapping("/api/users")
public class AccountEnrollmentController {

    private final AccountEnrollmentService enrollment;
    private final ActivationInvitationLink activationLink;

    public AccountEnrollmentController(
            AccountEnrollmentService enrollment,
            ActivationInvitationLink activationLink) {
        this.enrollment = enrollment;
        this.activationLink = activationLink;
    }

    @PostMapping("/preauthorizations")
    public ResponseEntity<ActivationInvitationResponse> preauthorize(
            @Valid @RequestBody PreauthorizeUserRequest request) {
        var invitation = enrollment.invite(request.name(), request.email(), request.role());

        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(toResponse(invitation));
    }

    @PostMapping("/{userId}/activation-invitation/renew")
    public ResponseEntity<ActivationInvitationResponse> renewInvitation(
            @PathVariable UUID userId) {
        var invitation = enrollment.renewInvitation(userId);

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(toResponse(invitation));
    }

    @PostMapping("/activation")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void activate(@Valid @RequestBody ActivateUserRequest request) {
        enrollment.activate(request.token(), request.password());
    }

    @ExceptionHandler(DeliveryFailedException.class)
    public void handleDeliveryFailure(DeliveryFailedException exception, HttpServletResponse response)
            throws IOException {
        response.sendError(HttpStatus.SERVICE_UNAVAILABLE.value(), exception.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public void handleInvalidRequest(MethodArgumentNotValidException exception, HttpServletResponse response)
            throws IOException {
        response.sendError(exception.getStatusCode().value(), exception.getBody().getDetail());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public void handleUnreadableRequest(HttpServletResponse response) throws IOException {
        response.sendError(HttpStatus.BAD_REQUEST.value());
    }

    private ActivationInvitationResponse toResponse(
            AccountEnrollmentService.IssuedInvitation invitation) {
        return new ActivationInvitationResponse(
                invitation.userId(), activationLink.forToken(invitation.token()), invitation.expiresAt());
    }

    public record PreauthorizeUserRequest(
            @NotBlank @Size(max = 150) String name,
            @NotBlank @Email @Size(max = 255) String email,
            @NotNull UserRole role) {}

    public record ActivateUserRequest(
            @NotNull @Pattern(regexp = "[A-Za-z0-9_-]{43}") String token,
            @NotBlank @Size(min = 8, max = 36) String password) {}

    public record ActivationInvitationResponse(
            UUID userId, String activationUrl, OffsetDateTime expiresAt) {}
}
