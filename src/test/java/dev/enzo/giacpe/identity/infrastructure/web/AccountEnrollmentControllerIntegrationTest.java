package dev.enzo.giacpe.identity.infrastructure.web;

import dev.enzo.giacpe.TestcontainersConfiguration;
import dev.enzo.giacpe.identity.application.port.ActivationInvitationEmail;
import dev.enzo.giacpe.identity.application.port.ActivationInvitationEmail.DeliveryFailedException;
import dev.enzo.giacpe.identity.domain.model.ActivationStatus;
import dev.enzo.giacpe.identity.domain.model.User;
import dev.enzo.giacpe.identity.domain.model.UserRole;
import dev.enzo.giacpe.identity.domain.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
@ExtendWith(OutputCaptureExtension.class)
class AccountEnrollmentControllerIntegrationTest {

    private static final String PASSWORD = "SecurePassword123!";
    private static final String PREAUTHORIZATIONS = "/api/users/preauthorizations";
    private static final String ACTIVATION = "/api/users/activation";
    private static final String RENEWAL = "/api/users/{userId}/activation-invitation/renew";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private ActivationInvitationEmail invitationEmail;

    private Invitation preauthorize(MockHttpSession session, String email) throws Exception {
        var response = mockMvc.perform(preauthorizationRequest(email).session(session).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn()
                .getResponse();
        return readInvitation(response.getContentAsString());
    }

    private Invitation readInvitation(String responseBody) throws Exception {
        var json = objectMapper.readTree(responseBody);
        URI activationUrl = URI.create(json.get("activationUrl").asText());
        String fragment = activationUrl.getFragment();
        assertNotNull(fragment);
        assertTrue(fragment.startsWith("token="));
        String token = fragment.substring("token=".length());
        assertTrue(token.matches("[A-Za-z0-9_-]{43}"));

        return new Invitation(UUID.fromString(json.get("userId").asText()), token,
                OffsetDateTime.parse(json.get("expiresAt").asText()), activationUrl);
    }

    private List<AuditEvent> auditEvents(UUID userId) {
        return jdbc.sql("""
                SELECT event_type, actor_user_id
                FROM audit_events
                WHERE subject_user_id = :userId
                  AND occurred_at IS NOT NULL
                ORDER BY id
                """)
                .param("userId", userId)
                .query((row, index) -> new AuditEvent(row.getString("event_type"),
                        row.getObject("actor_user_id", UUID.class)))
                .list();
    }

    private User createActiveUser(UserRole role) {
        Instant now = Instant.now();
        return userRepository.save(new User(UUID.randomUUID(), "Test User", uniqueEmail(),
                passwordEncoder.encode(PASSWORD), role, ActivationStatus.ACTIVATED, true, now, now));
    }

    private MockHttpSession login(String email) throws Exception {
        var result = mockMvc.perform(loginRequest(email))
                .andExpect(status().isOk())
                .andReturn();
        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        assertNotNull(session);
        return session;
    }

    private MockHttpServletRequestBuilder loginRequest(String email) {
        return post("/api/auth/login")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email":"%s","password":"%s"}
                        """.formatted(email, PASSWORD));
    }

    private MockHttpServletRequestBuilder preauthorizationRequest(String email) {
        return post(PREAUTHORIZATIONS)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name":"Test User","email":"%s","role":"FIELD_OFFICER"}
                        """.formatted(email));
    }

    private MockHttpServletRequestBuilder activationRequest(String token) {
        return activationRequest(token, PASSWORD);
    }

    private MockHttpServletRequestBuilder activationRequest(String token, String password) {
        return post(ACTIVATION)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"token":"%s","password":"%s"}
                        """.formatted(token, password));
    }

    private String uniqueEmail() {
        return "enrollment-" + UUID.randomUUID() + "@example.com";
    }

    private record Invitation(UUID userId, String token, OffsetDateTime expiresAt, URI activationUrl) {}

    private record AuditEvent(String type, UUID actorId) {}

    @ParameterizedTest
    @ValueSource(ints = {8, 36})
    void shouldAcceptPasswordLengthBoundariesWithoutConsumingInvitationOnInvalidPassword(int length) throws Exception {
        User admin = createActiveUser(UserRole.GLOBAL_ADMIN);
        Invitation invitation = preauthorize(login(admin.getEmail()), uniqueEmail());

        for (String invalidPassword : List.of("a".repeat(7), "ñ".repeat(37), "€".repeat(25), "válid123😀", "válid1231️⃣")) {
            mockMvc.perform(activationRequest(invitation.token(), invalidPassword).with(csrf()))
                    .andExpect(status().isBadRequest());
        }

        String validPassword = length == 36 ? "ñ".repeat(length) : "áñ12#*€7";
        mockMvc.perform(activationRequest(invitation.token(), validPassword).with(csrf()))
                .andExpect(status().isNoContent());
    }

    @Test
    void shouldPreauthorizeActivateLoginAndLogoutWithAuditEvents() throws Exception {
        User admin = createActiveUser(UserRole.GLOBAL_ADMIN);
        String email = uniqueEmail();
        Invitation invitation = preauthorize(login(admin.getEmail()), email);
        verify(invitationEmail).send(email, invitation.token(), invitation.expiresAt());

        User pending = userRepository.findById(invitation.userId()).orElseThrow();
        assertEquals(email, pending.getEmail());
        assertEquals(UserRole.FIELD_OFFICER, pending.getUserRole());
        assertEquals(ActivationStatus.PENDING, pending.getActivationStatus());
        assertFalse(pending.isEnabled());
        assertNull(pending.getPasswordHash());
        assertTrue(invitation.expiresAt().isAfter(OffsetDateTime.now()));

        String storedHash = jdbc.sql("SELECT token_hash FROM activation_invitations WHERE user_id = :userId")
                .param("userId", invitation.userId())
                .query(String.class)
                .single();
        assertTrue(storedHash.matches("[a-f0-9]{64}"));
        assertNotEquals(invitation.token(), storedHash);

        mockMvc.perform(loginRequest(email)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(invitation.activationUrl().getPath()))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(header().string("Cache-Control", "no-store"));

        var csrfResult = mockMvc.perform(get("/api/auth/csrf"))
                .andExpect(status().isOk())
                .andReturn();
        var csrfToken = objectMapper.readTree(csrfResult.getResponse().getContentAsString());
        var activationSession = (MockHttpSession) csrfResult.getRequest().getSession(false);
        assertNotNull(activationSession);
        mockMvc.perform(activationRequest(invitation.token())
                        .session(activationSession)
                        .header(csrfToken.get("headerName").asText(), csrfToken.get("token").asText()))
                .andExpect(status().isNoContent());

        User active = userRepository.findById(invitation.userId()).orElseThrow();
        assertEquals(ActivationStatus.ACTIVATED, active.getActivationStatus());
        assertTrue(active.isEnabled());
        assertEquals(UserRole.FIELD_OFFICER, active.getUserRole());
        assertTrue(passwordEncoder.matches(PASSWORD, active.getPasswordHash()));

        mockMvc.perform(activationRequest(invitation.token()).with(csrf()))
                .andExpect(status().isGone());

        MockHttpSession session = login(email);
        mockMvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.roles[0]").value("ROLE_FIELD_OFFICER"));
        mockMvc.perform(post("/api/auth/logout").session(session).with(csrf()))
                .andExpect(status().isNoContent());
        assertTrue(session.isInvalid());
        mockMvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());

        assertEquals(List.of(
                new AuditEvent("USER_PREAUTHORIZED", admin.getUserId()),
                new AuditEvent("USER_ACTIVATED", invitation.userId())
        ), auditEvents(invitation.userId()));
    }

    @Test
    void shouldRestrictPreauthorizationAndRenewalToGlobalAdmins() throws Exception {
        String email = uniqueEmail();
        UUID userId = UUID.randomUUID();

        mockMvc.perform(preauthorizationRequest(email).with(csrf()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(RENEWAL, userId).with(csrf()))
                .andExpect(status().isUnauthorized());

        for (UserRole role : List.of(UserRole.MANAGER, UserRole.FIELD_OFFICER)) {
            MockHttpSession session = login(createActiveUser(role).getEmail());
            mockMvc.perform(preauthorizationRequest(email).session(session).with(csrf()))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post(RENEWAL, userId).session(session).with(csrf()))
                    .andExpect(status().isForbidden());
        }

        assertTrue(userRepository.findByEmail(email).isEmpty());
        verifyNoInteractions(invitationEmail);
    }

    @Test
    void shouldRequireCsrfForEnrollmentRequests() throws Exception {
        MockHttpSession adminSession = login(createActiveUser(UserRole.GLOBAL_ADMIN).getEmail());
        String email = uniqueEmail();

        mockMvc.perform(preauthorizationRequest(email).session(adminSession))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(RENEWAL, UUID.randomUUID()).session(adminSession))
                .andExpect(status().isForbidden());
        mockMvc.perform(activationRequest("a".repeat(43)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(invitationEmail);
    }

    @Test
    void shouldRejectInvalidActivationWithoutLoggingCredentials(CapturedOutput output) throws Exception {
        String invalidToken = UUID.randomUUID().toString();
        String invalidPassword = "@" + UUID.randomUUID();
        String unquotedToken = "invalid" + UUID.randomUUID().toString().replace("-", "");

        mockMvc.perform(activationRequest(invalidToken, invalidPassword).with(csrf()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(ACTIVATION).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":%s}".formatted(unquotedToken)))
                .andExpect(status().isBadRequest());

        assertFalse(output.getAll().contains(invalidToken));
        assertFalse(output.getAll().contains(invalidPassword));
        assertFalse(output.getAll().contains(unquotedToken));
    }

    @Test
    void shouldRollBackPreauthorizationWhenEmailDeliveryFails() throws Exception {
        var session = login(createActiveUser(UserRole.GLOBAL_ADMIN).getEmail());
        String email = uniqueEmail();
        doThrow(new DeliveryFailedException()).when(invitationEmail).send(eq(email), anyString(), any());

        mockMvc.perform(preauthorizationRequest(email).session(session).with(csrf()))
                .andExpect(status().isServiceUnavailable());

        TestTransaction.flagForCommit();
        assertThrows(UnexpectedRollbackException.class, TestTransaction::end);
        assertTrue(userRepository.findByEmail(email).isEmpty());
    }

    @Test
    void shouldRenewAnExpiredInvitationAndRejectTheOldToken() throws Exception {
        User admin = createActiveUser(UserRole.GLOBAL_ADMIN);
        MockHttpSession session = login(admin.getEmail());
        String email = uniqueEmail();
        Invitation original = preauthorize(session, email);

        mockMvc.perform(post(RENEWAL, original.userId()).session(session).with(csrf()))
                .andExpect(status().isConflict());

        assertEquals(1, jdbc.sql("""
                UPDATE activation_invitations
                SET expires_at = clock_timestamp() - INTERVAL '1 minute'
                WHERE user_id = :userId
                """)
                .param("userId", original.userId())
                .update());

        mockMvc.perform(activationRequest(original.token()).with(csrf()))
                .andExpect(status().isGone());

        var response = mockMvc.perform(post(RENEWAL, original.userId()).session(session).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn()
                .getResponse();
        Invitation renewed = readInvitation(response.getContentAsString());

        assertEquals(original.userId(), renewed.userId());
        assertNotEquals(original.token(), renewed.token());
        assertTrue(renewed.expiresAt().isAfter(OffsetDateTime.now()));
        verify(invitationEmail).send(email, original.token(), original.expiresAt());
        verify(invitationEmail).send(email, renewed.token(), renewed.expiresAt());

        mockMvc.perform(activationRequest(original.token()).with(csrf()))
                .andExpect(status().isGone());
        mockMvc.perform(activationRequest(renewed.token()).with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(post(RENEWAL, original.userId()).session(session).with(csrf()))
                .andExpect(status().isConflict());
        verifyNoMoreInteractions(invitationEmail);

        assertEquals(List.of(
                new AuditEvent("USER_PREAUTHORIZED", admin.getUserId()),
                new AuditEvent("ACTIVATION_INVITATION_RENEWED", admin.getUserId()),
                new AuditEvent("USER_ACTIVATED", original.userId())
        ), auditEvents(original.userId()));
    }

}
