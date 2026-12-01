package dev.enzo.giacpe.facility.infrastructure.web;

import dev.enzo.giacpe.facility.application.CameraService;
import dev.enzo.giacpe.facility.domain.model.Camera;
import dev.enzo.giacpe.facility.domain.model.CameraStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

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
    public List<Camera> list() {
        return cameras.list();
    }

    @GetMapping("/{id}")
    public ResponseEntity<Camera> find(@PathVariable UUID id) {
        return ResponseEntity.of(cameras.find(id));
    }

    @PostMapping
    public ResponseEntity<Camera> create(@Valid @RequestBody CameraRequest request) {
        Camera camera = cameras.create(request.technicalReference(), request.status(), request.zoneId());
        return ResponseEntity.created(URI.create("/api/cameras/" + camera.id())).body(camera);
    }

    @PutMapping("/{id}")
    public ResponseEntity<Camera> update(@PathVariable UUID id, @Valid @RequestBody CameraRequest request) {
        return ResponseEntity.of(cameras.update(id, request.technicalReference(), request.status(), request.zoneId()));
    }

    public record CameraRequest(
            @NotBlank @Size(max = 255) String technicalReference,
            @NotNull CameraStatus status,
            UUID zoneId
    ) {}
}
