package dev.enzo.giacpe.alert.evidence.infrastructure.persistence;

import dev.enzo.giacpe.alert.evidence.application.port.EvidenceMediaStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;

@Component
@ConditionalOnProperty(prefix = "giacpe.object-storage", name = "enabled", havingValue = "false")
class PostgresEvidenceMediaStore implements EvidenceMediaStore {

    private static final Logger LOG = LoggerFactory.getLogger(PostgresEvidenceMediaStore.class);

    private final JdbcClient jdbc;
    private final JdbcTemplate template;

    PostgresEvidenceMediaStore(JdbcClient jdbc, JdbcTemplate template) {
        this.jdbc = jdbc;
        this.template = template;
    }

    @Override
    public Optional<String> store(UUID evidenceId, UUID eventId, String mediaType, byte[] bytes) {
        return template.execute((ConnectionCallback<Optional<String>>) connection -> {
            var savepoint = connection.setSavepoint();
            try (var insert = connection.prepareStatement("""
                    INSERT INTO evidence_media.assets (id, event_id, content) VALUES (?, ?, ?)
                    """)) {
                insert.setObject(1, evidenceId);
                insert.setObject(2, eventId);
                insert.setBytes(3, bytes);
                insert.executeUpdate();
            } catch (SQLException failure) {
                connection.rollback(savepoint);
                connection.releaseSavepoint(savepoint);
                LOG.warn("Unable to store media for event {} (SQL state {})", eventId,
                        failure.getSQLState());
                return Optional.empty();
            }
            connection.releaseSavepoint(savepoint);
            return Optional.of("evidence/" + evidenceId);
        });
    }

    @Override
    public void delete(UUID evidenceId, String storageKey) {
        jdbc.sql("DELETE FROM evidence_media.assets WHERE id = :id").param("id", evidenceId).update();
    }

    @Override
    public Optional<byte[]> read(UUID evidenceId, String storageKey) {
        return jdbc.sql("SELECT content FROM evidence_media.assets WHERE id = :id")
                .param("id", evidenceId).query((row, number) -> row.getBytes("content")).optional();
    }
}
