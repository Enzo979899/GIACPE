package dev.enzo.giacpe.identity.infrastructure.web;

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
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
class UserListControllerIntegrationTest {

    private static final String PASSWORD = "SecurePassword123!";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void shouldListPendingActiveAndDisabledAccountsWithOnlyPublicFields() throws Exception {
        User admin = createActivatedUser("Admin", UserRole.GLOBAL_ADMIN, true);
        User active = createActivatedUser("Manager", UserRole.MANAGER, true);
        User disabled = createActivatedUser("Disabled Officer", UserRole.FIELD_OFFICER, false);
        User pending = users.save(User.createPending("Pending Officer",
                UUID.randomUUID() + "@example.com", UserRole.FIELD_OFFICER, Instant.now()));

        var response = mockMvc.perform(get("/api/users").session(login(admin)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn().getResponse();

        JsonNode accounts = objectMapper.readTree(response.getContentAsString());
        assertTrue(accounts.isArray());
        assertAccount(accounts, admin, "GLOBAL_ADMIN", "ACTIVATED", true);
        assertAccount(accounts, active, "MANAGER", "ACTIVATED", true);
        assertAccount(accounts, disabled, "FIELD_OFFICER", "ACTIVATED", false);
        assertAccount(accounts, pending, "FIELD_OFFICER", "PENDING", false);
    }

    @Test
    void shouldRejectAuthenticatedUsersWithoutTheGlobalAdminRole() throws Exception {
        for (UserRole role : List.of(UserRole.MANAGER, UserRole.FIELD_OFFICER)) {
            User user = createActivatedUser("Test User", role, true);
            mockMvc.perform(get("/api/users").session(login(user)))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void shouldRejectUserListingWithoutAnAuthenticatedSession() throws Exception {
        mockMvc.perform(get("/api/users")).andExpect(status().isUnauthorized());
    }

    private void assertAccount(JsonNode accounts, User user, String role, String activationStatus,
                               boolean enabled) {
        JsonNode expected = objectMapper.createObjectNode()
                .put("id", user.getUserId().toString())
                .put("name", user.getName())
                .put("email", user.getEmail())
                .put("role", role)
                .put("activationStatus", activationStatus)
                .put("enabled", enabled);

        for (JsonNode account : accounts) {
            if (account.path("id").asText().equals(user.getUserId().toString())) {
                assertEquals(expected, account);
                return;
            }
        }

        fail("Missing account " + user.getUserId());
    }

    private User createActivatedUser(String name, UserRole role, boolean enabled) {
        UUID id = UUID.randomUUID();
        Instant now = Instant.now();

        return users.save(new User(id, name, id + "@example.com", passwordEncoder.encode(PASSWORD),
                role, ActivationStatus.ACTIVATED, enabled, now, now));
    }

    private MockHttpSession login(User user) throws Exception {
        var result = mockMvc.perform(post("/api/auth/login").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(user.getEmail(), PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();

        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        assertNotNull(session);
        return session;
    }
}
