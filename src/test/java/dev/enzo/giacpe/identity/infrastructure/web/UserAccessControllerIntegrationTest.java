package dev.enzo.giacpe.identity.infrastructure.web;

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
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class UserAccessControllerIntegrationTest {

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
    private SessionRegistry sessionRegistry;

    @Autowired
    private AuthenticationManager authenticationManager;

    private static final String PLAN_PATH = "/api/users/{userId}/plan";

    private final List<UUID> userIds = new ArrayList<>();
    private final List<UUID> planIds = new ArrayList<>();

    @AfterEach
    void deleteTestData() {
        for (UUID userId : userIds) {
            jdbc.sql("DELETE FROM audit_events WHERE actor_user_id = :id OR subject_user_id = :id")
                    .param("id", userId)
                    .update();
        }
        for (UUID userId : userIds) {
            jdbc.sql("DELETE FROM users WHERE id = :id").param("id", userId).update();
        }
        for (UUID planId : planIds) {
            jdbc.sql("DELETE FROM plans WHERE id = :id").param("id", planId).update();
        }
    }

    private UUID createPlan() {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO plans (id, name, image_type, image_data)
                VALUES (:id, 'Test plan', 'image/png', decode('00', 'hex'))
                """)
                .param("id", id).update();
        planIds.add(id);
        return id;
    }

    private MockHttpServletRequestBuilder setPlan(UUID userId, UUID planId) {
        return put(PLAN_PATH, userId).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"planId":"%s"}
                        """.formatted(planId));
    }

    private List<PlanChange> planChanges(UUID userId) {
        return jdbc.sql("""
                SELECT actor_user_id, (details ->> 'previousPlanId')::uuid AS previous_plan_id,
                    (details ->> 'planId')::uuid AS plan_id
                FROM audit_events
                WHERE subject_user_id = :userId AND event_type = 'USER_PLAN_CHANGED'
                ORDER BY id
                """)
                .param("userId", userId)
                .query((row, index) -> new PlanChange(row.getObject("actor_user_id", UUID.class),
                        row.getObject("previous_plan_id", UUID.class), row.getObject("plan_id", UUID.class)))
                .list();
    }

    private record PlanChange(UUID actorId, UUID previousPlanId, UUID planId) {}

    @Test
    void archivesAnAccountWithoutDeletingItsHistoryOrLeavingAnActiveSession() throws Exception {
        User admin = createUser(UserRole.GLOBAL_ADMIN);
        User manager = createUser(UserRole.MANAGER);
        User officer = createUser(UserRole.FIELD_OFFICER);
        MockHttpSession adminSession = login(admin);
        MockHttpSession officerSession = login(officer);
        String path = "/api/users/{id}";

        mockMvc.perform(delete(path, officer.getUserId()).session(login(manager)).with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete(path, officer.getUserId()).session(adminSession).with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/auth/me").session(officerSession)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/users").session(adminSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '%s')]", officer.getUserId()).isEmpty());
        assertEquals(List.of("USER_DEACTIVATED", "USER_ARCHIVED"), auditTypes(officer));
        assertEquals(true, jdbc.sql("SELECT archived AND NOT enabled FROM users WHERE id = :id")
                .param("id", officer.getUserId()).query(Boolean.class).single());
    }

    @Test
    void shouldListOnlyActiveFieldOfficersWithTheirPlanForBothAuthorizedRoles() throws Exception {
        User admin = createUser(UserRole.GLOBAL_ADMIN);
        User manager = createUser(UserRole.MANAGER);
        User assigned = createUser(UserRole.FIELD_OFFICER);
        User unassigned = createUser(UserRole.FIELD_OFFICER);
        User inactive = createUser(UserRole.FIELD_OFFICER);
        MockHttpSession adminSession = login(admin);
        MockHttpSession managerSession = login(manager);
        UUID planId = createPlan();
        String path = "/api/users/field-officers";

        mockMvc.perform(setPlan(assigned.getUserId(), planId).session(managerSession).with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(changeRequest(inactive, UserRole.FIELD_OFFICER, false).session(adminSession).with(csrf()))
                .andExpect(status().isNoContent());

        JsonMapper json = new JsonMapper();
        for (MockHttpSession session : List.of(adminSession, managerSession)) {
            String body = mockMvc.perform(get(path).session(session))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            JsonNode options = json.readTree(body);
            assertTrue(options.isArray());
            assertTrue(options.valueStream().anyMatch(json.readTree("""
                    {"id":"%s","name":"Test User","planId":"%s"}
                    """.formatted(assigned.getUserId(), planId))::equals));
            assertTrue(options.valueStream().anyMatch(json.readTree("""
                    {"id":"%s","name":"Test User","planId":null}
                    """.formatted(unassigned.getUserId()))::equals));
            List<String> ids = options.valueStream().map(option -> option.path("id").asString()).toList();
            assertFalse(ids.contains(inactive.getUserId().toString()));
            assertFalse(ids.contains(manager.getUserId().toString()));
            assertFalse(ids.contains(admin.getUserId().toString()));
        }

        mockMvc.perform(get(path)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(path).session(login(unassigned))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/users").session(managerSession)).andExpect(status().isForbidden());
    }

    @Test
    void shouldAssignReplaceAndRemovePlanWithAudit() throws Exception {
        User manager = createUser(UserRole.MANAGER);
        User admin = createUser(UserRole.GLOBAL_ADMIN);
        UUID officerId = createUser(UserRole.FIELD_OFFICER).getUserId();
        UUID anotherOfficerId = createUser(UserRole.FIELD_OFFICER).getUserId();
        MockHttpSession managerSession = login(manager);
        MockHttpSession adminSession = login(admin);
        UUID firstPlanId = createPlan();
        UUID secondPlanId = createPlan();

        mockMvc.perform(get(PLAN_PATH, officerId).session(managerSession))
                .andExpect(status().isOk()).andExpect(jsonPath("$.planId").isEmpty());
        mockMvc.perform(setPlan(officerId, firstPlanId).session(managerSession).with(csrf()))
                .andExpect(status().isNoContent());
        assertListedPlan(managerSession, officerId, firstPlanId);
        mockMvc.perform(get(PLAN_PATH, officerId).session(managerSession))
                .andExpect(status().isOk()).andExpect(jsonPath("$.planId").value(firstPlanId.toString()));
        mockMvc.perform(setPlan(anotherOfficerId, firstPlanId).session(adminSession).with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(setPlan(officerId, firstPlanId).session(adminSession).with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/plans/{id}", firstPlanId).session(adminSession).with(csrf()))
                .andExpect(status().isConflict());
        mockMvc.perform(get("/api/users/{id}/primary-zone", officerId).session(adminSession))
                .andExpect(status().isForbidden());
        mockMvc.perform(setPlan(officerId, secondPlanId).session(adminSession).with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get(PLAN_PATH, officerId).session(managerSession))
                .andExpect(status().isOk()).andExpect(jsonPath("$.planId").value(secondPlanId.toString()));
        assertListedPlan(managerSession, officerId, secondPlanId);
        mockMvc.perform(delete(PLAN_PATH, officerId).session(managerSession).with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete(PLAN_PATH, officerId).session(adminSession).with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get(PLAN_PATH, officerId).session(adminSession))
                .andExpect(status().isOk()).andExpect(jsonPath("$.planId").isEmpty());
        mockMvc.perform(get(PLAN_PATH, anotherOfficerId).session(managerSession))
                .andExpect(status().isOk()).andExpect(jsonPath("$.planId").value(firstPlanId.toString()));

        assertListedPlan(managerSession, officerId, null);
        assertEquals(List.of(
                new PlanChange(manager.getUserId(), null, firstPlanId),
                new PlanChange(admin.getUserId(), firstPlanId, secondPlanId),
                new PlanChange(manager.getUserId(), secondPlanId, null)), planChanges(officerId));
    }

    private void assertListedPlan(MockHttpSession session, UUID officerId, UUID planId) throws Exception {
        String body = mockMvc.perform(get("/api/users/field-officers").session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var officer = new JsonMapper().readTree(body).valueStream()
                .filter(row -> officerId.toString().equals(row.path("id").asString())).findFirst().orElseThrow();
        assertTrue(officer.has("planId"));
        if (planId == null) assertTrue(officer.get("planId").isNull());
        else assertEquals(planId.toString(), officer.get("planId").asString());
    }

    @Test
    void shouldRejectUnauthorizedAndInvalidPlanChanges() throws Exception {
        User manager = createUser(UserRole.MANAGER);
        User officer = createUser(UserRole.FIELD_OFFICER);
        UUID officerId = officer.getUserId();
        UUID planId = createPlan();
        MockHttpSession managerSession = login(manager);
        MockHttpSession officerSession = login(officer);

        mockMvc.perform(setPlan(officerId, planId).with(csrf()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(setPlan(officerId, planId).session(officerSession).with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete(PLAN_PATH, officerId).session(officerSession).with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(setPlan(officerId, planId).session(managerSession))
                .andExpect(status().isForbidden());
        mockMvc.perform(setPlan(manager.getUserId(), planId).session(managerSession).with(csrf()))
                .andExpect(status().isConflict());
        mockMvc.perform(setPlan(UUID.randomUUID(), planId).session(managerSession).with(csrf()))
                .andExpect(status().isNotFound());
        mockMvc.perform(setPlan(officerId, UUID.randomUUID()).session(managerSession).with(csrf()))
                .andExpect(status().isNotFound())
                .andExpect(status().reason("Plan not found"));
        mockMvc.perform(put(PLAN_PATH, officerId).session(managerSession).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        assertTrue(planChanges(officerId).isEmpty());
    }

    @Test
    void shouldAuditRemovalWhenAnOfficerChangesRole() throws Exception {
        User admin = createUser(UserRole.GLOBAL_ADMIN);
        User officer = createUser(UserRole.FIELD_OFFICER);
        MockHttpSession adminSession = login(admin);
        UUID planId = createPlan();

        mockMvc.perform(setPlan(officer.getUserId(), planId).session(adminSession).with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(changeRequest(officer, UserRole.MANAGER, true).session(adminSession).with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(changeRequest(officer, UserRole.FIELD_OFFICER, true).session(adminSession).with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get(PLAN_PATH, officer.getUserId()).session(adminSession))
                .andExpect(status().isOk()).andExpect(jsonPath("$.planId").isEmpty());
        assertEquals(List.of(new PlanChange(admin.getUserId(), null, planId),
                new PlanChange(admin.getUserId(), planId, null)), planChanges(officer.getUserId()));
    }

    private List<String> auditTypes(User user) {
        return jdbc.sql("SELECT event_type FROM audit_events WHERE subject_user_id = :id ORDER BY id")
                .param("id", user.getUserId())
                .query(String.class)
                .list();
    }

    private User createUser(UserRole role) {
        UUID id = UUID.randomUUID();
        Instant now = Instant.now();
        User user = users.save(new User(id, "Test User", id + "@example.com",
                passwordEncoder.encode(PASSWORD), role, ActivationStatus.ACTIVATED, true, now, now));
        userIds.add(id);
        return user;
    }

    private MockHttpSession login(User user) throws Exception {
        MockHttpSession session = (MockHttpSession) mockMvc.perform(loginRequest(user))
                .andExpect(status().isOk())
                .andReturn().getRequest().getSession(false);
        assertNotNull(session);
        return session;
    }

    private MockHttpServletRequestBuilder loginRequest(User user) {
        return post("/api/auth/login").with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email":"%s","password":"%s"}
                        """.formatted(user.getEmail(), PASSWORD));
    }

    private MockHttpServletRequestBuilder changeRequest(User user, UserRole role, boolean enabled) {
        return put("/api/users/{userId}/access", user.getUserId()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"role":"%s","enabled":%s}
                        """.formatted(role, enabled));
    }

    @Test
    void shouldRequireGlobalAdminAndCsrfToChangeAccess() throws Exception {
        User admin = createUser(UserRole.GLOBAL_ADMIN);
        User manager = createUser(UserRole.MANAGER);
        User officer = createUser(UserRole.FIELD_OFFICER);

        mockMvc.perform(changeRequest(officer, UserRole.MANAGER, true).with(csrf()))
                .andExpect(status().isUnauthorized());
        for (User user : List.of(manager, officer)) {
            mockMvc.perform(changeRequest(officer, UserRole.MANAGER, true).session(login(user)).with(csrf()))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(changeRequest(officer, UserRole.MANAGER, true).session(login(admin)))
                .andExpect(status().isForbidden());

        assertEquals(UserRole.FIELD_OFFICER, users.findById(officer.getUserId()).orElseThrow().getUserRole());
        assertTrue(auditTypes(officer).isEmpty());
    }

    @Test
    void shouldAuditChangesAndRevokeSessionsAfterChangingRoleOrDisabling() throws Exception {
        User admin = createUser(UserRole.GLOBAL_ADMIN);
        User officer = createUser(UserRole.FIELD_OFFICER);
        MockHttpSession adminSession = login(admin);
        MockHttpSession firstSession = login(officer);
        MockHttpSession secondSession = login(officer);

        mockMvc.perform(changeRequest(officer, UserRole.MANAGER, true).session(adminSession).with(csrf()))
                .andExpect(status().isNoContent());
        for (MockHttpSession session : List.of(firstSession, secondSession)) {
            assertTrue(sessionRegistry.getSessionInformation(session.getId()).isExpired());
            mockMvc.perform(get("/api/auth/me").session(session)).andExpect(status().isUnauthorized());
        }

        MockHttpSession managerSession = login(officer);
        mockMvc.perform(get("/api/auth/me").session(managerSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles[0]").value("ROLE_MANAGER"));

        mockMvc.perform(changeRequest(officer, UserRole.MANAGER, false).session(adminSession).with(csrf()))
                .andExpect(status().isNoContent());
        assertTrue(sessionRegistry.getSessionInformation(managerSession.getId()).isExpired());
        mockMvc.perform(get("/api/auth/me").session(managerSession)).andExpect(status().isUnauthorized());
        mockMvc.perform(loginRequest(officer)).andExpect(status().isUnauthorized());

        mockMvc.perform(changeRequest(officer, UserRole.MANAGER, true).session(adminSession).with(csrf()))
                .andExpect(status().isNoContent());
        login(officer);

        List<String> transitions = jdbc.sql("""
                SELECT event_type || ':' || (details ->> 'previousRole') || ':' || (details ->> 'requestedRole')
                    || ':' || (details ->> 'previousEnabled') || ':' || (details ->> 'requestedEnabled')
                FROM audit_events
                WHERE actor_user_id = :actorId AND subject_user_id = :subjectId
                ORDER BY id
                """)
                .param("actorId", admin.getUserId())
                .param("subjectId", officer.getUserId())
                .query(String.class)
                .list();
        assertEquals(List.of("USER_ACCESS_CHANGED:FIELD_OFFICER:MANAGER:true:true",
                "USER_DEACTIVATED:MANAGER:MANAGER:true:false",
                "USER_ACCESS_CHANGED:MANAGER:MANAGER:false:true"), transitions);
    }

    @Test
    void shouldPreserveTheAccountAndAuditDeactivationOnlyOnce() throws Exception {
        User admin = createUser(UserRole.GLOBAL_ADMIN);
        User officer = createUser(UserRole.FIELD_OFFICER);
        MockHttpSession session = login(admin);
        UUID officerId = officer.getUserId();
        UUID planId = createPlan();
        mockMvc.perform(setPlan(officerId, planId).session(session).with(csrf()))
                .andExpect(status().isNoContent());
        User before = users.findById(officer.getUserId()).orElseThrow();

        mockMvc.perform(changeRequest(officer, UserRole.FIELD_OFFICER, false).session(session).with(csrf()))
                .andExpect(status().isNoContent());
        User deactivated = users.findById(officer.getUserId()).orElseThrow();

        mockMvc.perform(changeRequest(officer, UserRole.FIELD_OFFICER, false).session(session).with(csrf()))
                .andExpect(status().isNoContent());
        User afterRetry = users.findById(officer.getUserId()).orElseThrow();

        assertFalse(afterRetry.isEnabled());
        assertEquals(officer.getEmail(), afterRetry.getEmail());
        assertEquals(before.getCreatedAt(), afterRetry.getCreatedAt());
        assertEquals(deactivated.getUpdatedAt(), afterRetry.getUpdatedAt());
        mockMvc.perform(setPlan(officerId, planId).session(session).with(csrf()))
                .andExpect(status().isConflict());
        mockMvc.perform(get(PLAN_PATH, officerId).session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.planId").isEmpty());
        assertEquals(List.of("USER_PLAN_CHANGED", "USER_PLAN_CHANGED", "USER_DEACTIVATED"),
                auditTypes(officer));
        assertEquals(List.of(new PlanChange(admin.getUserId(), null, planId),
                new PlanChange(admin.getUserId(), planId, null)), planChanges(officerId));
    }

    @Test
    void shouldRejectSessionRegisteredAfterAccessWasRevokedAndRestored() throws Exception {
        User admin = createUser(UserRole.GLOBAL_ADMIN);
        User officer = createUser(UserRole.FIELD_OFFICER);
        MockHttpSession adminSession = login(admin);
        var authentication = authenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(officer.getEmail(), PASSWORD));

        mockMvc.perform(changeRequest(officer, UserRole.FIELD_OFFICER, false).session(adminSession).with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(changeRequest(officer, UserRole.FIELD_OFFICER, true).session(adminSession).with(csrf()))
                .andExpect(status().isNoContent());

        MockHttpSession lateSession = new MockHttpSession();
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        lateSession.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);
        sessionRegistry.registerNewSession(lateSession.getId(), authentication.getPrincipal());

        mockMvc.perform(get("/api/auth/me").session(lateSession)).andExpect(status().isUnauthorized());
        assertTrue(lateSession.isInvalid());
        mockMvc.perform(get("/api/auth/me").session(login(officer))).andExpect(status().isOk());
    }

    @Test
    void shouldRejectAndAuditBothWaysOfRemovingTheLastActiveAdmin() throws Exception {
        User admin = createUser(UserRole.GLOBAL_ADMIN);
        MockHttpSession session = login(admin);

        mockMvc.perform(changeRequest(admin, UserRole.MANAGER, true).session(session).with(csrf()))
                .andExpect(status().isConflict());
        mockMvc.perform(changeRequest(admin, UserRole.GLOBAL_ADMIN, false).session(session).with(csrf()))
                .andExpect(status().isConflict());

        assertTrue(users.findById(admin.getUserId()).orElseThrow().isActiveGlobalAdmin());
        assertEquals(List.of("LAST_GLOBAL_ADMIN_CHANGE_REJECTED",
                "LAST_GLOBAL_ADMIN_CHANGE_REJECTED"), auditTypes(admin));
    }

    @Test
    void shouldKeepOneActiveAdminWhenTwoAdminsRemoveTheirOwnAccessConcurrently() throws Exception {
        User first = createUser(UserRole.GLOBAL_ADMIN);
        User second = createUser(UserRole.GLOBAL_ADMIN);
        MockHttpSession firstSession = login(first);
        MockHttpSession secondSession = login(second);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var demotion = executor.submit(() -> {
                ready.countDown();
                assertTrue(start.await(10, TimeUnit.SECONDS));
                return mockMvc.perform(changeRequest(first, UserRole.MANAGER, true)
                                .session(firstSession).with(csrf()))
                        .andReturn().getResponse().getStatus();
            });
            var deactivation = executor.submit(() -> {
                ready.countDown();
                assertTrue(start.await(10, TimeUnit.SECONDS));
                return mockMvc.perform(changeRequest(second, UserRole.GLOBAL_ADMIN, false)
                                .session(secondSession).with(csrf()))
                        .andReturn().getResponse().getStatus();
            });

            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            List<Integer> statuses = List.of(demotion.get(10, TimeUnit.SECONDS),
                    deactivation.get(10, TimeUnit.SECONDS));
            assertEquals(List.of(204, 409), statuses.stream().sorted().toList());
        }

        assertNotEquals(users.findById(first.getUserId()).orElseThrow().isActiveGlobalAdmin(),
                users.findById(second.getUserId()).orElseThrow().isActiveGlobalAdmin());
        List<String> events = new ArrayList<>(auditTypes(first));
        events.addAll(auditTypes(second));
        String expectedChange = users.findById(second.getUserId()).orElseThrow().isEnabled()
                ? "USER_ACCESS_CHANGED"
                : "USER_DEACTIVATED";
        assertEquals(List.of("LAST_GLOBAL_ADMIN_CHANGE_REJECTED", expectedChange),
                events.stream().sorted().toList());
    }
}
