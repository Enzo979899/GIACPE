package dev.enzo.giacpe.facility.application;

import dev.enzo.giacpe.identity.domain.model.User;
import dev.enzo.giacpe.identity.domain.repository.UserRepository;
import dev.enzo.giacpe.facility.domain.model.Zone;
import dev.enzo.giacpe.facility.domain.model.ZoneStatus;
import dev.enzo.giacpe.facility.infrastructure.persistence.ZoneRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@PreAuthorize("hasRole('GLOBAL_ADMIN')")
@Transactional
public class ZoneService {

    private final ZoneRepository zones;
    private final UserRepository users;

    public ZoneService(ZoneRepository zones, UserRepository users) {
        this.zones = zones;
        this.users = users;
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
        UUID actorId = activeAdminId();
        Zone zone = new Zone(UUID.randomUUID(), name.strip(), ZoneStatus.ACTIVE);
        zones.insert(zone);
        zones.appendAuditEvent("ZONE_CREATED", actorId, null, zone);
        return zone;
    }

    public Optional<Zone> rename(UUID id, String name) {
        UUID actorId = activeAdminId();
        return zones.findByIdForUpdate(id).map(before -> saveChange(
                "ZONE_UPDATED", actorId, before, new Zone(id, name.strip(), before.status())));
    }

    public Optional<Zone> deactivate(UUID id) {
        UUID actorId = activeAdminId();
        return zones.findByIdForUpdate(id).map(before -> saveChange(
                "ZONE_DEACTIVATED", actorId, before, new Zone(id, before.name(), ZoneStatus.INACTIVE)));
    }

    private Zone saveChange(String eventType, UUID actorId, Zone before, Zone after) {
        if (!before.equals(after)) {
            zones.update(after);
            zones.appendAuditEvent(eventType, actorId, before, after);
        }
        return after;
    }

    private UUID activeAdminId() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        return users.findByEmail(email)
                .filter(User::isActiveGlobalAdmin)
                .map(User::getUserId)
                .orElseThrow(() -> new AccessDeniedException("An active global administrator is required"));
    }
}
