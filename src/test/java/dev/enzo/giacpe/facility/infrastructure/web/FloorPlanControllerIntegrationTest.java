package dev.enzo.giacpe.facility.infrastructure.web;

import dev.enzo.giacpe.TestcontainersConfiguration;
import dev.enzo.giacpe.identity.domain.model.ActivationStatus;
import dev.enzo.giacpe.identity.domain.model.User;
import dev.enzo.giacpe.identity.domain.model.UserRole;
import dev.enzo.giacpe.identity.domain.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
class FloorPlanControllerIntegrationTest {

    private static final String FLOORS = "/api/floors";
    private static final String PLANS = "/api/floor-plans";
    private static final String PASSWORD = "SecurePassword123!";

    @Autowired MockMvc mockMvc;
    @Autowired JdbcClient jdbc;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwords;
    @Autowired ObjectMapper objectMapper;

    @Test
    void publishesAnEmptyPlanAndPreservesTheCurrentPlanUntilReplacement() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        MockHttpSession manager = login(UserRole.MANAGER);
        MockHttpSession officer = login(UserRole.FIELD_OFFICER);
        UUID floor = floor(admin);
        UUID current = upload(admin);
        UUID draft = upload(admin);

        mockMvc.perform(get(FLOORS + "/{id}", floor).session(manager))
                .andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false));
        publish(admin, floor, current).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true));
        publish(manager, floor, draft).andExpect(status().isForbidden());
        mockMvc.perform(get(PLANS + "/{id}/image", current).session(manager))
                .andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(content().bytes(sampleImage()));
        mockMvc.perform(get(PLANS + "/{id}", current).session(officer)).andExpect(status().isForbidden());
        mockMvc.perform(get(FLOORS)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(FLOORS + "/{id}", floor).session(manager))
                .andExpect(jsonPath("$.planId").value(current.toString()));
        mockMvc.perform(put(FLOORS + "/{id}/plan", floor).session(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"planId\":\"%s\"}".formatted(draft)))
                .andExpect(status().isConflict());
        publish(admin, floor, draft).andExpect(status().isOk()).andExpect(jsonPath("$.planId").value(draft.toString()));
        mockMvc.perform(get(PLANS + "/{id}", current).session(admin))
                .andExpect(jsonPath("$.plan.floorId").isEmpty());
        assertEquals(1, jdbc.sql("""
                SELECT count(*) FROM audit_events
                WHERE subject_floor_id = :id AND event_type = 'FLOOR_PLAN_PUBLISHED'
                  AND details = jsonb_build_object(
                    'previousPlanId', NULL, 'planId', CAST(:planId AS uuid), 'positionsReviewed', TRUE)
                """).param("id", floor).param("planId", current).query(Integer.class).single());
    }

    @Test
    void activeFloorsOnlyIncludePublishedPlansAndUploadsRequireAnImage() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        MockHttpSession manager = login(UserRole.MANAGER);
        UUID draft = floor(admin);
        UUID active = floor(admin);
        UUID plan = upload(admin);
        publish(admin, active, plan).andExpect(status().isOk());
        mockMvc.perform(get(FLOORS).param("activeOnly", "true").session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '%s')]", active).isNotEmpty())
                .andExpect(jsonPath("$[?(@.id == '%s')]", draft).isEmpty());
        mockMvc.perform(multipart(PLANS).param("name", "Without image").session(admin).with(csrf()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put(FLOORS + "/{id}/plan/deactivation", active).session(admin).with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get(FLOORS).param("activeOnly", "true").session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '%s')]", active).isEmpty());
    }

    @Test
    void rejectsTruncatedPngWithReadableDimensionsBeforePersistingIt() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        String name = "Truncated PNG " + UUID.randomUUID();
        byte[] header = Arrays.copyOf(sampleImage(), 33);
        var image = new MockMultipartFile("image", "truncated.png", MediaType.IMAGE_PNG_VALUE, header);

        mockMvc.perform(multipart(PLANS).file(image).param("name", name).session(admin).with(csrf()))
                .andExpect(status().isBadRequest());
        assertEquals(0, jdbc.sql("SELECT count(*) FROM floor_plans WHERE name = :name")
                .param("name", name).query(Integer.class).single());
    }

    @Test
    void preventsConflictingAssignmentsAndRequiresDisablingThePlanBeforeRemovingACamera() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID firstFloor = floor(admin);
        UUID secondFloor = floor(admin);
        UUID current = upload(admin);
        UUID draft = upload(admin);
        UUID secondPlan = upload(admin);
        UUID zone = UUID.randomUUID();
        UUID camera = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO cameras (id, technical_reference, status)
                VALUES (:id, :reference, 'ACTIVE')
                """).param("id", camera).param("reference", camera.toString()).update();
        place(admin, current, "cameras", camera, "{\"x\":0.25,\"y\":0.75}").andExpect(status().isOk());
        publish(admin, firstFloor, current).andExpect(status().isOk());
        place(admin, current, "zones", zone, "{\"x\":0.5,\"y\":0.5}").andExpect(status().isForbidden());
        publish(admin, secondFloor, current).andExpect(status().isConflict());
        publish(admin, secondFloor, secondPlan).andExpect(status().isOk());
        place(admin, current, "cameras", camera, "{\"x\":0.7,\"y\":0.3}").andExpect(status().isOk());
        mockMvc.perform(get(PLANS + "/{id}", current).session(admin))
                .andExpect(jsonPath("$.cameras.length()").value(1))
                .andExpect(jsonPath("$.cameras[0].x").value(0.7))
                .andExpect(jsonPath("$.cameras[0].y").value(0.3));

        place(admin, draft, "cameras", camera, "{\"x\":1.1,\"y\":0.5}").andExpect(status().isBadRequest());
        place(admin, draft, "cameras", camera, "{\"x\":0.5,\"y\":0}").andExpect(status().isOk());
        publish(admin, secondFloor, draft).andExpect(status().isConflict());
        publish(admin, firstFloor, draft).andExpect(status().isConflict());
        mockMvc.perform(delete(PLANS + "/{id}/cameras/{camera}", current, camera).session(admin).with(csrf()))
                .andExpect(status().isConflict());
        mockMvc.perform(delete(FLOORS + "/{id}", firstFloor).session(admin).with(csrf()))
                .andExpect(status().isConflict());

        mockMvc.perform(put(FLOORS + "/{id}/plan/deactivation", firstFloor).session(admin).with(csrf()))
                .andExpect(status().isNoContent());
        publish(admin, secondFloor, draft).andExpect(status().isOk());
        mockMvc.perform(delete(PLANS + "/{id}/cameras/{camera}", current, camera).session(admin).with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete(FLOORS + "/{id}", firstFloor).session(admin).with(csrf()))
                .andExpect(status().isNoContent());
        assertEquals(0, jdbc.sql("SELECT count(*) FROM floors WHERE id = :id")
                .param("id", firstFloor).query(Integer.class).single());
        mockMvc.perform(get("/api/cameras/{id}", camera).session(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));
        assertEquals(3, jdbc.sql("""
                SELECT count(*) FROM audit_events
                WHERE subject_floor_plan_id = :id AND event_type = 'FLOOR_PLAN_POSITION_CHANGED'
                """).param("id", current).query(Integer.class).single());
        assertEquals(1, jdbc.sql("""
                SELECT count(*) FROM audit_events
                WHERE subject_floor_plan_id = :id AND event_type = 'FLOOR_PLAN_POSITION_CHANGED'
                  AND details = jsonb_build_object(
                    'target', 'CAMERA', 'targetId', CAST(:cameraId AS uuid),
                    'previous', NULL, 'position', jsonb_build_object('x', 0.25, 'y', 0.75))
                """).param("id", current).param("cameraId", camera).query(Integer.class).single());
    }

    @Test
    void returnsTheIngestionTokenOnlyAtCreationAndStoresOnlyItsHash() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID plan = upload(admin);
        JsonNode created = createCameraOnPlan(admin, plan);
        UUID cameraId = UUID.fromString(created.path("targetId").asText());
        String token = created.path("ingestionToken").asText();
        assertTrue(token.matches("[A-Za-z0-9_-]{43}"));
        String expectedHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(token.getBytes(StandardCharsets.US_ASCII)));
        assertEquals(expectedHash, jdbc.sql("SELECT ingestion_token_hash FROM cameras WHERE id = :id")
                .param("id", cameraId).query(String.class).single());

        var auditDetails = jdbc.sql("""
                SELECT details::text FROM audit_events
                WHERE (subject_camera_id = :cameraId AND event_type = 'CAMERA_CREATED')
                   OR (subject_floor_plan_id = :planId AND event_type = 'FLOOR_PLAN_POSITION_CHANGED')
                """).param("cameraId", cameraId).param("planId", plan).query(String.class).list();
        assertEquals(2, auditDetails.size());
        assertTrue(auditDetails.stream().noneMatch(details -> details.contains(token) || details.contains(expectedHash)));

        mockMvc.perform(get(PLANS + "/{id}", plan).session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cameras[0].targetId").value(cameraId.toString()))
                .andExpect(jsonPath("$.cameras[0].ingestionToken").doesNotHaveJsonPath());
        mockMvc.perform(get("/api/cameras/{id}", cameraId).session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ingestionToken").doesNotHaveJsonPath());
        place(admin, plan, "cameras", cameraId, "{\"x\":0.25,\"y\":0.75}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ingestionToken").doesNotHaveJsonPath());
    }

    @Test
    void authenticatesDetectionIngestionWithThePlanCameraTokenOnceActive() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        JsonNode created = createCameraOnPlan(admin, upload(admin));
        UUID cameraId = UUID.fromString(created.path("targetId").asText());
        String token = created.path("ingestionToken").asText();
        UUID eventId = UUID.randomUUID();
        var detection = post("/api/detection-events")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"eventId":"%s","situationId":"%s","cameraId":"%s","kind":"INICIO","sequence":1,
                         "detectionType":"SMOKE","priority":"HIGH","detectedAt":"2026-01-01T10:00:00Z"}
                        """.formatted(eventId, UUID.randomUUID(), cameraId));

        mockMvc.perform(detection).andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/cameras/{id}/status", cameraId).session(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ingestionToken").doesNotHaveJsonPath());
        mockMvc.perform(detection).andExpect(status().isCreated())
                .andExpect(jsonPath("$.eventId").value(eventId.toString()));
    }

    @Test
    void restoresArchivedPlansWithTheirPositionsAndAllowsReassignment() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID plan = upload(admin);
        mockMvc.perform(post(PLANS + "/{id}/cameras", plan).session(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"technicalReference":"Archived-plan camera","status":"INACTIVE"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.x").value(0.5))
                .andExpect(jsonPath("$.y").value(0.5));
        mockMvc.perform(delete(PLANS + "/{id}", plan).session(admin).with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get(PLANS + "/{id}", plan).session(admin))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(PLANS).param("archived", "true").session(admin))
                .andExpect(jsonPath("$[?(@.id == '%s')]".formatted(plan)).isNotEmpty());
        mockMvc.perform(put(PLANS + "/{id}/restoration", plan).session(admin).with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get(PLANS + "/{id}", plan).session(admin))
                .andExpect(jsonPath("$.cameras.length()").value(1));
        publish(admin, floor(admin), plan).andExpect(status().isOk());
    }

    private JsonNode createCameraOnPlan(MockHttpSession admin, UUID plan) throws Exception {
        var response = mockMvc.perform(post(PLANS + "/{id}/cameras", plan).session(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"technicalReference":"Plan camera","status":"INACTIVE"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.x").value(0.5))
                .andExpect(jsonPath("$.y").value(0.5))
                .andReturn().getResponse();
        return objectMapper.readTree(response.getContentAsString());
    }

    private UUID floor(MockHttpSession admin) throws Exception {
        return createdId(mockMvc.perform(post(FLOORS).session(admin).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Test floor\"}")));
    }

    private UUID upload(MockHttpSession admin) throws Exception {
        var image = new MockMultipartFile("image", "plan.png", MediaType.IMAGE_PNG_VALUE, sampleImage());
        return createdId(mockMvc.perform(multipart(PLANS).file(image).param("name", "Test plan")
                .session(admin).with(csrf())));
    }

    private static UUID createdId(ResultActions response) throws Exception {
        String location = response.andExpect(status().isCreated()).andReturn().getResponse().getHeader("Location");
        assertNotNull(location);
        return UUID.fromString(location.substring(location.lastIndexOf('/') + 1));
    }

    private ResultActions place(MockHttpSession admin, UUID plan, String target, UUID id, String json) throws Exception {
        return mockMvc.perform(put(PLANS + "/{id}/" + target + "/{target}", plan, id).session(admin).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions publish(MockHttpSession session, UUID floor, UUID plan) throws Exception {
        return mockMvc.perform(put(FLOORS + "/{id}/plan", floor).session(session).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"planId\":\"%s\",\"positionsReviewed\":true}".formatted(plan)));
    }

    private MockHttpSession login(UserRole role) throws Exception {
        UUID id = UUID.randomUUID();
        String email = id + "@example.com";
        Instant now = Instant.now();
        users.save(new User(id, "Floor Plan Test", email, passwords.encode(PASSWORD),
                role, ActivationStatus.ACTIVATED, true, now, now));
        return (MockHttpSession) mockMvc.perform(post("/api/auth/login").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
    }

    private static byte[] sampleImage() throws Exception {
        var output = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", output);
        return output.toByteArray();
    }
}
