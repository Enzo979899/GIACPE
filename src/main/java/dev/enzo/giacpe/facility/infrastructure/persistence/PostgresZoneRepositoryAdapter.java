package dev.enzo.giacpe.facility.infrastructure.persistence;

import dev.enzo.giacpe.facility.application.port.ZoneRepository;
import dev.enzo.giacpe.facility.domain.model.Zone;
import dev.enzo.giacpe.facility.domain.model.ZoneStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class PostgresZoneRepositoryAdapter implements ZoneRepository {

    private static final RowMapper<Zone> ZONE_MAPPER = (row, index) -> new Zone(
            row.getObject("id", UUID.class), row.getString("name"), ZoneStatus.valueOf(row.getString("status")));

    private final JdbcClient jdbc;

    public PostgresZoneRepositoryAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Zone> findByIdForUpdate(UUID id) {
        return jdbc.sql("SELECT id, name, status FROM zones WHERE id = :id FOR UPDATE")
                .param("id", id)
                .query(ZONE_MAPPER)
                .optional();
    }
}
