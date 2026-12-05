package dev.enzo.giacpe.facility.infrastructure.web;

import dev.enzo.giacpe.facility.application.ZoneService;
import dev.enzo.giacpe.facility.domain.model.Zone;
import dev.enzo.giacpe.facility.domain.model.ZoneStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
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
@RequestMapping("/api/zones")
public class ZoneController {

    private final ZoneService zones;

    public ZoneController(ZoneService zones) {
        this.zones = zones;
    }

    @GetMapping
    public List<ZoneResponse> list() {
        return zones.list().stream().map(ZoneResponse::from).toList();
    }

    @GetMapping("/{id}")
    public ResponseEntity<ZoneResponse> find(@PathVariable UUID id) {
        return ResponseEntity.of(zones.find(id).map(ZoneResponse::from));
    }

    @PostMapping
    public ResponseEntity<ZoneResponse> create(@Valid @RequestBody ZoneNameRequest request) {
        Zone zone = zones.create(request.name());
        return ResponseEntity.created(URI.create("/api/zones/" + zone.id())).body(ZoneResponse.from(zone));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ZoneResponse> rename(@PathVariable UUID id, @Valid @RequestBody ZoneNameRequest request) {
        return ResponseEntity.of(zones.rename(id, request.name()).map(ZoneResponse::from));
    }

    @PutMapping("/{id}/deactivation")
    public ResponseEntity<Void> deactivate(@PathVariable UUID id) {
        return zones.deactivate(id).isPresent()
                ? ResponseEntity.noContent().build()
                : ResponseEntity.status(HttpStatus.NOT_FOUND).build();
    }

    public record ZoneResponse(UUID id, String name, ZoneStatus status) {
        private static ZoneResponse from(Zone zone) {
            return new ZoneResponse(zone.id(), zone.name(), zone.status());
        }
    }

    public record ZoneNameRequest(@NotBlank @Size(max = 255) String name) {}
}
