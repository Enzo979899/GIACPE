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
import java.util.HexFormat;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
class PlanControllerIntegrationTest {

    private static final String PLANS = "/api/plans";
    private static final String PASSWORD = "SecurePassword123!";

    @Autowired MockMvc mockMvc;
    @Autowired JdbcClient jdbc;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwords;
    @Autowired ObjectMapper objectMapper;

    @Test
    void createsIndependentPlansAndActivatesSeveralAtOnce() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        MockHttpSession manager = login(UserRole.MANAGER);
        UUID first = upload(admin, "First plan");
        UUID second = upload(admin, "Second plan");

        mockMvc.perform(get(PLANS).session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '%s')].enabled".formatted(first)).value(false))
                .andExpect(jsonPath("$[?(@.id == '%s')].planId".formatted(first)).doesNotExist());
        mockMvc.perform(put(PLANS + "/{id}/activation", first).session(admin).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true));
        mockMvc.perform(put(PLANS + "/{id}/activation", second).session(admin).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true));
        mockMvc.perform(get(PLANS).param("activeOnly", "true").session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '%s')]".formatted(first)).isNotEmpty())
                .andExpect(jsonPath("$[?(@.id == '%s')]".formatted(second)).isNotEmpty());
        mockMvc.perform(put(PLANS + "/{id}/deactivation", first).session(admin).with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get(PLANS).param("activeOnly", "true").session(manager))
                .andExpect(jsonPath("$[?(@.id == '%s')]".formatted(first)).isEmpty())
                .andExpect(jsonPath("$[?(@.id == '%s')]".formatted(second)).isNotEmpty());
    }

    @Test
    void preservesPositionsAndPreventsCameraConflictsBetweenActivePlans() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID first = upload(admin, "First plan");
        UUID second = upload(admin, "Second plan");
        JsonNode created = createCameraOnPlan(admin, first, "shared-camera");
        UUID camera = UUID.fromString(created.path("targetId").asText());

        mockMvc.perform(get("/api/cameras").param("unassigned", "true").session(admin))
                .andExpect(jsonPath("$[?(@.id == '%s')]".formatted(camera)).isEmpty());
        place(admin, second, camera, "{\"x\":0.25,\"y\":0.75}").andExpect(status().isConflict());
        mockMvc.perform(get(PLANS + "/{id}", second).session(admin))
                .andExpect(jsonPath("$.cameras.length()").value(0));
        mockMvc.perform(put(PLANS + "/{id}/activation", first).session(admin).with(csrf()))
                .andExpect(status().isOk());
        mockMvc.perform(put(PLANS + "/{id}/activation", second).session(admin).with(csrf()))
                .andExpect(status().isOk());
        place(admin, second, camera, "{\"x\":0.25,\"y\":0.75}").andExpect(status().isConflict());
        mockMvc.perform(delete(PLANS + "/{id}/cameras/{camera}", first, camera)
                        .session(admin).with(csrf()))
                .andExpect(status().isConflict());
        mockMvc.perform(put(PLANS + "/{id}/deactivation", first).session(admin).with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete(PLANS + "/{id}/cameras/{camera}", first, camera)
                        .session(admin).with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/cameras").param("unassigned", "true").session(admin))
                .andExpect(jsonPath("$[?(@.id == '%s')]".formatted(camera)).isNotEmpty());
        place(admin, second, camera, "{\"x\":0.25,\"y\":0.75}").andExpect(status().isOk());
    }

    @Test
    void archivesAndRestoresPlansWithoutLosingPositions() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID plan = upload(admin, "Archived plan");
        createCameraOnPlan(admin, plan, "archived-plan-camera");

        mockMvc.perform(delete(PLANS + "/{id}", plan).session(admin).with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get(PLANS + "/{id}", plan).session(admin)).andExpect(status().isNotFound());
        mockMvc.perform(get(PLANS).param("archived", "true").session(admin))
                .andExpect(jsonPath("$[?(@.id == '%s')]".formatted(plan)).isNotEmpty());
        mockMvc.perform(put(PLANS + "/{id}/restoration", plan).session(admin).with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get(PLANS + "/{id}", plan).session(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.cameras.length()").value(1));
    }

    @Test
    void returnsIngestionTokenOnlyWhenCreatingCameraFromAPlan() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID plan = upload(admin, "Token plan");
        JsonNode created = createCameraOnPlan(admin, plan, "plan-token-camera");
        UUID cameraId = UUID.fromString(created.path("targetId").asText());
        String token = created.path("ingestionToken").asText();
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(token.getBytes(StandardCharsets.US_ASCII)));

        assertEquals(hash, jdbc.sql("SELECT ingestion_token_hash FROM cameras WHERE id = :id")
                .param("id", cameraId).query(String.class).single());
        mockMvc.perform(get(PLANS + "/{id}", plan).session(admin))
                .andExpect(jsonPath("$.cameras[0].ingestionToken").doesNotHaveJsonPath());
    }

    private JsonNode createCameraOnPlan(MockHttpSession admin, UUID plan, String reference) throws Exception {
        var response = mockMvc.perform(post(PLANS + "/{id}/cameras", plan).session(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"technicalReference\":\"%s\",\"status\":\"INACTIVE\"}".formatted(reference)))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.x").value(0.5))
                .andExpect(jsonPath("$.y").value(0.5))
                .andReturn().getResponse();
        return objectMapper.readTree(response.getContentAsString());
    }

    private ResultActions place(MockHttpSession admin, UUID plan, UUID camera, String json) throws Exception {
        return mockMvc.perform(put(PLANS + "/{id}/cameras/{camera}", plan, camera)
                .session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private UUID upload(MockHttpSession admin, String name) throws Exception {
        var image = new MockMultipartFile("image", "plan.png", MediaType.IMAGE_PNG_VALUE, sampleImage());
        return createdId(mockMvc.perform(multipart(PLANS).file(image).param("name", name)
                .session(admin).with(csrf())));
    }

    private static UUID createdId(ResultActions response) throws Exception {
        String location = response.andExpect(status().isCreated()).andReturn().getResponse().getHeader("Location");
        assertNotNull(location);
        return UUID.fromString(location.substring(location.lastIndexOf('/') + 1));
    }

    private MockHttpSession login(UserRole role) throws Exception {
        UUID id = UUID.randomUUID();
        String email = id + "@example.com";
        Instant now = Instant.now();
        users.save(new User(id, "Plan Test", email, passwords.encode(PASSWORD), role,
                ActivationStatus.ACTIVATED, true, now, now));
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
