package dev.enzo.giacpe.identity.infrastructure.web;

import dev.enzo.giacpe.identity.application.UserAccessService;
import dev.enzo.giacpe.identity.domain.model.ActivationStatus;
import dev.enzo.giacpe.identity.domain.model.UserRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@RestController
public class UserAccessController {

    private final UserAccessService access;

    public UserAccessController(UserAccessService access) {
        this.access = access;
    }

    @GetMapping("/api/users")
    public List<UserSummaryResponse> listUsers() {
        return access.listUsers().stream()
                .map(user -> new UserSummaryResponse(user.getUserId(), user.getName(), user.getEmail(),
                        user.getUserRole(), user.getActivationStatus(), user.isEnabled()))
                .toList();
    }

    @GetMapping("/api/users/field-officers")
    public List<FieldOfficerOptionResponse> listFieldOfficers() {
        return access.listActiveFieldOfficers().stream()
                .map(officer -> new FieldOfficerOptionResponse(officer.id(), officer.name(), officer.floorId()))
                .toList();
    }

    @PutMapping("/api/users/{userId}/access")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changeAccess(@PathVariable UUID userId, @Valid @RequestBody ChangeUserAccessRequest request) {
        requireSuccess(access.changeAccess(userId, request.role(), request.enabled()));
    }

    @DeleteMapping("/api/users/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void archiveUser(@PathVariable UUID userId) {
        requireSuccess(access.archive(userId));
    }

    private static void requireSuccess(UserAccessService.ChangeResult result) {
        switch (result) {
            case SUCCESS -> { }
            case USER_NOT_FOUND -> throw new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found");
            case USER_PENDING -> throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Only activated accounts can change access");
            case LAST_ACTIVE_GLOBAL_ADMIN -> throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "The last active global administrator must retain access");
        }
    }

    @GetMapping("/api/users/{userId}/floor")
    public FloorResponse getFloor(@PathVariable UUID userId) {
        return new FloorResponse(access.getFloor(userId));
    }

    @PutMapping("/api/users/{userId}/floor")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setFloor(@PathVariable UUID userId, @Valid @RequestBody SetFloorRequest request) {
        access.changeFloor(userId, request.floorId());
    }

    @DeleteMapping("/api/users/{userId}/floor")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeFloor(@PathVariable UUID userId) {
        access.changeFloor(userId, null);
    }

    public record FieldOfficerOptionResponse(UUID id, String name, UUID floorId) {}

    public record FloorResponse(UUID floorId) {}

    public record SetFloorRequest(@NotNull UUID floorId) {}

    public record UserSummaryResponse(UUID id, String name, String email, UserRole role,
                                      ActivationStatus activationStatus, boolean enabled) {}

    public record ChangeUserAccessRequest(@NotNull UserRole role, @NotNull Boolean enabled) {}
}
