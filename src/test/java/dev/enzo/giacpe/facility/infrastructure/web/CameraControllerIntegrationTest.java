package dev.enzo.giacpe.facility.infrastructure.web;

import dev.enzo.giacpe.TestcontainersConfiguration;
import dev.enzo.giacpe.alert.detection.communication.application.port.DetectionCommunication;
import dev.enzo.giacpe.identity.domain.model.ActivationStatus;
import dev.enzo.giacpe.identity.domain.model.User;
import dev.enzo.giacpe.identity.domain.model.UserRole;
import dev.enzo.giacpe.identity.domain.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class CameraControllerIntegrationTest {

    private static final String CAMERAS = "/api/cameras";
    private static final String PASSWORD = "SecurePassword123!";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private DetectionCommunication communication;

    private final List<UUID> userIds = new ArrayList<>();
    private final List<UUID> cameraIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        if (TestTransaction.isActive()) {
            return;
        }
        for (UUID id : userIds) {
            jdbc.sql("DELETE FROM audit_events WHERE actor_user_id = :id").param("id", id).update();
        }
        for (UUID id : cameraIds) {
            jdbc.sql("DELETE FROM detection_communication_outages WHERE camera_id = :id").param("id", id).update();
            jdbc.sql("DELETE FROM cameras WHERE id = :id").param("id", id).update();
        }
        for (UUID id : userIds) {
            jdbc.sql("DELETE FROM users WHERE id = :id").param("id", id).update();
        }
    }

    @Test
    @Transactional
    void unfinishedAnalysesPreventDeactivationAndDeletionUntilTerminal() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID camera = createCamera(admin, "analysis-guard-" + UUID.randomUUID(), "ACTIVE");
        UUID job = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO video_analysis.jobs
                    (id, video_id, camera_id, file_name, media_type, size_bytes, content,
                     download_token_hash, status)
                VALUES (:id, :video, :camera, 'test.mp4', 'video/mp4', 1,
                        decode('00', 'hex'), decode('00', 'hex'), 'QUEUED')
                """).param("id", job).param("video", UUID.randomUUID()).param("camera", camera).update();
        for (String state : List.of("QUEUED", "DISPATCHED", "RUNNING")) {
            jdbc.sql("UPDATE video_analysis.jobs SET status = :state WHERE id = :id")
                    .param("state", state).param("id", job).update();
            mockMvc.perform(put(CAMERAS + "/{id}/status", camera).session(admin).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"INACTIVE\"}"))
                    .andExpect(status().isConflict());
            mockMvc.perform(cameraRequest(put(CAMERAS + "/{id}", camera),
                            "analysis-guard", "INACTIVE").session(admin).with(csrf()))
                    .andExpect(status().isConflict());
            // Also protect inactive cameras left by older versions of the application.
            jdbc.sql("UPDATE cameras SET status = 'INACTIVE' WHERE id = :id").param("id", camera).update();
            mockMvc.perform(delete(CAMERAS + "/{id}", camera).session(admin).with(csrf()))
                    .andExpect(status().isConflict());
            jdbc.sql("UPDATE cameras SET status = 'ACTIVE' WHERE id = :id").param("id", camera).update();
        }
        jdbc.sql("UPDATE video_analysis.jobs SET status = 'SUCCEEDED' WHERE id = :id")
                .param("id", job).update();
        mockMvc.perform(put(CAMERAS + "/{id}/status", camera).session(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"INACTIVE\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(delete(CAMERAS + "/{id}", camera).session(admin).with(csrf()))
                .andExpect(status().isNoContent());
    }

    private UUID createCamera(MockHttpSession admin, String reference, String cameraStatus)
            throws Exception {
        String location = mockMvc.perform(cameraRequest(post(CAMERAS), reference, cameraStatus)
                        .session(admin).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.technicalReference").value(reference.strip()))
                .andExpect(jsonPath("$.status").value(cameraStatus))
                .andReturn().getResponse().getHeader("Location");
        assertNotNull(location);
        UUID id = UUID.fromString(location.substring((CAMERAS + "/").length()));
        cameraIds.add(id);
        return id;
    }

    private void updateCamera(MockHttpSession admin, UUID id, String reference, String cameraStatus)
            throws Exception {
        mockMvc.perform(cameraRequest(put(CAMERAS + "/{id}", id), reference, cameraStatus)
                        .session(admin).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.technicalReference").value(reference))
                .andExpect(jsonPath("$.status").value(cameraStatus));
    }

    private void assertCreateStatus(MockHttpSession admin, String reference, String cameraStatus,
                                    int expectedStatus) throws Exception {
        mockMvc.perform(cameraRequest(post(CAMERAS), reference, cameraStatus).session(admin).with(csrf()))
                .andExpect(status().is(expectedStatus));
    }

    private MockHttpServletRequestBuilder cameraRequest(MockHttpServletRequestBuilder request, String reference,
                                                        String cameraStatus) {
        return request.contentType(MediaType.APPLICATION_JSON).content("""
                {"technicalReference":"%s","status":"%s"}
                """.formatted(reference, cameraStatus));
    }

    private MockHttpSession login(UserRole role) throws Exception {
        UUID id = UUID.randomUUID();
        Instant now = Instant.now();
        User user = users.save(new User(id, "Test User", id + "@example.com", passwordEncoder.encode(PASSWORD),
                role, ActivationStatus.ACTIVATED, true, now, now));
        userIds.add(id);

        return (MockHttpSession) mockMvc.perform(post("/api/auth/login").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(user.getEmail(), PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getRequest().getSession(false);
    }

    @Test
    void returnsUsableIngestionTokenOnlyWhenCreatingCamera() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        var response = mockMvc.perform(cameraRequest(post(CAMERAS), "token-camera", "ACTIVE")
                        .session(admin).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse();
        var body = new tools.jackson.databind.json.JsonMapper().readTree(response.getContentAsString());
        UUID id = UUID.fromString(body.get("id").asText());
        cameraIds.add(id);
        String token = body.path("ingestionToken").asText();
        assertTrue(token.matches("[A-Za-z0-9_-]{43}"));
        String expectedHash = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(token.getBytes(java.nio.charset.StandardCharsets.US_ASCII)));
        assertEquals(expectedHash, jdbc.sql("SELECT ingestion_token_hash FROM cameras WHERE id = :id")
                .param("id", id).query(String.class).single());

        mockMvc.perform(get("/api/detection-tracking/end-requests")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        mockMvc.perform(get(CAMERAS + "/{id}", id).session(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ingestionToken").doesNotHaveJsonPath());
        mockMvc.perform(get(CAMERAS).session(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$[*].ingestionToken").isEmpty());
        mockMvc.perform(cameraRequest(put(CAMERAS + "/{id}", id), "token-camera-updated", "ACTIVE")
                        .session(admin).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ingestionToken").doesNotHaveJsonPath());
    }

    @Test
    void configuresAndClearsVideoSourceWithoutChangingCameraIdentity() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        MockHttpSession manager = login(UserRole.MANAGER);
        UUID id = createCamera(admin, "video-camera", "INACTIVE");
        String video = "recordings/test.mp4";
        String request = """
                {"videoReference":"  %s  "}
                """.formatted(video);

        configureVideoSource(manager, id, request).andExpect(status().isForbidden());
        configureVideoSource(admin, UUID.randomUUID(), request).andExpect(status().isNotFound());
        configureVideoSource(admin, id, "{}").andExpect(status().isBadRequest());
        configureVideoSource(admin, id, """
                {"videoReference":" "}
                """).andExpect(status().isBadRequest());
        configureVideoSource(admin, id, request).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.videoReference").value(video));
        configureVideoSource(admin, id, request).andExpect(status().isOk());

        updateCamera(admin, id, "renamed-video-camera", "INACTIVE");
        mockMvc.perform(get(CAMERAS + "/{id}", id).session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.videoReference").value(video));
        configureVideoSource(admin, id, """
                {"videoReference":null}
                """).andExpect(status().isOk()).andExpect(jsonPath("$.videoReference").isEmpty());

        assertEquals(List.of(video, video), jdbc.sql("""
                SELECT coalesce(details->>'videoReference', details->>'previousVideoReference')
                FROM audit_events WHERE subject_camera_id = :id AND event_type = 'CAMERA_UPDATED'
                    AND details->>'videoReference' IS DISTINCT FROM details->>'previousVideoReference'
                """).param("id", id).query(String.class).list());
    }

    private ResultActions configureVideoSource(MockHttpSession session, UUID cameraId, String request)
            throws Exception {
        return mockMvc.perform(put(CAMERAS + "/{id}/video-source", cameraId).session(session).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(request));
    }

    @Test
    void shouldRestrictCameraAdministrationToGlobalAdministrators() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        MockHttpSession manager = login(UserRole.MANAGER);
        MockHttpSession officer = login(UserRole.FIELD_OFFICER);
        UUID cameraId = createCamera(admin, "north-01", "ACTIVE");

        mockMvc.perform(get(CAMERAS)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(CAMERAS + "/{id}", cameraId).session(officer)).andExpect(status().isForbidden());
        mockMvc.perform(get(CAMERAS).session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem(cameraId.toString())));
        mockMvc.perform(get(CAMERAS + "/{id}", cameraId).session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.technicalReference").value("north-01"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.zoneId").doesNotExist());

        mockMvc.perform(cameraRequest(post(CAMERAS), "north-02", "ACTIVE").with(csrf()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(cameraRequest(post(CAMERAS), "north-02", "ACTIVE").session(manager).with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(cameraRequest(put(CAMERAS + "/{id}", cameraId), "north-01", "INACTIVE")
                        .session(manager).with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(cameraRequest(put(CAMERAS + "/{id}", cameraId), "north-01", "INACTIVE")
                        .session(admin))
                .andExpect(status().isForbidden());
    }

    @Test
    void canActivateAndDeleteACameraWithoutAZone() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        MockHttpSession manager = login(UserRole.MANAGER);
        UUID id = createCamera(admin, "no-zone", "ACTIVE");
        mockMvc.perform(put(CAMERAS + "/{id}/status", id).session(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"status":"INACTIVE"}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("INACTIVE"));
        mockMvc.perform(put(CAMERAS + "/{id}/status", id).session(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"status":"ACTIVE"}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));
        mockMvc.perform(put(CAMERAS + "/{id}/status", id).session(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"status":"INACTIVE"}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("INACTIVE"));
        mockMvc.perform(delete(CAMERAS + "/{id}", id).session(manager).with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete(CAMERAS + "/{id}", id).session(admin).with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get(CAMERAS + "/{id}", id).session(admin)).andExpect(status().isNotFound());
        assertEquals(0, jdbc.sql("SELECT count(*) FROM cameras WHERE id = :id")
                .param("id", id).query(Integer.class).single());
    }

    @Test
    void deletesAnInactiveCameraAndPreservesItsAuditHistory() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID id = createCamera(admin, "delete-camera", "ACTIVE");
        mockMvc.perform(delete(CAMERAS + "/{id}", id).session(admin).with(csrf()))
                .andExpect(status().isConflict());
        updateCamera(admin, id, "delete-camera", "INACTIVE");
        mockMvc.perform(delete(CAMERAS + "/{id}", id).session(admin).with(csrf()))
                .andExpect(status().isNoContent());
        assertEquals(0, jdbc.sql("SELECT count(*) FROM cameras WHERE id = :id")
                .param("id", id).query(Integer.class).single());
        assertEquals(1, jdbc.sql("""
                SELECT count(*) FROM audit_events WHERE subject_camera_id = :id AND event_type = 'CAMERA_DELETED'
                """).param("id", id).query(Integer.class).single());
        UUID replacement = createCamera(admin, "delete-camera", "INACTIVE");
        assertNotEquals(id, replacement);
    }

    @Test
    void deletesACameraWithOnlyCommunicationOutageHistoryAndPreservesTheOutage() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID id = createCamera(admin, "camera-with-outage", "ACTIVE");
        UUID outageId = UUID.randomUUID();
        communication.reportFailure(id, outageId, "Connection lost");
        updateCamera(admin, id, "camera-with-outage", "INACTIVE");

        mockMvc.perform(delete(CAMERAS + "/{id}", id).session(admin).with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get(CAMERAS + "/{id}", id).session(admin)).andExpect(status().isNotFound());
        assertEquals(id, jdbc.sql("SELECT camera_id FROM detection_communication_outages WHERE id = :id")
                .param("id", outageId).query(UUID.class).single());
    }

    @Test
    void shouldRequireAUniqueTechnicalReference() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        assertCreateStatus(admin, " ", "ACTIVE", 400);
        assertCreateStatus(admin, "north-01", "UNKNOWN", 400);
        UUID firstId = createCamera(admin, "  north-01  ", "ACTIVE");
        UUID secondId = createCamera(admin, "north-02", "ACTIVE");
        assertNotEquals(firstId, secondId);
        assertCreateStatus(admin, "north-01", "INACTIVE", 409);
        mockMvc.perform(cameraRequest(put(CAMERAS + "/{id}", secondId), "north-01", "ACTIVE")
                        .session(admin).with(csrf()))
                .andExpect(status().isConflict());
        mockMvc.perform(get(CAMERAS + "/{id}", UUID.randomUUID()).session(admin)).andExpect(status().isNotFound());
        mockMvc.perform(cameraRequest(put(CAMERAS + "/{id}", UUID.randomUUID()), "unknown", "ACTIVE")
                        .session(admin).with(csrf()))
                .andExpect(status().isNotFound());
    }

    @Test
    @Transactional
    void shouldPreserveCapturedOriginsAndAuditEachCameraChangeOnce() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID cameraId = createCamera(admin, "north-01", "ACTIVE");

        jdbc.sql("""
                CREATE TABLE captured_origins (
                    record_type text PRIMARY KEY,
                    camera_id uuid NOT NULL REFERENCES cameras (id),
                    technical_reference text NOT NULL
                )
                """).update();
        jdbc.sql("""
                INSERT INTO captured_origins (record_type, camera_id, technical_reference)
                SELECT record_type, id, technical_reference
                FROM cameras CROSS JOIN (VALUES ('alert'), ('incident')) AS records (record_type)
                WHERE id = :id
                """).param("id", cameraId).update();

        updateCamera(admin, cameraId, "south-01", "ACTIVE");
        updateCamera(admin, cameraId, "south-01", "ACTIVE");
        updateCamera(admin, cameraId, "south-01", "INACTIVE");
        updateCamera(admin, cameraId, "south-01", "ACTIVE");

        String originalSource = ":" + cameraId + ":north-01";
        assertEquals(List.of("alert" + originalSource, "incident" + originalSource), jdbc.sql("""
                SELECT concat_ws(':', record_type, camera_id, technical_reference)
                FROM captured_origins ORDER BY record_type
                """).query(String.class).list());

        assertEquals(List.of(
                "CAMERA_CREATED:north-01:ACTIVE",
                "CAMERA_UPDATED:north-01:south-01:ACTIVE:ACTIVE",
                "CAMERA_DEACTIVATED:south-01:south-01:ACTIVE:INACTIVE",
                "CAMERA_ACTIVATED:south-01:south-01:INACTIVE:ACTIVE"
        ), jdbc.sql("""
                SELECT concat_ws(':', event_type, details ->> 'previousTechnicalReference',
                                 details ->> 'technicalReference', details ->> 'previousStatus', details ->> 'status')
                FROM audit_events
                WHERE subject_camera_id = :cameraId AND actor_user_id = :actorId
                  AND subject_user_id IS NULL AND occurred_at IS NOT NULL
                ORDER BY id
                """).param("cameraId", cameraId).param("actorId", userIds.getFirst()).query(String.class).list());
    }
}
