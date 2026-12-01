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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
    private final List<UUID> zoneIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        for (UUID id : userIds) {
            jdbc.sql("DELETE FROM audit_events WHERE actor_user_id = :id").param("id", id).update();
        }
        for (UUID id : zoneIds) {
            jdbc.sql("DELETE FROM zones WHERE id = :id").param("id", id).update();
        }
        for (UUID id : userIds) {
            jdbc.sql("DELETE FROM users WHERE id = :id").param("id", id).update();
        }
    }

    @Test
    void shouldRestrictReadsAndWritesByRoleAndRequireCsrf() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        MockHttpSession manager = login(UserRole.MANAGER);
        MockHttpSession officer = login(UserRole.FIELD_OFFICER);
        UUID id = createZone(admin);

        mockMvc.perform(get(ZONES)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(ZONES + "/{id}", id)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(ZONES).session(officer)).andExpect(status().isForbidden());
        mockMvc.perform(get(ZONES + "/{id}", id).session(officer)).andExpect(status().isForbidden());
        mockMvc.perform(get(ZONES).session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem(id.toString())));
        mockMvc.perform(get(ZONES + "/{id}", id).session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        for (MockHttpServletRequestBuilder request : List.of(
                withName(post(ZONES), "South stand"),
                withName(put(ZONES + "/{id}", id), "South stand"),
                put(ZONES + "/{id}/deactivation", id))) {
            mockMvc.perform(request.with(csrf())).andExpect(status().isUnauthorized());
            mockMvc.perform(request.session(manager)).andExpect(status().isForbidden());
            mockMvc.perform(request.session(officer)).andExpect(status().isForbidden());
        }
        mockMvc.perform(put(ZONES + "/{id}/deactivation", id).session(admin)).andExpect(status().isForbidden());

        mockMvc.perform(get(ZONES + "/{id}", id).session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("North stand"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
        assertEquals(1L, jdbc.sql("SELECT count(*) FROM audit_events WHERE subject_zone_id = :id")
                .param("id", id).query(Long.class).single());
    }

    @Test
    void shouldPersistZoneAndAuditItsLifecycleOncePerChange() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID adminId = userIds.getFirst();
        UUID id = createZone(admin);

        for (int attempt = 0; attempt < 2; attempt++) {
            mockMvc.perform(withName(put(ZONES + "/{id}", id), "West stand").session(admin).with(csrf()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.name").value("West stand"));
        }
        for (int attempt = 0; attempt < 2; attempt++) {
            mockMvc.perform(put(ZONES + "/{id}/deactivation", id).session(admin).with(csrf()))
                    .andExpect(status().isNoContent());
        }

        MockHttpSession manager = login(UserRole.MANAGER);
        mockMvc.perform(get(ZONES + "/{id}", id).session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.name").value("West stand"))
                .andExpect(jsonPath("$.status").value("INACTIVE"));
        mockMvc.perform(get(ZONES).session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem(id.toString())));

        assertEquals("West stand:INACTIVE", jdbc.sql("SELECT name || ':' || status FROM zones WHERE id = :id")
                .param("id", id).query(String.class).single());
        List<String> events = jdbc.sql("""
                SELECT concat_ws(':', event_type, details ->> 'previousName', details ->> 'name',
                                 details ->> 'previousStatus', details ->> 'status')
                FROM audit_events
                WHERE subject_zone_id = :zoneId AND actor_user_id = :actorId
                  AND subject_user_id IS NULL AND occurred_at IS NOT NULL
                ORDER BY id
                """)
                .param("zoneId", id)
                .param("actorId", adminId)
                .query(String.class)
                .list();
        assertEquals(List.of("ZONE_CREATED:North stand:ACTIVE",
                "ZONE_UPDATED:North stand:West stand:ACTIVE:ACTIVE",
                "ZONE_DEACTIVATED:West stand:West stand:ACTIVE:INACTIVE"), events);
    }

    @Test
    void shouldRejectInvalidNamesAndReturnNotFoundForUnknownZones() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID id = UUID.randomUUID();

        mockMvc.perform(withName(post(ZONES), "   ").session(admin).with(csrf()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(withName(post(ZONES), "a".repeat(256)).session(admin).with(csrf()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(ZONES + "/{id}", id).session(admin)).andExpect(status().isNotFound());
        mockMvc.perform(withName(put(ZONES + "/{id}", id), "West stand").session(admin).with(csrf()))
                .andExpect(status().isNotFound());
        mockMvc.perform(put(ZONES + "/{id}/deactivation", id).session(admin).with(csrf()))
                .andExpect(status().isNotFound());

        assertEquals(0L, jdbc.sql("SELECT count(*) FROM audit_events WHERE actor_user_id = :id")
                .param("id", userIds.getFirst()).query(Long.class).single());
    }

    private UUID createZone(MockHttpSession admin) throws Exception {
        String location = mockMvc.perform(withName(post(ZONES), "  North stand  ").session(admin).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("North stand"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andReturn().getResponse().getHeader("Location");
        assertNotNull(location);
        UUID id = UUID.fromString(location.substring((ZONES + "/").length()));
        zoneIds.add(id);
        return id;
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

    private MockHttpServletRequestBuilder withName(MockHttpServletRequestBuilder request, String name) {
        return request.contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name":"%s"}
                        """.formatted(name));
    }
}
