package dev.enzo.giacpe.alert.incident.infrastructure.persistence;

import dev.enzo.giacpe.alert.domain.model.Alert;
import dev.enzo.giacpe.alert.incident.domain.model.Incident;
import org.springframework.jdbc.core.RowMapper;

import java.util.UUID;

public final class PostgresIncidentRowMapper {

    private PostgresIncidentRowMapper() {}

    public static final RowMapper<Incident> INCIDENT = (rs, rowNum) -> new Incident(
            rs.getObject("id", UUID.class),
            rs.getObject("alert_id", UUID.class),
            rs.getObject("camera_id", UUID.class),
            rs.getObject("zone_id", UUID.class),
            Alert.Priority.valueOf(rs.getString("max_priority")),
            Incident.Status.valueOf(rs.getString("status")),
            rs.getObject("responsible_officer_id", UUID.class));
}
