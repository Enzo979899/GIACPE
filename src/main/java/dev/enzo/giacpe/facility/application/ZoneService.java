package dev.enzo.giacpe.facility.application;

import dev.enzo.giacpe.facility.domain.model.Zone;
import dev.enzo.giacpe.facility.domain.model.ZoneStatus;
import dev.enzo.giacpe.facility.infrastructure.persistence.CameraRepository;
import dev.enzo.giacpe.facility.infrastructure.persistence.ZoneRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@PreAuthorize("hasRole('GLOBAL_ADMIN')")
@Transactional
public class ZoneService {

    private final ZoneRepository zones;
    private final CameraRepository cameras;
    private final FacilityAdministrator administrator;

    public ZoneService(ZoneRepository zones, CameraRepository cameras, FacilityAdministrator administrator) {
        this.zones = zones;
        this.cameras = cameras;
        this.administrator = administrator;
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    @Transactional(readOnly = true)
    public List<Zone> list() {
        return zones.findAll();
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    @Transactional(readOnly = true)
    public Optional<Zone> find(UUID id) {
        return zones.findById(id);
    }

    public Zone create(String name) {
        UUID actorId = administrator.currentId();
        Zone zone = new Zone(UUID.randomUUID(), name.strip(), ZoneStatus.ACTIVE);
        zones.insert(zone);
        zones.appendAuditEvent("ZONE_CREATED", actorId, null, zone);
        return zone;
    }

    public Optional<Zone> rename(UUID id, String name) {
        UUID actorId = administrator.currentId();
        return zones.findByIdForUpdate(id).map(before -> saveChange(
                "ZONE_UPDATED", actorId, before, new Zone(id, name.strip(), before.status())));
    }

    public Optional<Zone> deactivate(UUID id) {
        UUID actorId = administrator.currentId();
        return zones.findByIdForUpdate(id).map(before -> {
            if (cameras.existsActiveByZoneId(id)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Zone still has active cameras");
            }
            return saveChange("ZONE_DEACTIVATED", actorId, before, new Zone(id, before.name(), ZoneStatus.INACTIVE));
        });
    }

    private Zone saveChange(String eventType, UUID actorId, Zone before, Zone after) {
        if (!before.equals(after)) {
            zones.update(after);
            zones.appendAuditEvent(eventType, actorId, before, after);
        }
        return after;
    }

}
