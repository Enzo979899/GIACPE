package dev.enzo.giacpe.facility.infrastructure.persistence;

import dev.enzo.giacpe.facility.application.ZoneLookup;
import dev.enzo.giacpe.facility.application.port.ZoneRepository;
import dev.enzo.giacpe.facility.domain.model.Zone;
import dev.enzo.giacpe.facility.domain.model.ZoneStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class PostgresZoneRepositoryAdapter implements ZoneRepository, ZoneLookup {

    private static final RowMapper<Zone> ZONE_MAPPER = (row, index) -> new Zone(
            row.getObject("id", UUID.class), row.getString("name"), ZoneStatus.valueOf(row.getString("status")));

    private final JdbcClient jdbc;

    public PostgresZoneRepositoryAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Zone> findAll() {
        return jdbc.sql("SELECT id, name, status FROM zones ORDER BY name, id")
                .query(ZONE_MAPPER)
                .list();
    }

    @Override
    public Optional<Zone> findById(UUID id) {
        return jdbc.sql("SELECT id, name, status FROM zones WHERE id = :id")
                .param("id", id)
                .query(ZONE_MAPPER)
                .optional();
    }

    @Override
    public boolean existsById(UUID id) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM zones WHERE id = :id)")
                .param("id", id)
                .query(Boolean.class)
                .single();
    }

    @Override
    public Optional<Zone> findByIdForUpdate(UUID id) {
        return jdbc.sql("SELECT id, name, status FROM zones WHERE id = :id FOR UPDATE")
                .param("id", id)
                .query(ZONE_MAPPER)
                .optional();
    }

    @Override
    public void insert(Zone zone) {
        jdbc.sql("INSERT INTO zones (id, name, status) VALUES (:id, :name, :status)")
                .param("id", zone.id())
                .param("name", zone.name())
                .param("status", zone.status().name())
                .update();
    }

    @Override
    public void update(Zone zone) {
        jdbc.sql("UPDATE zones SET name = :name, status = :status WHERE id = :id")
                .param("id", zone.id())
                .param("name", zone.name())
                .param("status", zone.status().name())
                .update();
    }

    @Override
    public void appendAuditEvent(String eventType, UUID actorId, Zone before, Zone after) {
        jdbc.sql("""
                INSERT INTO audit_events (event_type, actor_user_id, subject_zone_id, details)
                VALUES (:eventType, :actorId, :zoneId,
                        jsonb_build_object(
                            'previousName', CAST(:previousName AS text),
                            'name', CAST(:name AS text),
                            'previousStatus', CAST(:previousStatus AS text),
                            'status', CAST(:status AS text)
                        ))
                """)
                .param("eventType", eventType)
                .param("actorId", actorId)
                .param("zoneId", after.id())
                .param("previousName", before == null ? null : before.name(), Types.VARCHAR)
                .param("name", after.name())
                .param("previousStatus", before == null ? null : before.status().name(), Types.VARCHAR)
                .param("status", after.status().name())
                .update();
    }
}
