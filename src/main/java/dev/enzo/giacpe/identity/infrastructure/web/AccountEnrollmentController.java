package dev.enzo.giacpe.identity.infrastructure.web;

import dev.enzo.giacpe.identity.application.AccountEnrollmentService;
import dev.enzo.giacpe.identity.domain.model.UserRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.OffsetDateTime;
import java.util.UUID;

@RestController
@RequestMapping("/api/users")
public class AccountEnrollmentController {

    private final AccountEnrollmentService enrollment;
    private final URI activationPageUrl;

    public AccountEnrollmentController(
            AccountEnrollmentService enrollment,
            @Value("${giacpe.activation-page-url:http://localhost:8080/activate}")
            String activationPageUrl) {
        this.enrollment = enrollment;
        this.activationPageUrl = validateActivationPageUrl(activationPageUrl);
    }

    private static URI validateActivationPageUrl(String configuredUrl) {
        String error = "giacpe.activation-page-url must be an absolute HTTP or HTTPS URL with a valid host and port";
        URI url;
        try {
            url = new URI(configuredUrl).parseServerAuthority();
        } catch (URISyntaxException exception) {
            throw new IllegalArgumentException(error);
        }

        String scheme = url.getScheme();
        int port = url.getPort();
        if ((!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))
                || url.getHost() == null || port == 0 || port > 65535) {
            throw new IllegalArgumentException(error);
        }
        return url;
    }

    @PostMapping("/preauthorizations")
    public ResponseEntity<ActivationInvitationResponse> preauthorize(
            @Valid @RequestBody PreauthorizeUserRequest request) {
        var invitation = enrollment.preauthorize(request.name(), request.email(), request.role());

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

    private ActivationInvitationResponse toResponse(
            AccountEnrollmentService.IssuedInvitation invitation) {
        String activationUrl = activationPageUrl.resolve("#token=" + invitation.token()).toASCIIString();

        return new ActivationInvitationResponse(
                invitation.userId(), activationUrl, invitation.expiresAt());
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
