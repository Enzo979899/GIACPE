package dev.enzo.giacpe.alert.infrastructure.web.ingestion;

import dev.enzo.giacpe.TestcontainersConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class DetectionIngestionIntegrationTest {

    private static final UUID CAMERA = UUID.randomUUID();
    private static final UUID OTHER_CAMERA = UUID.randomUUID();
    private static final String TOKEN = "A".repeat(43);
    private static final String OTHER_TOKEN = "B".repeat(43);
    private static final String DETECTED_AT = "2026-12-10T09:30:12.123456Z";

    @Autowired private MockMvc mvc;
    @Autowired private JdbcClient jdbc;

    private final UUID zone = UUID.randomUUID();
    private final UUID event = UUID.randomUUID();
    private final UUID situation = UUID.randomUUID();

    @DynamicPropertySource
    static void credentials(DynamicPropertyRegistry registry) {
        String prefix = "giacpe.detection-ingestion.camera-token-hashes.";
        registry.add(prefix + CAMERA, () -> hash(TOKEN));
        registry.add(prefix + OTHER_CAMERA, () -> hash(OTHER_TOKEN));
    }

    @BeforeEach
    void configureCamera() {
        jdbc.sql("INSERT INTO zones (id, name, status) VALUES (:id, 'Detection test zone', 'ACTIVE')")
                .param("id", zone).update();
        jdbc.sql("""
                INSERT INTO cameras (id, technical_reference, status, zone_id)
                VALUES (:id, 'detection-test-camera', 'ACTIVE', :zone)
                """).param("id", CAMERA).param("zone", zone).update();
    }

    @AfterEach
    void cleanUp() {
        jdbc.sql("DELETE FROM alert_history WHERE alert_id IN (SELECT id FROM alerts WHERE camera_id = :camera)")
                .param("camera", CAMERA).update();
        jdbc.sql("DELETE FROM detection_events WHERE camera_id = :camera").param("camera", CAMERA).update();
        jdbc.sql("DELETE FROM alerts WHERE camera_id = :camera").param("camera", CAMERA).update();
        jdbc.sql("DELETE FROM cameras WHERE id = :camera").param("camera", CAMERA).update();
        jdbc.sql("DELETE FROM zones WHERE id = :zone").param("zone", zone).update();
    }

    @Test
    void createsPendingAlertAndReturnsOriginalReceiptOnReplayAfterCameraDeactivation() throws Exception {
        String start = body(event, "INICIO", 1, CAMERA, zone);
        String original = send(start, TOKEN)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.eventId").value(event.toString()))
                .andExpect(jsonPath("$.situationId").value(situation.toString()))
                .andExpect(jsonPath("$.sequence").value(1))
                .andExpect(jsonPath("$.detectedAt").value(DETECTED_AT))
                .andExpect(jsonPath("$.receivedAt").isString())
                .andReturn().getResponse().getContentAsString();

        jdbc.sql("UPDATE cameras SET status = 'INACTIVE' WHERE id = :camera").param("camera", CAMERA).update();
        send(start, TOKEN).andExpect(status().isOk()).andExpect(content().json(original));

        jdbc.sql("""
                SELECT a.status, a.camera_id, a.zone_id, a.detection_type, a.max_priority, a.evidence_available,
                       a.detected_at, e.received_at, h.occurred_at, e.alert_id
                FROM detection_events e JOIN alerts a ON a.id = e.alert_id
                JOIN alert_history h ON h.alert_id = a.id
                WHERE e.event_id = :event
                """).param("event", event).query((row, number) -> {
            assertEquals("PENDING", row.getString("status"));
            assertEquals(CAMERA, row.getObject("camera_id", UUID.class));
            assertEquals(zone, row.getObject("zone_id", UUID.class));
            assertEquals("SMOKE", row.getString("detection_type"));
            assertEquals("HIGH", row.getString("max_priority"));
            assertFalse(row.getBoolean("evidence_available"));
            assertEquals(OffsetDateTime.parse(DETECTED_AT), row.getObject("detected_at", OffsetDateTime.class));
            assertEquals(row.getObject("received_at", OffsetDateTime.class),
                    row.getObject("occurred_at", OffsetDateTime.class));
            return row.getObject("alert_id", UUID.class);
        }).single();
        assertCounts(1);
    }

    @Test
    void rejectsOutOfOrderEventsAndDoesNotAdvanceSequenceForUnprocessedKinds() throws Exception {
        String ahead = body(UUID.randomUUID(), "FIN_SEGUIMIENTO", 3, CAMERA, zone);
        send(ahead, TOKEN).andExpect(status().isConflict()).andExpect(jsonPath("$.expectedSequence").value(1));
        send(body(event, "INICIO", 2, CAMERA, zone), TOKEN)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.expectedSequence").value(1));
        assertCounts(0);

        send(body(event, "INICIO", 1, CAMERA, zone), TOKEN).andExpect(status().isCreated());
        send(ahead, TOKEN).andExpect(status().isConflict()).andExpect(jsonPath("$.expectedSequence").value(2));
        for (String kind : Set.of("ACTUALIZACION", "FIN_SEGUIMIENTO")) {
            send(body(UUID.randomUUID(), kind, 2, CAMERA, zone), TOKEN).andExpect(status().is(422));
        }
        send(ahead, TOKEN).andExpect(status().isConflict()).andExpect(jsonPath("$.expectedSequence").value(2));
        send(body(UUID.randomUUID(), "INICIO", 1, CAMERA, zone), TOKEN)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.expectedSequence").value(2));
        assertCounts(1);
    }

    @Test
    void rejectsEventIdReuseWithDifferentContentOrSituation() throws Exception {
        String start = body(event, "INICIO", 1, CAMERA, zone);
        send(start, TOKEN).andExpect(status().isCreated());
        send(start.replace("SMOKE", "FIRE"), TOKEN).andExpect(status().isConflict());
        send(start.replace(situation.toString(), UUID.randomUUID().toString()), TOKEN)
                .andExpect(status().isConflict());
        assertCounts(1);
    }

    @Test
    void rejectsInvalidInputAndUnauthorizedOrInactiveOrigins() throws Exception {
        String start = body(event, "INICIO", 1, CAMERA, zone);
        mvc.perform(post(DetectionIngestionController.PATH).contentType(APPLICATION_JSON).content(start))
                .andExpect(status().isUnauthorized());
        send(start, "C".repeat(43)).andExpect(status().isUnauthorized());
        send(start, OTHER_TOKEN).andExpect(status().isForbidden());
        send(body(event, "INICIO", 1, OTHER_CAMERA, zone), OTHER_TOKEN).andExpect(status().isNotFound());
        send(body(event, "INICIO", 1, CAMERA, UUID.randomUUID()), TOKEN).andExpect(status().isBadRequest());
        send(start.replace("\"sequence\":1", "\"sequence\":1.5"), TOKEN).andExpect(status().isBadRequest());
        send(start.replace(DETECTED_AT, "2026-12-10T09:30:12.1234567Z"), TOKEN).andExpect(status().isBadRequest());
        send(start.replace("\"HIGH\"", "2"), TOKEN).andExpect(status().isBadRequest());
        send(start.replace("\"INICIO\"", "0"), TOKEN).andExpect(status().isBadRequest());
        send(start.replace("\"SMOKE\"", "5"), TOKEN).andExpect(status().isBadRequest());
        send(start.replace("SMOKE", "   "), TOKEN).andExpect(status().isBadRequest());
        jdbc.sql("UPDATE cameras SET status = 'INACTIVE' WHERE id = :camera").param("camera", CAMERA).update();
        send(start, TOKEN).andExpect(status().isForbidden());
        assertCounts(0);
    }

    @Test
    void concurrentReplayCreatesOneAlertAndOneHistoryEntry() throws Exception {
        String start = body(event, "INICIO", 1, CAMERA, zone);
        var responses = sendConcurrently(start, start);
        assertEquals(Set.of(200, 201), Set.of(responses.first().getResponse().getStatus(),
                responses.second().getResponse().getStatus()));
        assertEquals(responses.first().getResponse().getContentAsString(),
                responses.second().getResponse().getContentAsString());
        assertCounts(1);
    }

    @Test
    void concurrentStartsWithDifferentIdsCannotCreateTwoAlertsForTheSameSituation() throws Exception {
        var responses = sendConcurrently(body(event, "INICIO", 1, CAMERA, zone),
                body(UUID.randomUUID(), "INICIO", 1, CAMERA, zone));
        assertEquals(Set.of(201, 409), Set.of(responses.first().getResponse().getStatus(),
                responses.second().getResponse().getStatus()));
        assertCounts(1);
    }

    private ConcurrentResponses sendConcurrently(String first, String second) throws Exception {
        var barrier = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return send(first, TOKEN).andReturn();
            });
            var b = executor.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return send(second, TOKEN).andReturn();
            });
            return new ConcurrentResponses(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
        }
    }

    private record ConcurrentResponses(MvcResult first, MvcResult second) {}

    private ResultActions send(String body, String token) throws Exception {
        return mvc.perform(post(DetectionIngestionController.PATH).contentType(APPLICATION_JSON)
                .header(AUTHORIZATION, "Bearer " + token).content(body));
    }

    private String body(UUID eventId, String kind, long sequence, UUID cameraId, UUID zoneId) {
        return """
                {"eventId":"%s","situationId":"%s","kind":"%s","sequence":%d,"cameraId":"%s",
                 "zoneId":"%s","detectionType":"SMOKE","priority":"HIGH","detectedAt":"%s"}
                """.formatted(eventId, situation, kind, sequence, cameraId, zoneId, DETECTED_AT);
    }

    private void assertCounts(long expected) {
        assertEquals(expected, jdbc.sql("SELECT count(*) FROM alerts WHERE camera_id = :camera")
                .param("camera", CAMERA).query(Long.class).single());
        assertEquals(expected, jdbc.sql("SELECT count(*) FROM detection_events WHERE camera_id = :camera")
                .param("camera", CAMERA).query(Long.class).single());
        assertEquals(expected, jdbc.sql("""
                SELECT count(*) FROM alert_history h JOIN alerts a ON a.id = h.alert_id WHERE a.camera_id = :camera
                """).param("camera", CAMERA).query(Long.class).single());
    }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
