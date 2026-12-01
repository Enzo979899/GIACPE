package dev.enzo.giacpe.facility.infrastructure.web;

import dev.enzo.giacpe.facility.application.ZoneService;
import dev.enzo.giacpe.facility.domain.model.Zone;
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
    public List<Zone> list() {
        return zones.list();
    }

    @GetMapping("/{id}")
    public ResponseEntity<Zone> find(@PathVariable UUID id) {
        return ResponseEntity.of(zones.find(id));
    }

    @PostMapping
    public ResponseEntity<Zone> create(@Valid @RequestBody ZoneNameRequest request) {
        Zone zone = zones.create(request.name());
        return ResponseEntity.created(URI.create("/api/zones/" + zone.id())).body(zone);
    }

    @PutMapping("/{id}")
    public ResponseEntity<Zone> rename(@PathVariable UUID id, @Valid @RequestBody ZoneNameRequest request) {
        return ResponseEntity.of(zones.rename(id, request.name()));
    }

    @PutMapping("/{id}/deactivation")
    public ResponseEntity<Void> deactivate(@PathVariable UUID id) {
        return zones.deactivate(id).isPresent()
                ? ResponseEntity.noContent().build()
                : ResponseEntity.status(HttpStatus.NOT_FOUND).build();
    }

    public record ZoneNameRequest(@NotBlank @Size(max = 255) String name) {}
}
