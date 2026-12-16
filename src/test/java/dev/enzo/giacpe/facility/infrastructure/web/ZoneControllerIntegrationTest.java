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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class ZoneControllerIntegrationTest {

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

    @AfterEach
    void cleanUp() {
        for (UUID id : userIds) {
            jdbc.sql("DELETE FROM audit_events WHERE actor_user_id = :id").param("id", id).update();
        }
        for (UUID id : userIds) {
            jdbc.sql("DELETE FROM users WHERE id = :id").param("id", id).update();
        }
    }

    @Test
    void retiredZoneEndpointsRejectEvenGlobalAdministrators() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID id = UUID.randomUUID();

        mockMvc.perform(get(ZONES).session(admin)).andExpect(status().isForbidden());
        mockMvc.perform(get(ZONES + "/{id}", id).session(admin)).andExpect(status().isForbidden());
        mockMvc.perform(post(ZONES).session(admin).with(csrf())).andExpect(status().isForbidden());
        mockMvc.perform(put(ZONES + "/{id}", id).session(admin).with(csrf())).andExpect(status().isForbidden());
        mockMvc.perform(put(ZONES + "/{id}/deactivation", id).session(admin).with(csrf()))
                .andExpect(status().isForbidden());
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
}
