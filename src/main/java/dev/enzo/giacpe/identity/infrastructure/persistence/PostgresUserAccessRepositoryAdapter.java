package dev.enzo.giacpe.identity.infrastructure.persistence;

import dev.enzo.giacpe.identity.application.port.UserAccessRepository;
import dev.enzo.giacpe.identity.domain.model.User;
import dev.enzo.giacpe.identity.domain.model.UserRole;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class PostgresUserAccessRepositoryAdapter implements UserAccessRepository {

    private static final long USER_ACCESS_LOCK = 0x4749414350450001L;
    private final JdbcClient jdbc;

    public PostgresUserAccessRepositoryAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void lockAccessChanges() {
        jdbc.sql("SELECT pg_advisory_xact_lock(:key)")
                .param("key", USER_ACCESS_LOCK)
                .query((row, index) -> true)
                .single();
    }

    @Override
    public boolean hasAnotherActiveGlobalAdmin(UUID userId) {
        return jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1
                    FROM users
                    WHERE id <> :userId
                      AND role = 'GLOBAL_ADMIN'
                      AND activation_status = 'ACTIVATED'
                      AND enabled
                )
                """)
                .param("userId", userId)
                .query(Boolean.class)
                .single();
    }

    @Override
    public List<FieldOfficerOption> findActiveFieldOfficers() {
        return jdbc.sql("""
                SELECT id, name, primary_zone_id
                FROM users
                WHERE role = 'FIELD_OFFICER' AND activation_status = 'ACTIVATED' AND enabled
                ORDER BY name, id
                """)
                .query((row, index) -> new FieldOfficerOption(row.getObject("id", UUID.class),
                        row.getString("name"), row.getObject("primary_zone_id", UUID.class)))
                .list();
    }

    @Override
    public Optional<PrimaryZone> findPrimaryZone(UUID userId) {
        return jdbc.sql("SELECT role, primary_zone_id, activation_status, enabled FROM users WHERE id = :id")
                .param("id", userId)
                .query((row, index) -> new PrimaryZone(UserRole.valueOf(row.getString("role")),
                        row.getObject("primary_zone_id", UUID.class),
                        row.getBoolean("enabled") && "ACTIVATED".equals(row.getString("activation_status"))))
                .optional();
    }

    @Override
    public void changePrimaryZone(UUID actorId, UUID userId, UUID previousZoneId, UUID zoneId) {
        if (Objects.equals(previousZoneId, zoneId)) {
            return;
        }

        jdbc.sql("UPDATE users SET primary_zone_id = :zoneId WHERE id = :userId")
                .param("userId", userId)
                .param("zoneId", zoneId, Types.OTHER)
                .update();

        jdbc.sql("""
                INSERT INTO audit_events (event_type, actor_user_id, subject_user_id, details)
                VALUES ('USER_PRIMARY_ZONE_CHANGED', :actorId, :userId,
                        jsonb_build_object(
                            'previousZoneId', CAST(:previousZoneId AS uuid),
                            'zoneId', CAST(:zoneId AS uuid)
                        ))
                """)
                .param("actorId", actorId)
                .param("userId", userId)
                .param("previousZoneId", previousZoneId, Types.OTHER)
                .param("zoneId", zoneId, Types.OTHER)
                .update();
    }

    @Override
    public void appendAuditEvent(String eventType, UUID actorId, User before, User requested) {
        jdbc.sql("""
                INSERT INTO audit_events (event_type, actor_user_id, subject_user_id, details)
                VALUES (:eventType, :actorId, :subjectId,
                        jsonb_build_object(
                            'previousRole', CAST(:previousRole AS text),
                            'requestedRole', CAST(:requestedRole AS text),
                            'previousEnabled', CAST(:previousEnabled AS boolean),
                            'requestedEnabled', CAST(:requestedEnabled AS boolean)
                        ))
                """)
                .param("eventType", eventType)
                .param("actorId", actorId)
                .param("subjectId", before.getUserId())
                .param("previousRole", before.getUserRole().name())
                .param("requestedRole", requested.getUserRole().name())
                .param("previousEnabled", before.isEnabled())
                .param("requestedEnabled", requested.isEnabled())
                .update();
    }
}
