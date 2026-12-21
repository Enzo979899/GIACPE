package dev.enzo.giacpe.alert.detection.infrastructure.web;

import dev.enzo.giacpe.TestcontainersConfiguration;
import dev.enzo.giacpe.alert.detection.communication.application.port.DetectionCommunication;
import dev.enzo.giacpe.alert.casehistory.application.port.CaseHistoryQuery;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import jakarta.servlet.ServletException;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"giacpe.detection-communication.enabled=true", "giacpe.detection-communication.timeout=5m",
        "giacpe.detection-communication.check-interval=1h"})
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
    @Autowired private PasswordEncoder passwords;
    @Autowired private DetectionCommunication communication;
    @Autowired private CaseHistoryQuery history;
    @Autowired private PlatformTransactionManager transactions;

    private final UUID zone = UUID.randomUUID();
    private final UUID event = UUID.randomUUID();
    private final UUID situation = UUID.randomUUID();
    private final List<UUID> recipients = new ArrayList<>();

    @Test
    void unassociatedEvidenceIsPersistedIdempotentlyForAuthorizedCamera() throws Exception {
        UUID jobId = UUID.randomUUID();
        UUID evidenceId = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO video_analysis.jobs (id, video_id, camera_id, file_name, media_type, size_bytes,
                    content, download_token_hash, status)
                VALUES (:id, :video, :camera, 'sample.mp4', 'video/mp4', 1, :content, :token, 'RUNNING')
                """).param("id", jobId).param("video", UUID.randomUUID()).param("camera", CAMERA)
                .param("content", new byte[]{1}).param("token", new byte[]{1}).update();
        String path = "/api/detection-events/jobs/" + jobId + "/unassociated-evidence/" + evidenceId;
        String body = """
                {"kind":"INITIAL_CAPTURE","mediaType":"image/jpeg","source":"model-a",
                 "observation":{"detectionType":"GUN","second":1.25,"box":[1,2,3,4]},"contentBase64":"aW1hZ2U="}
                """;
        try {
            mvc.perform(put(path).contentType(APPLICATION_JSON).content(body)).andExpect(status().isUnauthorized());
            mvc.perform(put(path).header(AUTHORIZATION, "Bearer " + OTHER_TOKEN)
                            .contentType(APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
            for (int attempt = 0; attempt < 2; attempt++) {
                mvc.perform(put(path).header(AUTHORIZATION, "Bearer " + TOKEN)
                                .contentType(APPLICATION_JSON).content(body)).andExpect(status().isNoContent());
            }
            mvc.perform(put(path).header(AUTHORIZATION, "Bearer " + TOKEN)
                            .contentType(APPLICATION_JSON).content(body.replace("aW1hZ2U=", "ZGlmZmVyZW50")))
                    .andExpect(status().isConflict());
            byte[] stored = jdbc.sql("SELECT content FROM evidence_media.unassociated_video_evidence WHERE id=:id")
                    .param("id", evidenceId).query(byte[].class).single();
            org.junit.jupiter.api.Assertions.assertArrayEquals("image".getBytes(StandardCharsets.UTF_8), stored);
            assertEquals("model-a", jdbc.sql("SELECT source FROM evidence_media.unassociated_video_evidence WHERE id=:id")
                    .param("id", evidenceId).query(String.class).single());
            var manager = login(recipient("MANAGER", true));
            var admin = login(recipient("GLOBAL_ADMIN", true));
            var officer = login(recipient("FIELD_OFFICER", true));
            String listPath = "/api/video-analysis/jobs/" + jobId + "/unassociated-evidence";
            mvc.perform(get(listPath)).andExpect(status().isUnauthorized());
            mvc.perform(get(listPath).session(officer)).andExpect(status().isForbidden());
            mvc.perform(get(listPath).session(manager)).andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].id").value(evidenceId.toString()))
                    .andExpect(jsonPath("$[0].source").value("model-a"));
            mvc.perform(get(listPath + "/" + evidenceId + "/content").session(admin))
                    .andExpect(status().isOk()).andExpect(header().string("X-Content-Type-Options", "nosniff"))
                    .andExpect(content().bytes("image".getBytes(StandardCharsets.UTF_8)));
        } finally {
            jdbc.sql("DELETE FROM evidence_media.unassociated_video_evidence WHERE id=:id").param("id", evidenceId).update();
            jdbc.sql("DELETE FROM video_analysis.jobs WHERE id=:id").param("id", jobId).update();
        }
    }

    @Test
    void recoveryRotatesJobTokenForMatchingCameraAndDoesNotReopenCompletedJob() throws Exception {
        UUID jobId = UUID.randomUUID();
        byte[] oldHash = HexFormat.of().parseHex(hash("old-video-token"));
        jdbc.sql("""
                INSERT INTO video_analysis.jobs (id, video_id, camera_id, file_name, media_type, size_bytes,
                    content, download_token_hash, status)
                VALUES (:id, :video, :camera, 'sample.mp4', 'video/mp4', 1, :content, :token, 'RUNNING')
                """).param("id", jobId).param("video", UUID.randomUUID()).param("camera", CAMERA)
                .param("content", new byte[]{1}).param("token", oldHash).update();
        String path = "/api/detection-events/jobs/" + jobId + "/recovery";
        try {
            mvc.perform(post(path)).andExpect(status().isUnauthorized());
            mvc.perform(post(path).header(AUTHORIZATION, "Bearer " + OTHER_TOKEN))
                    .andExpect(status().isForbidden());
            var response = mvc.perform(post(path).header(AUTHORIZATION, "Bearer " + TOKEN))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("READY")).andReturn();
            String fresh = new tools.jackson.databind.json.JsonMapper().readTree(response.getResponse().getContentAsString())
                    .get("videoToken").asText();
            assertEquals(64, fresh.length());
            byte[] stored = jdbc.sql("SELECT download_token_hash FROM video_analysis.jobs WHERE id=:id")
                    .param("id", jobId).query(byte[].class).single();
            assertFalse(java.util.Arrays.equals(oldHash, stored));
            assertTrue(java.util.Arrays.equals(HexFormat.of().parseHex(hash(fresh)), stored));
            mvc.perform(post("/api/detection-events/jobs/" + jobId + "/completion")
                    .header(AUTHORIZATION, "Bearer " + TOKEN).contentType(APPLICATION_JSON).content("{}"))
                    .andExpect(status().isForbidden());
            jdbc.sql("UPDATE video_analysis.jobs SET status='SUCCEEDED', result='{}'::jsonb WHERE id=:id")
                    .param("id", jobId).update();
            mvc.perform(post(path).header(AUTHORIZATION, "Bearer " + TOKEN))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("TERMINAL"));
        } finally {
            jdbc.sql("DELETE FROM video_analysis.jobs WHERE id = :id").param("id", jobId).update();
        }
    }

    @Test
    void deliveryCompletionRequiresMatchingCameraAndIsIdempotent() throws Exception {
        UUID jobId = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO video_analysis.jobs (id, video_id, camera_id, file_name, media_type, size_bytes,
                    content, download_token_hash, status)
                VALUES (:id, :video, :camera, 'sample.mp4', 'video/mp4', 1, :content, :token, 'RUNNING')
                """).param("id", jobId).param("video", UUID.randomUUID()).param("camera", CAMERA)
                .param("content", new byte[]{1}).param("token", new byte[]{1}).update();
        String path = "/api/detection-events/jobs/" + jobId + "/completion";
        try {
            mvc.perform(post(path).contentType(APPLICATION_JSON).content("{}"))
                    .andExpect(status().isUnauthorized());
            mvc.perform(post(path).header(AUTHORIZATION, "Bearer " + OTHER_TOKEN)
                            .contentType(APPLICATION_JSON).content("{}"))
                    .andExpect(status().isForbidden());
            for (int attempt = 0; attempt < 2; attempt++) {
                mvc.perform(post(path).header(AUTHORIZATION, "Bearer " + TOKEN)
                                .contentType(APPLICATION_JSON).content("{\"status\":\"ALERT_SENT\"}"))
                        .andExpect(status().isNoContent());
            }
            mvc.perform(post(path).header(AUTHORIZATION, "Bearer " + TOKEN)
                            .contentType(APPLICATION_JSON).content("{\"status\":\"different\"}"))
                    .andExpect(status().isForbidden());
        } finally {
            jdbc.sql("DELETE FROM video_analysis.jobs WHERE id = :id").param("id", jobId).update();
        }
    }

    @DynamicPropertySource
    static void credentials(DynamicPropertyRegistry registry) {
        String prefix = "giacpe.detection-ingestion.camera-token-hashes.";
        registry.add(prefix + CAMERA, () -> hash(TOKEN));
        registry.add(prefix + OTHER_CAMERA, () -> hash(OTHER_TOKEN));
    }

    @BeforeEach
    void configureCamera() {
        jdbc.sql("""
                INSERT INTO cameras (id, technical_reference, status)
                VALUES (:id, 'detection-test-camera', 'ACTIVE')
                """).param("id", CAMERA).update();
    }

    @AfterEach
    void cleanUp() {
        jdbc.sql("DELETE FROM resolution_requests WHERE incident_id IN (SELECT id FROM incidents WHERE camera_id = :camera)")
                .param("camera", CAMERA).update();
        for (UUID recipient : recipients) {
            jdbc.sql("DELETE FROM audit_events WHERE actor_user_id = :id").param("id", recipient).update();
            jdbc.sql("DELETE FROM users WHERE id = :id").param("id", recipient).update();
        }
        jdbc.sql("DELETE FROM alert_history WHERE alert_id IN (SELECT id FROM alerts WHERE camera_id = :camera)")
                .param("camera", CAMERA).update();
        jdbc.sql("DELETE FROM detection_events WHERE camera_id = :camera").param("camera", CAMERA).update();
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            jdbc.sql("DELETE FROM incidents WHERE camera_id = :camera").param("camera", CAMERA).update();
            jdbc.sql("DELETE FROM alerts WHERE camera_id = :camera").param("camera", CAMERA).update();
        });
        jdbc.sql("DELETE FROM detection_communication_outages WHERE camera_id = :camera")
                .param("camera", CAMERA).update();
        jdbc.sql("DELETE FROM cameras WHERE id = :camera").param("camera", CAMERA).update();
    }

    @Test
    void detectionTrackingAcceptsACameraWithoutAZone() throws Exception {
        String zoneField = "\"zoneId\":\"%s\",".formatted(zone);
        send(body(event, "INICIO", 1, CAMERA, zone).replace(zoneField, ""), TOKEN)
                .andExpect(status().isCreated());
        send(body(UUID.randomUUID(), "ACTUALIZACION", 2, CAMERA, zone).replace(zoneField, ""), TOKEN)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.alertId").value(alertId().toString()));
        send(end(3).replace(zoneField, ""), TOKEN).andExpect(status().isCreated());
        assertEquals(1, jdbc.sql("SELECT count(*) FROM alerts WHERE id = :id")
                .param("id", alertId()).query(Integer.class).single());
        MockHttpSession admin = login(recipient("GLOBAL_ADMIN", true));
        mvc.perform(post("/api/alerts/{id}/confirmation", alertId()).session(admin).with(csrf())
                        .contentType(APPLICATION_JSON).content("""
                                {"justification":"Verified on the plan"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.cameraId").value(CAMERA.toString()))
                .andExpect(jsonPath("$.zoneId").doesNotExist());
        mvc.perform(get("/api/map/markers").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.cameraId == '%s')].members[0].type", CAMERA)
                        .value(org.hamcrest.Matchers.hasItem("INCIDENT")));
    }

    @Test
    void automaticAiReportIsKeptOnAlertAndIncidentDetails() throws Exception {
        String report = "Qwen confirma una posible pistola.";
        String request = body(event, "INICIO", 1, CAMERA, zone)
                .replace("\"detectedAt\"", "\"aiReport\":\"" + report + "\",\"detectedAt\"");
        send(request, TOKEN).andExpect(status().isCreated());
        MockHttpSession admin = login(recipient("GLOBAL_ADMIN", true));

        mvc.perform(get("/api/alerts/{id}", alertId()).session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.alert.aiReport").value(report));
        mvc.perform(post("/api/alerts/{id}/confirmation", alertId()).session(admin).with(csrf())
                        .contentType(APPLICATION_JSON).content("{\"justification\":\"Validated with operator review\"}"))
                .andExpect(status().isCreated());
        UUID incident = jdbc.sql("SELECT id FROM incidents WHERE alert_id = :alert")
                .param("alert", alertId()).query(UUID.class).single();
        mvc.perform(get("/api/incidents/{id}", incident).session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aiReport").value(report));
    }

    @Test
    void simulatedVideoProducerUsesTheSameContractForTwoSituationsOfTheSameType() throws Exception {
        MockHttpSession admin = login(recipient("GLOBAL_ADMIN", true));
        mvc.perform(put("/api/cameras/{id}/video-source", CAMERA).session(admin).with(csrf())
                        .contentType(APPLICATION_JSON).content("""
                                {"videoReference":"recordings/smoke.mp4"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(CAMERA.toString()))
                .andExpect(jsonPath("$.zoneId").doesNotExist())
                .andExpect(jsonPath("$.videoReference").value("recordings/smoke.mp4"));

        send(body(event, "INICIO", 1, CAMERA, zone), TOKEN).andExpect(status().isCreated())
                .andExpect(jsonPath("$.detectedAt").value(DETECTED_AT))
                .andExpect(jsonPath("$.receivedAt").isString());
        UUID firstAlert = alertId();
        UUID secondSituation = UUID.randomUUID();
        UUID secondStart = UUID.randomUUID();
        send(body(secondStart, "INICIO", 1, CAMERA, zone).replace(situation.toString(), secondSituation.toString()),
                TOKEN).andExpect(status().isCreated())
                .andExpect(jsonPath("$.situationId").value(secondSituation.toString()))
                .andExpect(jsonPath("$.alertId").value(org.hamcrest.Matchers.not(firstAlert.toString())));

        for (long sequence : List.of(2L, 3L)) {
            send(body(UUID.randomUUID(), "ACTUALIZACION", sequence, CAMERA, zone), TOKEN)
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.alertId").value(firstAlert.toString()))
                    .andExpect(jsonPath("$.sequence").value(sequence));
        }
        send(end(2).replace(situation.toString(), secondSituation.toString()), TOKEN)
                .andExpect(status().isCreated());
        String finish = end(4);
        send(finish, TOKEN).andExpect(status().isCreated())
                .andExpect(jsonPath("$.alertId").value(firstAlert.toString()));
        send(finish, TOKEN).andExpect(status().isOk());
        assertCounts(2, 6, 6);
    }

    @Test
    void initialCaptureIsSharedByAlertAndIncidentAndProtectedByTheirPermissions() throws Exception {
        byte[] image = sampleCapture();
        String request = withInitialCapture(imageCapture(image));
        MockHttpSession admin = login(recipient("GLOBAL_ADMIN", true));
        UUID officerId = recipient("FIELD_OFFICER", true);
        MockHttpSession officer = login(officerId);

        send(request, OTHER_TOKEN).andExpect(status().isForbidden());
        send(request, TOKEN).andExpect(status().isCreated());
        send(request, TOKEN).andExpect(status().isOk());
        UUID alert = alertId();
        UUID evidence = jdbc.sql("SELECT id FROM detection_evidence WHERE event_id = :event")
                .param("event", event).query(UUID.class).single();

        String alertPath = "/api/alerts/" + alert + "/evidence";
        String suffix = "/" + evidence + "/content";
        mvc.perform(get(alertPath).session(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(evidence.toString()))
                .andExpect(jsonPath("$[0].type").value("INITIAL_CAPTURE"))
                .andExpect(jsonPath("$[0].cameraId").value(CAMERA.toString()))
                .andExpect(jsonPath("$[0].eventId").value(event.toString()))
                .andExpect(jsonPath("$[0].situationId").value(situation.toString()))
                .andExpect(jsonPath("$[0].capturedAt").value(DETECTED_AT))
                .andExpect(jsonPath("$[0].sizeBytes").value(image.length))
                .andExpect(jsonPath("$[0].contentUrl").value(alertPath + suffix));
        mvc.perform(get(alertPath + suffix).session(admin)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().contentType("image/png")).andExpect(content().bytes(image));
        mvc.perform(get(alertPath + suffix)).andExpect(status().isUnauthorized());
        mvc.perform(get(alertPath + suffix).session(officer)).andExpect(status().isForbidden());

        mvc.perform(post("/api/alerts/{id}/confirmation", alert)
                .session(admin).with(csrf()).contentType(APPLICATION_JSON).content("{}"))
                .andExpect(status().isCreated());
        UUID incident = jdbc.sql("SELECT id FROM incidents WHERE alert_id = :alert")
                .param("alert", alert).query(UUID.class).single();
        String incidentPath = "/api/incidents/" + incident + "/evidence";
        mvc.perform(get(incidentPath).session(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(evidence.toString()))
                .andExpect(jsonPath("$[0].contentUrl").value(incidentPath + suffix));
        mvc.perform(get(incidentPath + suffix).session(officer)).andExpect(status().isNotFound());
        try {
            jdbc.sql("UPDATE incidents SET responsible_officer_id = :officer WHERE id = :id")
                    .param("officer", officerId).param("id", incident).update();
            mvc.perform(get(incidentPath + suffix).session(officer)).andExpect(status().isOk())
                    .andExpect(content().bytes(image));
        } finally {
            jdbc.sql("UPDATE incidents SET responsible_officer_id = NULL WHERE id = :id")
                    .param("id", incident).update();
        }
        send(body(UUID.randomUUID(), "INICIO", 1, CAMERA, zone).replace(situation.toString(),
                UUID.randomUUID().toString()), TOKEN).andExpect(status().isCreated());
        UUID unrelatedAlert = jdbc.sql("SELECT id FROM alerts WHERE camera_id = :camera AND id <> :alert")
                .param("camera", CAMERA).param("alert", alert).query(UUID.class).single();
        mvc.perform(get("/api/alerts/{alert}/evidence" + suffix, unrelatedAlert).session(admin))
                .andExpect(status().isNotFound());
        assertEquals(1L, jdbc.sql("SELECT count(*) FROM evidence_media.assets WHERE event_id = :event")
                .param("event", event).query(Long.class).single());
    }

    @ParameterizedTest
    @ValueSource(strings = {"GENERATION_FAILED", "DELIVERY_FAILED", "INVALID_IMAGE", "NOT_PROVIDED"})
    void captureFailureKeepsTheAlertAndHasNoDownload(String failure) throws Exception {
        String request = switch (failure) {
            case "NOT_PROVIDED" -> body(event, "INICIO", 1, CAMERA, zone);
            case "INVALID_IMAGE" -> withInitialCapture(imageCapture(new byte[]{1, 2, 3}));
            default -> withInitialCapture("{\"failure\":\"%s\"}".formatted(failure));
        };
        send(request, TOKEN).andExpect(status().isCreated());
        send(withInitialCapture(imageCapture(sampleCapture())), TOKEN).andExpect(status().isOk());
        assertFailedCapture(failure);
    }

    @Test
    void mediaWriteFailureRollsBackToTheSavepointAndKeepsTheAlert() throws Exception {
        jdbc.sql("""
                ALTER TABLE evidence_media.assets ADD CONSTRAINT test_reject_capture
                CHECK (octet_length(content) = 0) NOT VALID
                """).update();
        try {
            send(withInitialCapture(imageCapture(sampleCapture())), TOKEN).andExpect(status().isCreated());
            assertFailedCapture("STORAGE_FAILED");
        } finally {
            jdbc.sql("ALTER TABLE evidence_media.assets DROP CONSTRAINT test_reject_capture").update();
        }
    }

    @Test
    void optionalUpdateCaptureSurvivesDiscardAndCanBeSuppressedByAnAdministrator() throws Exception {
        UUID adminId = recipient("GLOBAL_ADMIN", true);
        MockHttpSession admin = login(adminId);
        MockHttpSession manager = login(recipient("MANAGER", true));
        byte[] image = sampleCapture();
        UUID updateId = UUID.randomUUID();
        send(body(event, "INICIO", 1, CAMERA, zone), TOKEN).andExpect(status().isCreated());
        send(body(UUID.randomUUID(), "ACTUALIZACION", 2, CAMERA, zone), TOKEN).andExpect(status().isCreated());
        String update = body(updateId, "ACTUALIZACION", 3, CAMERA, zone)
                .replace("\"detectedAt\"", "\"updateCapture\":" + imageCapture(image) + ",\"detectedAt\"");
        send(update, TOKEN).andExpect(status().isCreated());
        send(update, TOKEN).andExpect(status().isOk());
        UUID alert = alertId();
        UUID capture = evidenceId(updateId, "UPDATE_CAPTURE");
        String path = "/api/alerts/" + alert + "/evidence";
        String capturePath = path + "/" + capture;
        mvc.perform(get(path).session(manager)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[1].type").value("UPDATE_CAPTURE"))
                .andExpect(jsonPath("$[1].eventId").value(updateId.toString()));
        mvc.perform(post("/api/alerts/{alert}/discard", alert).session(manager).with(csrf())
                        .contentType(APPLICATION_JSON).content("{}"))
                .andExpect(status().isNoContent());
        mvc.perform(get(capturePath + "/content").session(manager)).andExpect(status().isOk())
                .andExpect(content().bytes(image));

        suppress(capturePath, manager, "{\"reason\":\"Authorized disposal\"}").andExpect(status().isForbidden());
        suppress(capturePath, admin, "{}").andExpect(status().isBadRequest());
        suppress(capturePath, admin, "{\"reason\":\"Authorized disposal\"}").andExpect(status().isNoContent());
        suppress(capturePath, admin, "{\"reason\":\"Repeated request\"}").andExpect(status().isNoContent());
        mvc.perform(get(capturePath + "/content").session(manager)).andExpect(status().isNotFound());
        mvc.perform(get(path).session(manager)).andExpect(status().isOk())
                .andExpect(jsonPath("$[1].suppressedAt").isString())
                .andExpect(jsonPath("$[1].contentUrl").doesNotExist());
        deliver(updateId, "UPDATE_CAPTURE", "image/png", image, TOKEN).andExpect(status().isConflict());
        send(update, TOKEN).andExpect(status().isOk());

        assertEquals(0L, jdbc.sql("SELECT count(*) FROM evidence_media.assets WHERE id = :id")
                .param("id", capture).query(Long.class).single());
        var audit = history.findByAlert(alert).entries().stream()
                .filter(entry -> entry.type().equals("EVIDENCE_SUPPRESSED")).toList();
        assertEquals(1, audit.size());
        assertEquals(adminId, audit.getFirst().actorId());
        assertEquals(capture.toString(), audit.getFirst().details().get("evidenceId"));
        assertEquals(updateId.toString(), audit.getFirst().details().get("eventId"));
        assertEquals("Authorized disposal", audit.getFirst().details().get("reason"));
        assertEquals("DISCARDED", alertField("status"));
        mvc.perform(get("/api/alerts/{alert}", alert).session(admin))
                .andExpect(jsonPath("$.alert.evidenceAvailable").value(false));
        assertCounts(1, 3, 3);
    }

    @Test
    void selectedClipSurvivesArchivingUntilExplicitSuppression() throws Exception {
        byte[] clip;
        try (var fixture = getClass().getResourceAsStream("/evidence/selected-clip.mp4")) {
            clip = fixture.readAllBytes();
        }
        byte[] image = sampleCapture();
        MockHttpSession admin = login(recipient("GLOBAL_ADMIN", true));
        send(withInitialCapture(imageCapture(image)), TOKEN).andExpect(status().isCreated());
        deliver(event, "SELECTED_CLIP", "video/mp4", clip, OTHER_TOKEN).andExpect(status().isForbidden());
        deliver(event, "SELECTED_CLIP", "video/mp4", new byte[]{1, 2, 3}, TOKEN)
                .andExpect(status().isBadRequest());
        byte[] tooLong = clip.clone();
        var boxes = java.nio.ByteBuffer.wrap(tooLong);
        int movieHeader = new String(tooLong, StandardCharsets.ISO_8859_1).indexOf("mvhd") + 4;
        boxes.putInt(movieHeader + 16, boxes.getInt(movieHeader + 12) * 16);
        deliver(event, "SELECTED_CLIP", "video/mp4", tooLong, TOKEN).andExpect(status().isBadRequest());
        deliver(event, "SELECTED_CLIP", "video/mp4", new byte[ShortMp4.MAX_BYTES + 1], TOKEN)
                .andExpect(status().is(413));
        deliver(event, "SELECTED_CLIP", "video/mp4", truncateClipMedia(clip), TOKEN)
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/alerts/{alert}/evidence", alertId()).session(admin))
                .andExpect(jsonPath("$.length()").value(1));
        deliver(event, "SELECTED_CLIP", "video/mp4", clip, TOKEN).andExpect(status().isCreated());
        UUID clipId = evidenceId(event, "SELECTED_CLIP");
        deliver(event, "SELECTED_CLIP", "video/mp4", clip, TOKEN).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(clipId.toString()));

        UUID incident = openIncident();
        closeExceptionally(incident, admin);
        send(end(2), TOKEN).andExpect(status().isCreated());
        mvc.perform(post("/api/incidents/{id}/archive", incident).session(admin).with(csrf()))
                .andExpect(status().isNoContent());
        String path = "/api/incidents/" + incident + "/evidence";
        String contentPath = path + "/" + clipId + "/content";
        mvc.perform(get(path).session(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[1].type").value("SELECTED_CLIP"))
                .andExpect(jsonPath("$[1].eventId").value(event.toString()))
                .andExpect(jsonPath("$[1].contentUrl").value(contentPath));
        mvc.perform(get(contentPath).session(admin)).andExpect(status().isOk())
                .andExpect(content().contentType("video/mp4")).andExpect(content().bytes(clip));
        mvc.perform(get(contentPath).session(admin).header("Range", "bytes=0-15"))
                .andExpect(status().isPartialContent())
                .andExpect(header().string("Content-Range", "bytes 0-15/" + clip.length))
                .andExpect(content().bytes(java.util.Arrays.copyOf(clip, 16)));
        mvc.perform(get(contentPath)).andExpect(status().isUnauthorized());

        assertEquals(2L, jdbc.sql("SELECT count(*) FROM evidence_media.assets WHERE event_id = :event")
                .param("event", event).query(Long.class).single());
        suppress("/api/alerts/" + alertId() + "/evidence/" + clipId, admin, "{\"reason\":\"Dispose clip\"}")
                .andExpect(status().isNoContent());
        mvc.perform(get(contentPath).session(admin)).andExpect(status().isNotFound());
        mvc.perform(get("/api/alerts/{alert}", alertId()).session(admin))
                .andExpect(jsonPath("$.alert.evidenceAvailable").value(true));
        assertEquals("RESOLVED", incidentStatus(incident));
        assertCounts(1, 2, 2);
    }

    @Test
    void recoveredCaptureFillsTheOriginalSlotAfterAnInterruptionAndResolution() throws Exception {
        MockHttpSession admin = login(recipient("GLOBAL_ADMIN", true));
        byte[] image = sampleCapture();
        send(withInitialCapture("{\"failure\":\"DELIVERY_FAILED\"}"), TOKEN).andExpect(status().isCreated());
        UUID capture = evidenceId(event, "INITIAL_CAPTURE");
        UUID incident = openIncident();
        interruptTracking();
        closeExceptionally(incident, admin);
        heartbeat().andExpect(status().isNoContent());

        deliver(UUID.randomUUID(), "INITIAL_CAPTURE", "image/png", image, TOKEN).andExpect(status().isNotFound());
        deliver(event, "UPDATE_CAPTURE", "image/png", image, TOKEN).andExpect(status().isBadRequest());
        deliver(event, "INITIAL_CAPTURE", "image/png", image, TOKEN).andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(capture.toString()));
        deliver(event, "INITIAL_CAPTURE", "image/png", image, TOKEN).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(capture.toString()));

        var other = new BufferedImage(3, 3, BufferedImage.TYPE_INT_RGB);
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(other, "png", bytes);
        deliver(event, "INITIAL_CAPTURE", "image/png", bytes.toByteArray(), TOKEN).andExpect(status().isConflict());
        String path = "/api/incidents/" + incident + "/evidence";
        mvc.perform(get(path).session(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].failure").doesNotExist())
                .andExpect(jsonPath("$[0].eventId").value(event.toString()))
                .andExpect(jsonPath("$[0].capturedAt").value(DETECTED_AT));
        mvc.perform(get(path + "/" + capture + "/content").session(admin)).andExpect(status().isOk())
                .andExpect(content().bytes(image));
        assertEquals("CONFIRMED", alertField("status"));
        assertEquals("RESOLVED", incidentStatus(incident));
        assertEquals(0L, endRequestCount(incident));
        pendingEndRequests(TOKEN).andExpect(content().json("[]"));
        assertCounts(1);
    }

    private static byte[] truncateClipMedia(byte[] clip) {
        var original = java.nio.ByteBuffer.wrap(clip);
        int media = original.getInt(0);
        assertEquals(1, original.getInt(media));
        assertEquals("mdat", new String(clip, media + 4, 4, StandardCharsets.US_ASCII));
        int mediaEnd = media + Math.toIntExact(original.getLong(media + 8));
        int truncatedMediaSize = 17;
        return java.nio.ByteBuffer.allocate(media + truncatedMediaSize + clip.length - mediaEnd)
                .put(clip, 0, media + 8)
                .putLong(truncatedMediaSize)
                .put((byte) 0)
                .put(clip, mediaEnd, clip.length - mediaEnd)
                .array();
    }

    private UUID evidenceId(UUID eventId, String type) {
        return jdbc.sql("SELECT id FROM detection_evidence WHERE event_id = :event AND evidence_type = :type")
                .param("event", eventId).param("type", type).query(UUID.class).single();
    }

    private ResultActions suppress(String path, MockHttpSession session, String body) throws Exception {
        return mvc.perform(post(path + "/suppression").session(session).with(csrf())
                .contentType(APPLICATION_JSON).content(body));
    }

    private ResultActions deliver(UUID eventId, String type, String mediaType, byte[] bytes, String token)
            throws Exception {
        return mvc.perform(put(EvidenceDeliveryController.PATH, eventId, type).contentType(mediaType)
                .header(AUTHORIZATION, "Bearer " + token).content(bytes));
    }

    private void assertFailedCapture(String failure) throws Exception {
        MockHttpSession admin = login(recipient("GLOBAL_ADMIN", true));
        UUID alert = alertId();
        String path = "/api/alerts/" + alert + "/evidence";
        UUID evidence = jdbc.sql("SELECT id FROM detection_evidence WHERE event_id = :event")
                .param("event", event).query(UUID.class).single();
        mvc.perform(get(path).session(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].failure").value(failure))
                .andExpect(jsonPath("$[0].contentUrl").doesNotExist());
        mvc.perform(get(path + "/{evidence}/content", evidence).session(admin)).andExpect(status().isNotFound());
        mvc.perform(get("/api/alerts/{alert}", alert).session(admin))
                .andExpect(jsonPath("$.alert.status").value("PENDING"))
                .andExpect(jsonPath("$.alert.evidenceAvailable").value(false));
    }

    private String withInitialCapture(String capture) {
        return body(event, "INICIO", 1, CAMERA, zone)
                .replace("\"detectedAt\"", "\"initialCapture\":" + capture + ",\"detectedAt\"");
    }

    private static String imageCapture(byte[] image) {
        return "{\"mediaType\":\"image/png\",\"contentBase64\":\"%s\"}"
                .formatted(Base64.getEncoder().encodeToString(image));
    }

    private static byte[] sampleCapture() throws Exception {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", bytes);
        return bytes.toByteArray();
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
        send(start.replace(zone.toString(), UUID.randomUUID().toString()), TOKEN)
                .andExpect(status().isOk()).andExpect(content().json(original));

        jdbc.sql("""
                SELECT a.status, a.camera_id, a.detection_type, a.max_priority, a.evidence_available,
                       a.detected_at, e.received_at, h.occurred_at, e.alert_id
                FROM detection_events e JOIN alerts a ON a.id = e.alert_id
                JOIN alert_history h ON h.alert_id = a.id
                WHERE e.event_id = :event
                """).param("event", event).query((row, number) -> {
            assertEquals("PENDING", row.getString("status"));
            assertEquals(CAMERA, row.getObject("camera_id", UUID.class));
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

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void deactivationOnlyBlocksWhileTrackingIsActive(boolean interrupted) throws Exception {
        UUID admin = recipient("GLOBAL_ADMIN", true);
        MockHttpSession session = login(admin);
        String start = body(event, "INICIO", 1, CAMERA, zone);
        send(start, TOKEN).andExpect(status().isCreated());
        UUID incident = openIncident();

        UUID pendingSituation = UUID.randomUUID();
        send(body(UUID.randomUUID(), "INICIO", 1, CAMERA, zone)
                .replace(situation.toString(), pendingSituation.toString()), TOKEN).andExpect(status().isCreated());
        send(end(2).replace(situation.toString(), pendingSituation.toString()), TOKEN).andExpect(status().isCreated());

        deactivate(session).andExpect(status().isConflict())
                .andExpect(status().reason("The camera has active detection tracking"));
        assertEquals(0L, cameraDeactivationAudits());

        if (interrupted) {
            interruptTracking();
        } else {
            send(end(2), TOKEN).andExpect(status().isCreated());
        }
        deactivate(session).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("INACTIVE"));
        assertEquals(1L, cameraDeactivationAudits());
        send(start, TOKEN).andExpect(status().isOk());
        send(body(UUID.randomUUID(), "INICIO", 1, CAMERA, zone)
                .replace(situation.toString(), UUID.randomUUID().toString()), TOKEN)
                .andExpect(status().is(interrupted ? 409 : 403));

        assertEquals("IN_PROGRESS", incidentStatus(incident));
        assertEquals("CONFIRMED", alertField("status"));
        long events = interrupted ? 3 : 4;
        assertCounts(2, events, events);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void humanClosureRequestsTechnicalEndUntilProducerConfirms(boolean exceptional) throws Exception {
        UUID admin = recipient("GLOBAL_ADMIN", true);
        MockHttpSession session = login(admin);
        send(body(event, "INICIO", 1, CAMERA, zone), TOKEN).andExpect(status().isCreated());
        UUID incident = openIncident();

        pendingEndRequests(TOKEN).andExpect(content().json("[]"));
        if (exceptional) {
            closeExceptionally(incident, session);
        } else {
            UUID request = insertPendingResolutionRequest(incident, admin);
            mvc.perform(post("/api/incidents/{id}/resolution-requests/{request}/approval", incident, request)
                    .session(session).with(csrf())).andExpect(status().isNoContent());
        }

        assertEquals("RESOLVED", incidentStatus(incident));
        assertCounts(1);
        assertEquals(1L, endRequestCount(incident));
        deactivate(session).andExpect(status().isConflict());
        mvc.perform(get(DetectionTrackingController.END_REQUESTS_PATH)).andExpect(status().isUnauthorized());
        pendingEndRequests(OTHER_TOKEN).andExpect(content().json("[]"));
        String command = "[{\"situationId\":\"%s\"}]".formatted(situation);
        pendingEndRequests(TOKEN).andExpect(content().json(command));
        pendingEndRequests(TOKEN).andExpect(content().json(command));

        String end = end(2);
        send(end, TOKEN).andExpect(status().isCreated());
        send(end, TOKEN).andExpect(status().isOk());
        pendingEndRequests(TOKEN).andExpect(content().json("[]"));
        deactivate(session).andExpect(status().isOk());
        assertCounts(1, 2, 2);
        assertEquals("RESOLVED", incidentStatus(incident));
        assertEquals("CONFIRMED", alertField("status"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void failureToRequestTrackingEndRollsBackClosureAndAudit(boolean exceptional) throws Exception {
        UUID admin = recipient("GLOBAL_ADMIN", true);
        MockHttpSession session = login(admin);
        send(body(event, "INICIO", 1, CAMERA, zone), TOKEN).andExpect(status().isCreated());
        UUID incident = openIncident();
        UUID request = insertPendingResolutionRequest(incident, admin);
        var closure = exceptional
                ? post("/api/incidents/{id}/exceptional-closure", incident)
                        .contentType(APPLICATION_JSON).content("{\"reason\":\"Intervention completed\"}")
                : post("/api/incidents/{id}/resolution-requests/{request}/approval", incident, request);

        jdbc.sql("""
                ALTER TABLE detection_tracking_end_requests ADD CONSTRAINT test_reject_tracking_end
                CHECK (incident_id <> '%s'::uuid) NOT VALID
                """.formatted(incident)).update();
        try {
            var failure = assertThrows(ServletException.class,
                    () -> mvc.perform(closure.session(session).with(csrf())));
            var rejectedWrite = assertInstanceOf(DataIntegrityViolationException.class, failure.getCause());
            assertTrue(rejectedWrite.getMostSpecificCause().getMessage().contains("test_reject_tracking_end"));
        } finally {
            jdbc.sql("ALTER TABLE detection_tracking_end_requests DROP CONSTRAINT test_reject_tracking_end").update();
        }

        assertEquals("IN_PROGRESS", incidentStatus(incident));
        assertEquals("PENDING", jdbc.sql("SELECT status FROM resolution_requests WHERE id = :id")
                .param("id", request).query(String.class).single());
        assertEquals(0L, endRequestCount(incident));
        assertEquals(0L, jdbc.sql("SELECT count(*) FROM audit_events WHERE subject_incident_id = :id")
                .param("id", incident).query(Long.class).single());
    }

    private UUID insertPendingResolutionRequest(UUID incident, UUID actor) {
        UUID request = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO resolution_requests (id, incident_id, author_id, description, reason, submitted_at, status)
                VALUES (:id, :incident, :actor, 'Intervention completed', 'Resolved', now(), 'PENDING')
                """).param("id", request).param("incident", incident).param("actor", actor).update();
        return request;
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void exceptionalClosureSkipsTrackingThatIsAlreadyTerminal(boolean interrupted) throws Exception {
        MockHttpSession session = login(recipient("GLOBAL_ADMIN", true));
        send(body(event, "INICIO", 1, CAMERA, zone), TOKEN).andExpect(status().isCreated());
        UUID incident = openIncident();
        if (interrupted) {
            interruptTracking();
        } else {
            send(end(2), TOKEN).andExpect(status().isCreated());
        }

        closeExceptionally(incident, session);
        assertEquals(0L, endRequestCount(incident));
        pendingEndRequests(TOKEN).andExpect(content().json("[]"));
        assertEquals("RESOLVED", incidentStatus(incident));
        assertEquals("CONFIRMED", alertField("status"));
    }

    @Test
    void acceptsOnlyConsecutiveEventsAndAllowsRetryInOrder() throws Exception {
        String update = body(UUID.randomUUID(), "ACTUALIZACION", 2, CAMERA, zone);
        String end = end(3);
        send(end, TOKEN).andExpect(status().isConflict()).andExpect(jsonPath("$.expectedSequence").value(1));
        send(body(UUID.randomUUID(), "ACTUALIZACION", 1, CAMERA, zone), TOKEN).andExpect(status().isConflict());
        assertCounts(0);

        send(body(event, "INICIO", 1, CAMERA, zone), TOKEN).andExpect(status().isCreated());
        send(end, TOKEN).andExpect(status().isConflict()).andExpect(jsonPath("$.expectedSequence").value(2));
        send(body(UUID.randomUUID(), "INICIO", 2, CAMERA, zone), TOKEN).andExpect(status().isConflict());
        send(body(UUID.randomUUID(), "ACTUALIZACION", 2, OTHER_CAMERA, zone), OTHER_TOKEN)
                .andExpect(status().isForbidden());
        send(update, TOKEN).andExpect(status().isCreated());
        send(end, TOKEN).andExpect(status().isCreated());
        assertCounts(1, 3, 3);
    }

    @Test
    void calculatesPriorityFromTypeAndPropagatesOnlyIncreasesToExistingIncident() throws Exception {
        UUID manager = recipient("MANAGER", true);
        UUID admin = recipient("GLOBAL_ADMIN", true);
        UUID officer = recipient("FIELD_OFFICER", true);
        UUID inactiveManager = recipient("MANAGER", false);
        String start = body(event, "INICIO", 1, CAMERA, zone).replace("SMOKE", "MOTION");
        send(start, TOKEN).andExpect(status().isCreated());
        assertEquals("LOW", alertField("max_priority"));
        UUID incident = openIncident();

        String medium = body(UUID.randomUUID(), "ACTUALIZACION", 2, CAMERA, zone)
                .replace("SMOKE", "intrusion").replace(",\"priority\":\"HIGH\"", "");
        send(medium, TOKEN).andExpect(status().isCreated()).andExpect(jsonPath("$.alertId").value(alertId().toString()));
        assertEquals("MEDIUM", alertField("max_priority"));
        assertEquals("MEDIUM", incidentPriority(incident));

        String high = body(UUID.randomUUID(), "ACTUALIZACION", 3, CAMERA, zone).replace("HIGH", "LOW")
                .replace(DETECTED_AT, "2026-12-10T09:30:13Z");
        send(high, TOKEN).andExpect(status().isCreated());
        send(high, TOKEN).andExpect(status().isOk());
        assertEquals(List.of(false, false, false), jdbc.sql("""
                SELECT recovered FROM detection_events WHERE situation_id = :situation ORDER BY sequence
                """).param("situation", situation).query(Boolean.class).list());
        assertEquals("MEDIUM", jdbc.sql("""
                SELECT previous_max_priority FROM detection_events WHERE situation_id = :situation AND sequence = 3
                """).param("situation", situation).query(String.class).single());
        send(body(UUID.randomUUID(), "ACTUALIZACION", 4, CAMERA, zone).replace("SMOKE", "MOTION"), TOKEN)
                .andExpect(status().isCreated());
        send(end(5), TOKEN).andExpect(status().isCreated());
        send(medium, TOKEN).andExpect(status().isOk());
        assertEquals("HIGH", alertField("max_priority"));
        assertEquals("HIGH", incidentPriority(incident));
        assertEquals("CONFIRMED", alertField("status"));
        assertEquals("IN_PROGRESS", jdbc.sql("SELECT status FROM incidents WHERE id = :id")
                .param("id", incident).query(String.class).single());
        assertEquals(1L, jdbc.sql("SELECT count(*) FROM incidents WHERE alert_id = :alert")
                .param("alert", alertId()).query(Long.class).single());

        assertEquals(List.of("LOW", "MEDIUM", "HIGH", "LOW"), jdbc.sql("""
                SELECT official_priority FROM detection_events
                WHERE situation_id = :situation AND kind <> 'FIN_SEGUIMIENTO' ORDER BY sequence
                """).param("situation", situation).query(String.class).list());
        assertEquals(OffsetDateTime.parse("2026-12-10T09:30:13Z"), jdbc.sql("""
                SELECT detected_at FROM detection_events WHERE situation_id = :situation AND sequence = 3
                """).param("situation", situation).query(OffsetDateTime.class).single());
        var history = jdbc.sql("SELECT description FROM alert_history WHERE alert_id = :alert ORDER BY id")
                .param("alert", alertId()).query(String.class).list();
        assertTrue(history.get(1).contains("increased from LOW to MEDIUM"));
        assertTrue(history.get(2).contains("increased from MEDIUM to HIGH"));
        assertEquals("Detection updated: MOTION", history.get(3));
        assertCounts(1, 5, 5);
        var expected = List.of("ACTIVE_PRIORITY_INCREASED:INCIDENT:" + incident,
                "ACTIVE_PRIORITY_INCREASED:INCIDENT:" + incident, "ALERT_CREATED:ALERT:" + alertId());
        assertEquals(expected, notifications(manager));
        assertEquals(expected, notifications(admin));
        assertTrue(notifications(officer).isEmpty());
        assertTrue(notifications(inactiveManager).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void closedSituationsReceiveOnlyAnInformationalPriorityUpdate(boolean resolvedIncident) throws Exception {
        UUID manager = recipient("MANAGER", true);
        send(body(event, "INICIO", 1, CAMERA, zone).replace("SMOKE", "MOTION"), TOKEN)
                .andExpect(status().isCreated());
        UUID reference = alertId();
        String referenceType = "ALERT";
        if (resolvedIncident) {
            reference = openIncident();
            referenceType = "INCIDENT";
            jdbc.sql("UPDATE incidents SET status = 'RESOLVED' WHERE id = :id").param("id", reference).update();
        } else {
            jdbc.sql("UPDATE alerts SET status = 'DISCARDED' WHERE id = :id").param("id", reference).update();
        }
        String increase = body(UUID.randomUUID(), "ACTUALIZACION", 2, CAMERA, zone);
        send(increase, TOKEN).andExpect(status().isCreated());
        send(increase, TOKEN).andExpect(status().isOk());

        assertEquals(List.of("ALERT_CREATED:ALERT:" + alertId(),
                "HISTORICAL_PRIORITY_INCREASED:" + referenceType + ":" + reference), notifications(manager));
        if (resolvedIncident) {
            assertEquals("RESOLVED", jdbc.sql("SELECT status FROM incidents WHERE id = :id")
                    .param("id", reference).query(String.class).single());
        } else {
            assertEquals("DISCARDED", alertField("status"));
        }
    }

    @Test
    void heartbeatTimeoutRecordsIncompleteTrackingAndOnlyNotifiesCentralAndGlobalAdmin() throws Exception {
        UUID manager = recipient("MANAGER", true);
        UUID admin = recipient("GLOBAL_ADMIN", true);
        UUID officer = recipient("FIELD_OFFICER", true);
        mvc.perform(post(DetectionCommunicationController.HEARTBEAT_PATH))
                .andExpect(status().isUnauthorized());
        heartbeat().andExpect(status().isNoContent());
        send(body(event, "INICIO", 1, CAMERA, zone).replace("SMOKE", "MOTION"), TOKEN)
                .andExpect(status().isCreated());
        UUID incident = openIncident();
        UUID normallyEnded = UUID.randomUUID();
        send(body(UUID.randomUUID(), "INICIO", 1, CAMERA, zone)
                .replace(situation.toString(), normallyEnded.toString()), TOKEN).andExpect(status().isCreated());
        send(end(2).replace(situation.toString(), normallyEnded.toString()), TOKEN).andExpect(status().isCreated());
        communication.expire(CAMERA);
        assertTrue(history.findByAlert(alertId()).entries().stream()
                .noneMatch(entry -> entry.type().equals("PERDIDA_DE_COMUNICACION")));

        var cutoff = OffsetDateTime.now().minusSeconds(1).truncatedTo(ChronoUnit.MICROS);
        jdbc.sql("UPDATE detection_communication SET deadline = :deadline WHERE camera_id = :camera")
                .param("deadline", cutoff).param("camera", CAMERA).update();
        assertTrue(communication.expiredCameras().contains(CAMERA));
        communication.expire(CAMERA);
        communication.expire(CAMERA);

        var interruption = history.findByAlert(alertId()).entries().stream()
                .filter(entry -> entry.type().equals("PERDIDA_DE_COMUNICACION")).findFirst().orElseThrow();
        assertEquals(cutoff.toInstant(), interruption.occurredAt());
        assertEquals(false, interruption.details().get("causeKnown"));
        assertEquals(true, interruption.details().get("trackingIncomplete"));
        assertEquals(situation.toString(), interruption.details().get("situationId"));
        assertEquals("CONFIRMED", alertField("status"));
        assertEquals("LOW", incidentPriority(incident));
        assertEquals("IN_PROGRESS", jdbc.sql("SELECT status FROM incidents WHERE id = :id")
                .param("id", incident).query(String.class).single());

        String notice = "PERDIDA_DE_COMUNICACION:ALERT:" + alertId();
        assertEquals(List.of(notice), interruptions(manager));
        assertEquals(List.of(notice), interruptions(admin));
        assertTrue(interruptions(officer).isEmpty());
    }

    @Test
    void firstHeartbeatAfterDeadlineRecordsTheOutageEvenBeforeTheScheduledCheck() throws Exception {
        send(body(event, "INICIO", 1, CAMERA, zone), TOKEN).andExpect(status().isCreated());
        var cutoff = OffsetDateTime.now().minusSeconds(1).truncatedTo(ChronoUnit.MICROS);
        jdbc.sql("UPDATE detection_communication SET deadline = :deadline WHERE camera_id = :camera")
                .param("deadline", cutoff).param("camera", CAMERA).update();

        send(end(2), TOKEN).andExpect(status().isConflict());
        heartbeat().andExpect(status().isNoContent());
        communication.expire(CAMERA);

        assertEquals(List.of(cutoff.toInstant()), history.findByAlert(alertId()).entries().stream()
                .filter(entry -> entry.type().equals("PERDIDA_DE_COMUNICACION"))
                .map(entry -> entry.occurredAt()).toList());
        send(end(2), TOKEN).andExpect(status().isConflict());
        send(recovered(end(2)), TOKEN).andExpect(status().isCreated());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void restoresCommunicationAndRecoversOnlyValidHistoryWithoutReopening(boolean resolvedIncident) throws Exception {
        UUID manager = recipient("MANAGER", true);
        send(body(event, "INICIO", 1, CAMERA, zone).replace("SMOKE", "MOTION"), TOKEN)
                .andExpect(status().isCreated());
        UUID oldAlert = alertId();
        UUID incident = resolvedIncident ? openIncident() : null;
        if (resolvedIncident) {
            jdbc.sql("UPDATE incidents SET status = 'RESOLVED' WHERE id = :id").param("id", incident).update();
        } else {
            jdbc.sql("UPDATE alerts SET status = 'DISCARDED' WHERE id = :id").param("id", oldAlert).update();
        }

        String live = body(UUID.randomUUID(), "ACTUALIZACION", 2, CAMERA, zone);
        String recovered = recovered(live);
        send(recovered, TOKEN).andExpect(status().isConflict());
        String failure = """
                {"failureId":"%s","cause":"Video source offline"}
                """.formatted(UUID.randomUUID());
        reportFailure(failure).andExpect(status().isNoContent());
        reportFailure(failure).andExpect(status().isNoContent());
        send(recovered, TOKEN).andExpect(status().isConflict());
        heartbeat().andExpect(status().isNoContent());
        reportFailure(failure).andExpect(status().isNoContent());

        var outage = history.findByAlert(oldAlert).entries().stream()
                .filter(entry -> entry.type().equals("PERDIDA_DE_COMUNICACION")).findFirst().orElseThrow();
        assertEquals("Video source offline", outage.details().get("cause"));
        assertEquals(true, outage.details().get("causeKnown"));
        send(live, TOKEN).andExpect(status().isConflict());
        send(recovered.replace(DETECTED_AT, "2026-12-10T09:30:11Z"), TOKEN).andExpect(status().isConflict());
        send(recovered.replace(DETECTED_AT, outage.occurredAt().toString()), TOKEN).andExpect(status().isConflict());
        send(recovered.replace(situation.toString(), UUID.randomUUID().toString()), TOKEN)
                .andExpect(status().isConflict());
        send(recovered(body(UUID.randomUUID(), "INICIO", 1, CAMERA, zone)
                .replace(situation.toString(), UUID.randomUUID().toString())), TOKEN).andExpect(status().isConflict());
        send(recovered(end(3)), TOKEN).andExpect(status().isConflict()).andExpect(jsonPath("$.expectedSequence").value(2));
        String original = send(recovered, TOKEN).andExpect(status().isCreated())
                .andExpect(jsonPath("$.alertId").value(oldAlert.toString()))
                .andReturn().getResponse().getContentAsString();
        send(recovered, TOKEN).andExpect(status().isOk()).andExpect(content().json(original));
        send(end(3), TOKEN).andExpect(status().isConflict());
        send(recovered(end(3)), TOKEN).andExpect(status().isCreated());
        send(recovered(end(4)), TOKEN).andExpect(status().isConflict());
        assertEquals("HIGH", alertField("max_priority"));
        if (resolvedIncident) {
            assertEquals("HIGH", incidentPriority(incident));
            assertEquals("RESOLVED", jdbc.sql("SELECT status FROM incidents WHERE id = :id")
                    .param("id", incident).query(String.class).single());
        } else {
            assertEquals("DISCARDED", alertField("status"));
        }
        var update = history.findByAlert(oldAlert).entries().stream()
                .filter(entry -> entry.type().equals("ACTUALIZACION")).findFirst().orElseThrow();
        assertEquals(true, update.recovered());
        assertEquals(Instant.parse(DETECTED_AT), update.detectedAt());
        assertTrue(update.receivedAt().isAfter(outage.occurredAt()));
        assertEquals("LOW", update.details().get("previousMaxPriority"));
        assertEquals("HIGH", update.details().get("newMaxPriority"));
        assertEquals(List.of("PERDIDA_DE_COMUNICACION:ALERT:" + oldAlert), interruptions(manager));
        assertCounts(1, 3, 3);

        UUID newSituation = UUID.randomUUID();
        UUID newStartEvent = UUID.randomUUID();
        String newStart = body(newStartEvent, "INICIO", 1, CAMERA, zone)
                .replace(situation.toString(), newSituation.toString());
        send(newStart, TOKEN).andExpect(status().isConflict());
        String newDetectedAt = Instant.now().truncatedTo(ChronoUnit.MICROS).toString();
        send(newStart.replace(DETECTED_AT, newDetectedAt), TOKEN).andExpect(status().isCreated());
        UUID newAlert = jdbc.sql("SELECT alert_id FROM detection_events WHERE event_id = :event")
                .param("event", newStartEvent).query(UUID.class).single();
        assertNotEquals(oldAlert, newAlert);

        UUID newUpdateEvent = UUID.randomUUID();
        String newUpdate = body(newUpdateEvent, "ACTUALIZACION", 2, CAMERA, zone)
                .replace(situation.toString(), newSituation.toString())
                .replace(DETECTED_AT, newDetectedAt);
        send(newUpdate, TOKEN).andExpect(status().isCreated())
                .andExpect(jsonPath("$.alertId").value(newAlert.toString()))
                .andExpect(jsonPath("$.situationId").value(newSituation.toString()))
                .andExpect(jsonPath("$.sequence").value(2));

        assertTrue(history.findByAlert(newAlert).entries().stream()
                .anyMatch(entry -> newUpdateEvent.equals(entry.eventId()) && entry.type().equals("ACTUALIZACION")));
        assertFalse(history.findByAlert(oldAlert).entries().stream()
                .anyMatch(entry -> newUpdateEvent.equals(entry.eventId())));
        assertCounts(2, 5, 5);
    }

    private List<String> interruptions(UUID recipient) {
        return notifications(recipient).stream().filter(value -> value.startsWith("PERDIDA_DE_COMUNICACION:")).toList();
    }

    private ResultActions heartbeat() throws Exception {
        return mvc.perform(post(DetectionCommunicationController.HEARTBEAT_PATH)
                .header(AUTHORIZATION, "Bearer " + TOKEN));
    }

    private ResultActions reportFailure(String body) throws Exception {
        return mvc.perform(post(DetectionCommunicationController.FAILURE_PATH).contentType(APPLICATION_JSON)
                .header(AUTHORIZATION, "Bearer " + TOKEN).content(body));
    }

    private String recovered(String body) {
        return body.replace("\"detectedAt\"", "\"recovered\":true,\"detectedAt\"");
    }

    private UUID recipient(String role, boolean enabled) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO users (id, name, email, password_hash, role, activation_status, enabled)
                VALUES (:id, 'Notification test recipient', :email,
                        '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', :role, 'ACTIVATED', :enabled)
                """).param("id", id).param("email", id + "@example.com")
                .param("role", role).param("enabled", enabled).update();
        recipients.add(id);
        return id;
    }

    private List<String> notifications(UUID recipient) {
        return jdbc.sql("""
                SELECT event_type || ':' || reference_type || ':' || reference_id
                FROM internal_notifications WHERE recipient_id = :recipient ORDER BY event_type
                """).param("recipient", recipient).query(String.class).list();
    }

    @Test
    void endsWithoutUpdatesAndAllowsOnlyExactReplays() throws Exception {
        String start = body(event, "INICIO", 1, CAMERA, zone);
        String end = end(2);
        String original = send(start, TOKEN).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        send(end.replace("ABSENCE", " "), TOKEN).andExpect(status().isBadRequest());
        send(end.replace(",\"endReason\":\"ABSENCE\"", ""), TOKEN).andExpect(status().isBadRequest());
        String ended = send(end, TOKEN).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        send(end, TOKEN).andExpect(status().isOk()).andExpect(content().json(ended));
        send(start, TOKEN).andExpect(status().isOk()).andExpect(content().json(original));
        send(end.replace("ABSENCE", "OTHER"), TOKEN).andExpect(status().isConflict());
        send(end(3), TOKEN).andExpect(status().isConflict());
        send(body(UUID.randomUUID(), "ACTUALIZACION", 3, CAMERA, zone), TOKEN).andExpect(status().isConflict());
        assertEquals("PENDING", alertField("status"));
        assertEquals("ABSENCE", jdbc.sql("SELECT end_reason FROM detection_events WHERE situation_id = :id AND sequence = 2")
                .param("id", situation).query(String.class).single());
        assertCounts(1, 2, 2);

        send(body(UUID.randomUUID(), "INICIO", 1, CAMERA, zone)
                .replace(situation.toString(), UUID.randomUUID().toString()), TOKEN).andExpect(status().isCreated());
        assertCounts(2, 3, 3);
    }

    @Test
    void concurrentUpdateReplaysAndCompetingEndEventsHaveOneEffectEach() throws Exception {
        send(body(event, "INICIO", 1, CAMERA, zone), TOKEN).andExpect(status().isCreated());
        String update = body(UUID.randomUUID(), "ACTUALIZACION", 2, CAMERA, zone);
        var replays = sendConcurrently(update, update);
        assertEquals(Set.of(200, 201), Set.of(replays.first().getResponse().getStatus(),
                replays.second().getResponse().getStatus()));
        assertEquals(replays.first().getResponse().getContentAsString(),
                replays.second().getResponse().getContentAsString());

        var competing = sendConcurrently(end(3), end(3));
        assertEquals(Set.of(201, 409), Set.of(competing.first().getResponse().getStatus(),
                competing.second().getResponse().getStatus()));
        assertCounts(1, 3, 3);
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
    void deletedAiReportStillAllowsExactEventReplay() throws Exception {
        String start = body(event, "INICIO", 1, CAMERA, zone)
                .replace("\"detectedAt\"", "\"aiReport\":\"Qwen report\",\"detectedAt\"");
        send(start, TOKEN).andExpect(status().isCreated());
        jdbc.sql("UPDATE detection_events SET ai_report = NULL WHERE event_id = :event")
                .param("event", event).update();

        send(start, TOKEN).andExpect(status().isOk());
        send(body(event, "INICIO", 1, CAMERA, zone), TOKEN).andExpect(status().isConflict());
        send(start.replace("Qwen report", "Different report"), TOKEN).andExpect(status().isConflict());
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

    private MockHttpSession login(UUID admin) throws Exception {
        String password = "Detection-test-pass1!";
        jdbc.sql("UPDATE users SET password_hash = :hash WHERE id = :id")
                .param("hash", passwords.encode(password)).param("id", admin).update();
        return (MockHttpSession) mvc.perform(post("/api/auth/login").with(csrf()).contentType(APPLICATION_JSON)
                        .content("{\"email\":\"%s@example.com\",\"password\":\"%s\"}".formatted(admin, password)))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
    }

    private ResultActions deactivate(MockHttpSession session) throws Exception {
        return mvc.perform(put("/api/cameras/{id}", CAMERA).session(session).with(csrf()).contentType(APPLICATION_JSON)
                .content("""
                        {"technicalReference":"detection-test-camera","status":"INACTIVE","zoneId":"%s"}
                        """.formatted(zone)));
    }

    private void closeExceptionally(UUID incident, MockHttpSession session) throws Exception {
        mvc.perform(post("/api/incidents/{id}/exceptional-closure", incident)
                .session(session).with(csrf()).contentType(APPLICATION_JSON)
                .content("{\"reason\":\"Intervention completed\"}")).andExpect(status().isNoContent());
    }

    private void interruptTracking() throws Exception {
        reportFailure("{\"failureId\":\"%s\"}".formatted(UUID.randomUUID())).andExpect(status().isNoContent());
    }

    private ResultActions pendingEndRequests(String token) throws Exception {
        return mvc.perform(get(DetectionTrackingController.END_REQUESTS_PATH).header(AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk());
    }

    private long endRequestCount(UUID incident) {
        return jdbc.sql("SELECT count(*) FROM detection_tracking_end_requests WHERE incident_id = :incident")
                .param("incident", incident).query(Long.class).single();
    }

    private long cameraDeactivationAudits() {
        return jdbc.sql("""
                SELECT count(*) FROM audit_events WHERE subject_camera_id = :camera AND event_type = 'CAMERA_DEACTIVATED'
                """).param("camera", CAMERA).query(Long.class).single();
    }

    private String incidentStatus(UUID incident) {
        return jdbc.sql("SELECT status FROM incidents WHERE id = :id")
                .param("id", incident).query(String.class).single();
    }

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

    private String end(long sequence) {
        return body(UUID.randomUUID(), "FIN_SEGUIMIENTO", sequence, CAMERA, zone)
                .replace("\"detectedAt\"", "\"endReason\":\"ABSENCE\",\"detectedAt\"");
    }

    private UUID alertId() {
        return jdbc.sql("SELECT alert_id FROM detection_events WHERE event_id = :event")
                .param("event", event).query(UUID.class).single();
    }

    private String alertField(String field) {
        return jdbc.sql("SELECT " + field + " FROM alerts WHERE id = :id")
                .param("id", alertId()).query(String.class).single();
    }

    private UUID openIncident() {
        UUID alert = alertId();
        UUID incident = UUID.randomUUID();
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            jdbc.sql("UPDATE alerts SET status = 'CONFIRMED' WHERE id = :id").param("id", alert).update();
            jdbc.sql("""
                    INSERT INTO incidents (id, alert_id, camera_id, max_priority, status)
                    SELECT :incident, id, camera_id, max_priority, 'IN_PROGRESS'
                    FROM alerts WHERE id = :alert
                    """).param("incident", incident).param("alert", alert).update();
        });
        return incident;
    }

    private String incidentPriority(UUID incident) {
        return jdbc.sql("SELECT max_priority FROM incidents WHERE id = :id")
                .param("id", incident).query(String.class).single();
    }

    private void assertCounts(long expected) {
        assertCounts(expected, expected, expected);
    }

    private void assertCounts(long alerts, long events, long history) {
        assertEquals(alerts, jdbc.sql("SELECT count(*) FROM alerts WHERE camera_id = :camera")
                .param("camera", CAMERA).query(Long.class).single());
        assertEquals(events, jdbc.sql("SELECT count(*) FROM detection_events WHERE camera_id = :camera")
                .param("camera", CAMERA).query(Long.class).single());
        assertEquals(history, jdbc.sql("""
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
