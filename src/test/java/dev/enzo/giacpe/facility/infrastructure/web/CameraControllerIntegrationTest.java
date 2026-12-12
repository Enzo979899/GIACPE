package dev.enzo.giacpe.facility.infrastructure.web;

import dev.enzo.giacpe.TestcontainersConfiguration;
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
import org.springframework.dao.DataIntegrityViolationException;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class CameraControllerIntegrationTest {

    private static final String CAMERAS = "/api/cameras";
    private static final String ZONES = "/api/zones";
    private static final String PASSWORD = "SecurePassword123!";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcClient jdbc;

    private final List<UUID> userIds = new ArrayList<>();
    private final List<UUID> cameraIds = new ArrayList<>();
    private final List<UUID> zoneIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        if (TestTransaction.isActive()) {
            return;
        }
        for (UUID id : userIds) {
            jdbc.sql("DELETE FROM audit_events WHERE actor_user_id = :id").param("id", id).update();
        }
        for (UUID id : cameraIds) {
            jdbc.sql("DELETE FROM cameras WHERE id = :id").param("id", id).update();
        }
        for (UUID id : zoneIds) {
            jdbc.sql("DELETE FROM zones WHERE id = :id").param("id", id).update();
        }
        for (UUID id : userIds) {
            jdbc.sql("DELETE FROM users WHERE id = :id").param("id", id).update();
        }
    }

    private ResultActions deactivateZone(MockHttpSession admin, UUID zoneId)
            throws Exception {
        return mockMvc.perform(put(ZONES + "/{id}/deactivation", zoneId).session(admin).with(csrf()));
    }

    private UUID createZone(MockHttpSession admin, String name) throws Exception {
        String location = mockMvc.perform(post(ZONES).session(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"%s\"}".formatted(name)))
                .andExpect(status().isCreated()).andReturn().getResponse().getHeader("Location");
        assertNotNull(location);
        UUID id = UUID.fromString(location.substring((ZONES + "/").length()));
        zoneIds.add(id);
        return id;
    }

    private UUID createCamera(MockHttpSession admin, String reference, String cameraStatus, UUID zoneId)
            throws Exception {
        String location = mockMvc.perform(cameraRequest(post(CAMERAS), reference, cameraStatus, zoneId)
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

    private void updateCamera(MockHttpSession admin, UUID id, String reference, String cameraStatus, UUID zoneId)
            throws Exception {
        mockMvc.perform(cameraRequest(put(CAMERAS + "/{id}", id), reference, cameraStatus, zoneId)
                        .session(admin).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.technicalReference").value(reference))
                .andExpect(jsonPath("$.status").value(cameraStatus))
                .andExpect(jsonPath("$.zoneId").value(zoneId == null ? null : zoneId.toString()));
    }

    private void assertCreateStatus(MockHttpSession admin, String reference, String cameraStatus, UUID zoneId,
                                    int expectedStatus) throws Exception {
        mockMvc.perform(cameraRequest(post(CAMERAS), reference, cameraStatus, zoneId).session(admin).with(csrf()))
                .andExpect(status().is(expectedStatus));
    }

    private MockHttpServletRequestBuilder cameraRequest(MockHttpServletRequestBuilder request, String reference,
                                                        String cameraStatus, UUID zoneId) {
        String zoneJson = zoneId == null ? "null" : "\"" + zoneId + "\"";
        return request.contentType(MediaType.APPLICATION_JSON).content("""
                {"technicalReference":"%s","status":"%s","zoneId":%s}
                """.formatted(reference, cameraStatus, zoneJson));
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
    void configuresAndClearsVideoSourceWithoutChangingCameraIdentity() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        MockHttpSession manager = login(UserRole.MANAGER);
        UUID id = createCamera(admin, "video-camera", "INACTIVE", null);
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

        updateCamera(admin, id, "renamed-video-camera", "INACTIVE", null);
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
        UUID zoneId = createZone(admin, "North stand");
        UUID cameraId = createCamera(admin, "north-01", "ACTIVE", zoneId);

        mockMvc.perform(get(CAMERAS)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(CAMERAS + "/{id}", cameraId).session(officer)).andExpect(status().isForbidden());
        mockMvc.perform(get(CAMERAS).session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem(cameraId.toString())));
        mockMvc.perform(get(CAMERAS + "/{id}", cameraId).session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.technicalReference").value("north-01"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.zoneId").value(zoneId.toString()));

        mockMvc.perform(cameraRequest(post(CAMERAS), "north-02", "ACTIVE", zoneId).with(csrf()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(cameraRequest(post(CAMERAS), "north-02", "ACTIVE", zoneId).session(manager).with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(cameraRequest(put(CAMERAS + "/{id}", cameraId), "north-01", "INACTIVE", zoneId)
                        .session(manager).with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(cameraRequest(put(CAMERAS + "/{id}", cameraId), "north-01", "INACTIVE", zoneId)
                        .session(admin))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRequireAnActiveZoneAndAUniqueTechnicalReference() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID zoneId = createZone(admin, "North stand");
        UUID inactiveZoneId = createZone(admin, "South stand");
        deactivateZone(admin, inactiveZoneId).andExpect(status().isNoContent());

        assertCreateStatus(admin, " ", "ACTIVE", zoneId, 400);
        assertCreateStatus(admin, "north-01", "UNKNOWN", zoneId, 400);
        assertCreateStatus(admin, "north-01", "ACTIVE", null, 400);
        assertCreateStatus(admin, "north-01", "ACTIVE", UUID.randomUUID(), 404);
        assertCreateStatus(admin, "north-01", "ACTIVE", inactiveZoneId, 409);

        UUID firstId = createCamera(admin, "  north-01  ", "ACTIVE", zoneId);
        UUID secondId = createCamera(admin, "north-02", "ACTIVE", zoneId);
        assertNotEquals(firstId, secondId);
        assertCreateStatus(admin, "north-01", "INACTIVE", null, 409);
        mockMvc.perform(cameraRequest(put(CAMERAS + "/{id}", secondId), "north-01", "ACTIVE", zoneId)
                        .session(admin).with(csrf()))
                .andExpect(status().isConflict());

        UUID unassignedId = createCamera(admin, "unassigned", "INACTIVE", null);
        mockMvc.perform(cameraRequest(put(CAMERAS + "/{id}", unassignedId), "unassigned", "ACTIVE", inactiveZoneId)
                        .session(admin).with(csrf()))
                .andExpect(status().isConflict());
        updateCamera(admin, unassignedId, "unassigned", "ACTIVE", zoneId);
        mockMvc.perform(get(CAMERAS + "/{id}", UUID.randomUUID()).session(admin)).andExpect(status().isNotFound());
        mockMvc.perform(cameraRequest(put(CAMERAS + "/{id}", UUID.randomUUID()), "unknown", "ACTIVE", zoneId)
                        .session(admin).with(csrf()))
                .andExpect(status().isNotFound());

        assertThrows(DataIntegrityViolationException.class, () -> jdbc.sql("""
                UPDATE cameras SET zone_id = :zoneId WHERE id = :id
                """).param("zoneId", inactiveZoneId).param("id", firstId).update());
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.sql("""
                UPDATE cameras SET zone_id = NULL WHERE id = :id
                """).param("id", firstId).update());
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.sql("""
                UPDATE zones SET status = 'INACTIVE' WHERE id = :id
                """).param("id", zoneId).update());
    }

    @Test
    void shouldBlockZoneDeactivationUntilItsCamerasAreInactiveOrReassigned() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID zoneId = createZone(admin, "North stand");
        UUID destinationId = createZone(admin, "South stand");
        UUID firstId = createCamera(admin, "north-01", "ACTIVE", zoneId);
        UUID secondId = createCamera(admin, "north-02", "ACTIVE", zoneId);

        deactivateZone(admin, zoneId).andExpect(status().isConflict());
        updateCamera(admin, firstId, "north-01", "INACTIVE", zoneId);
        deactivateZone(admin, zoneId).andExpect(status().isConflict());
        updateCamera(admin, secondId, "north-02", "ACTIVE", destinationId);
        deactivateZone(admin, zoneId).andExpect(status().isNoContent());

        mockMvc.perform(get(CAMERAS + "/{id}", firstId).session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INACTIVE"))
                .andExpect(jsonPath("$.zoneId").value(zoneId.toString()));
    }

    @Test
    @Transactional
    void shouldPreserveCapturedOriginsAndAuditEachCameraChangeOnce() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID originalZoneId = createZone(admin, "North stand");
        UUID newZoneId = createZone(admin, "South stand");
        UUID cameraId = createCamera(admin, "north-01", "ACTIVE", originalZoneId);

        jdbc.sql("""
                CREATE TABLE captured_origins (
                    record_type text PRIMARY KEY,
                    camera_id uuid NOT NULL REFERENCES cameras (id),
                    zone_id uuid NOT NULL REFERENCES zones (id),
                    technical_reference text NOT NULL
                )
                """).update();
        jdbc.sql("""
                INSERT INTO captured_origins (record_type, camera_id, zone_id, technical_reference)
                SELECT record_type, id, zone_id, technical_reference
                FROM cameras CROSS JOIN (VALUES ('alert'), ('incident')) AS records (record_type)
                WHERE id = :id
                """).param("id", cameraId).update();

        updateCamera(admin, cameraId, "south-01", "ACTIVE", newZoneId);
        updateCamera(admin, cameraId, "south-01", "ACTIVE", newZoneId);
        deactivateZone(admin, originalZoneId).andExpect(status().isNoContent());
        updateCamera(admin, cameraId, "south-01", "INACTIVE", null);
        updateCamera(admin, cameraId, "south-01", "ACTIVE", newZoneId);

        String originalSource = ":" + cameraId + ":" + originalZoneId + ":north-01";
        assertEquals(List.of("alert" + originalSource, "incident" + originalSource), jdbc.sql("""
                SELECT concat_ws(':', record_type, camera_id, zone_id, technical_reference)
                FROM captured_origins ORDER BY record_type
                """).query(String.class).list());

        assertEquals(List.of(
                "CAMERA_CREATED:north-01:ACTIVE:" + originalZoneId,
                "CAMERA_UPDATED:north-01:south-01:ACTIVE:ACTIVE:" + originalZoneId + ":" + newZoneId,
                "CAMERA_DEACTIVATED:south-01:south-01:ACTIVE:INACTIVE:" + newZoneId,
                "CAMERA_ACTIVATED:south-01:south-01:INACTIVE:ACTIVE:" + newZoneId
        ), jdbc.sql("""
                SELECT concat_ws(':', event_type, details ->> 'previousTechnicalReference',
                                 details ->> 'technicalReference', details ->> 'previousStatus', details ->> 'status',
                                 details ->> 'previousZoneId', details ->> 'zoneId')
                FROM audit_events
                WHERE subject_camera_id = :cameraId AND actor_user_id = :actorId
                  AND subject_user_id IS NULL AND subject_zone_id IS NULL AND occurred_at IS NOT NULL
                ORDER BY id
                """).param("cameraId", cameraId).param("actorId", userIds.getFirst()).query(String.class).list());
    }
}
