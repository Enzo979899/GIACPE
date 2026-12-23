package dev.enzo.giacpe.facility.infrastructure.web;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonInclude;
import dev.enzo.giacpe.facility.application.CameraService;
import dev.enzo.giacpe.facility.domain.model.Camera;
import dev.enzo.giacpe.facility.domain.model.CameraStatus;
import dev.enzo.giacpe.shared.application.ApplicationException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.http.CacheControl;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/cameras")
public class CameraController {

    private final CameraService cameras;

    public CameraController(CameraService cameras) {
        this.cameras = cameras;
    }

    @GetMapping
    public List<CameraResponse> list() {
        return cameras.list().stream().map(CameraResponse::from).toList();
    }

    @GetMapping("/{id}")
    public ResponseEntity<CameraResponse> find(@PathVariable UUID id) {
        return ResponseEntity.of(cameras.find(id).map(CameraResponse::from));
    }

    @PostMapping
    public ResponseEntity<CameraResponse> create(@Valid @RequestBody CameraRequest request) {
        var created = cameras.create(request.technicalReference(), request.status());
        return ResponseEntity.created(URI.create("/api/cameras/" + created.camera().id()))
                .cacheControl(CacheControl.noStore())
                .body(CameraResponse.from(created.camera(), created.ingestionToken()));
    }

    @PutMapping("/{id}")
    public ResponseEntity<CameraResponse> update(@PathVariable UUID id, @Valid @RequestBody CameraRequest request) {
        return ResponseEntity.of(cameras.update(id, request.technicalReference(), request.status())
                .map(CameraResponse::from));
    }

    @PutMapping("/{id}/status")
    public ResponseEntity<CameraResponse> changeStatus(@PathVariable UUID id,
                                                        @Valid @RequestBody CameraStatusRequest request) {
        return ResponseEntity.of(cameras.changeStatus(id, request.status()).map(CameraResponse::from));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> archive(@PathVariable UUID id,
                                        @RequestParam(defaultValue = "false") boolean permanent) {
        if (permanent) {
            cameras.delete(id);
        } else {
            cameras.archive(id);
        }
        return ResponseEntity.noContent().build();
    }

    public record CameraStatusRequest(@NotNull CameraStatus status) {}

    @PutMapping("/{id}/video-source")
    public ResponseEntity<CameraResponse> configureVideoSource(@PathVariable UUID id,
                                                               @RequestBody VideoSourceRequest request) {
        return ResponseEntity.of(cameras.configureVideoSource(id, request.referenceText()).map(CameraResponse::from));
    }

    public record VideoSourceRequest(@JsonProperty(required = true) JsonNode videoReference) {
        private String referenceText() {
            if (videoReference == null || videoReference.isNull()) {
                return null;
            }
            if (!videoReference.isTextual()) {
                throw new ApplicationException(ApplicationException.Kind.INVALID_INPUT, "Video reference must be text");
            }
            return videoReference.asText();
        }
    }

    public record CameraResponse(UUID id, String technicalReference, CameraStatus status,
                                 String videoReference,
                                 @JsonInclude(JsonInclude.Include.NON_NULL) String ingestionToken) {
        private static CameraResponse from(Camera camera) {
            return from(camera, null);
        }

        private static CameraResponse from(Camera camera, String ingestionToken) {
            return new CameraResponse(camera.id(), camera.technicalReference(), camera.status(),
                    camera.videoReference(), ingestionToken);
        }
    }

    public record CameraRequest(
            @NotBlank @Size(max = 255) String technicalReference,
            @NotNull CameraStatus status
    ) {}
}
