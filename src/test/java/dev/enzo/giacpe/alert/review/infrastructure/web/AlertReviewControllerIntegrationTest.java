package dev.enzo.giacpe.alert.review.infrastructure.web;

import dev.enzo.giacpe.TestcontainersConfiguration;
import dev.enzo.giacpe.alert.review.application.port.AlertReviewRepository;
import dev.enzo.giacpe.alert.incident.activation.application.port.IncidentActivationRepository;
import dev.enzo.giacpe.alert.incident.domain.model.Incident;
import dev.enzo.giacpe.identity.domain.model.ActivationStatus;
import dev.enzo.giacpe.identity.domain.model.User;
import dev.enzo.giacpe.identity.domain.model.UserRole;
import dev.enzo.giacpe.identity.domain.repository.UserRepository;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class AlertReviewControllerIntegrationTest {

    private static final String ALERTS = "/api/alerts";
    private static final String ACTIVATION = "/api/incidents/{id}/activation";
    private static final String RESOLUTION_REQUESTS = "/api/incidents/{id}/resolution-requests";
    private static final String ASSIGNMENT = "/api/incidents/{id}/assignment";
    private static final String RESOLUTION_BODY = """
            {"description":"  Patrol checked the area  ","reason":"No further activity"}
            """;
    private static final String PASSWORD = "SecurePassword123!";

    @Autowired private MockMvc mvc;
    @Autowired private JdbcClient jdbc;
    @Autowired private UserRepository users;
    @Autowired private PasswordEncoder passwords;
    @MockitoSpyBean private AlertReviewRepository reviews;
    @MockitoSpyBean private IncidentActivationRepository activations;

    private final UUID cameraId = UUID.randomUUID();
    private final UUID otherCameraId = UUID.randomUUID();
    private final List<UUID> alerts = new ArrayList<>();
    private final List<UUID> reviewers = new ArrayList<>();

    @BeforeEach
    void createOrigin() {
        createCamera(cameraId);
    }

    private void createCamera(UUID id) {
        jdbc.sql("""
                INSERT INTO cameras (id, technical_reference, status)
                VALUES (:id, :reference, 'ACTIVE')
                """).param("id", id).param("reference", id.toString()).update();
    }

    @AfterEach
    void cleanUp() {
        for (UUID alert : alerts) {
            jdbc.sql("""
                    DELETE FROM audit_events WHERE subject_alert_id = :id
                    OR subject_incident_id IN (SELECT id FROM incidents WHERE alert_id = :id)
                    """).param("id", alert).update();
            jdbc.sql("DELETE FROM resolution_requests WHERE incident_id IN (SELECT id FROM incidents WHERE alert_id = :id)")
                    .param("id", alert).update();
            jdbc.sql("DELETE FROM detection_events WHERE alert_id = :id").param("id", alert).update();
            jdbc.sql("DELETE FROM alert_history WHERE alert_id = :id").param("id", alert).update();
            jdbc.sql("""
                    WITH deleted_incident AS (DELETE FROM incidents WHERE alert_id = :id)
                    DELETE FROM alerts WHERE id = :id
                    """).param("id", alert).update();
        }
        jdbc.sql("DELETE FROM audit_events WHERE subject_camera_id IN (:camera, :other)")
                .param("camera", cameraId).param("other", otherCameraId).update();
        jdbc.sql("DELETE FROM cameras WHERE id IN (:id, :other)")
                .param("id", cameraId).param("other", otherCameraId).update();
        for (UUID reviewer : reviewers) {
            jdbc.sql("DELETE FROM audit_events WHERE subject_user_id = :id OR actor_user_id = :id")
                    .param("id", reviewer).update();
            jdbc.sql("DELETE FROM users WHERE id = :id").param("id", reviewer).update();
        }
    }

    @Test
    void refreshedActiveAttentionReplacesConfirmedAlertsAndScopesIncidentsToAssignedOfficers() throws Exception {
        String dashboard = "/api/dashboard/active-attention";
        MockHttpSession manager = login(UserRole.MANAGER);
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        MockHttpSession officer = login(UserRole.FIELD_OFFICER);
        UUID officerId = reviewers.getLast();
        UUID older = pending(true);
        UUID newer = pending(true);
        UUID discarded = pending(true);

        mvc.perform(get(dashboard)).andExpect(status().isUnauthorized());
        mvc.perform(get(dashboard).session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(older.toString()))
                .andExpect(jsonPath("$[0].type").value("ALERT"))
                .andExpect(jsonPath("$[0].status").value("PENDING"))
                .andExpect(jsonPath("$[0].cameraId").value(cameraId.toString()))
                .andExpect(jsonPath("$[0].zoneId").doesNotExist());

        UUID incident = confirm(newer, manager);
        mvc.perform(post(ALERTS + "/{id}/discard", discarded).session(admin).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(get(dashboard).session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[1].id").value(incident.toString()))
                .andExpect(jsonPath("$[1].type").value("INCIDENT"))
                .andExpect(jsonPath("$[1].status").value("OPEN"));
        mvc.perform(get(dashboard).session(officer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));

        mvc.perform(assign(incident, officerId, admin).with(csrf())).andExpect(status().isOk());
        mvc.perform(post(ACTIVATION, incident).session(admin).with(csrf())).andExpect(status().isOk());
        mvc.perform(get(dashboard).session(officer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(incident.toString()))
                .andExpect(jsonPath("$[0].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$[0].responsibleOfficerId").value(officerId.toString()));

        mvc.perform(exceptionalClosure(incident, admin, "Situation controlled").with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(get(dashboard).session(manager))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/incidents/{id}", incident).session(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RESOLVED"));
        mvc.perform(get(ALERTS + "/{id}", discarded).session(manager))
                .andExpect(status().isOk()).andExpect(jsonPath("$.alert.status").value("DISCARDED"));
    }

    @Test
    void activeAttentionCombinesFiltersAndUsesAnInclusiveStartAndExclusiveEnd() throws Exception {
        String dashboard = "/api/dashboard/active-attention";
        MockHttpSession manager = login(UserRole.MANAGER);
        UUID earlier = pending(true);
        UUID later = pending(true);
        jdbc.sql("""
                UPDATE alerts SET detected_at = TIMESTAMPTZ '2026-04-01 08:00:00+00', max_priority = 'LOW'
                WHERE id = :id
                """).param("id", earlier).update();
        jdbc.sql("UPDATE alerts SET detected_at = TIMESTAMPTZ '2026-04-02 08:00:00+00' WHERE id = :id")
                .param("id", later).update();

        mvc.perform(get(dashboard).session(manager))
                .andExpect(jsonPath("$[0].id").value(later.toString()));
        mvc.perform(get(dashboard).session(manager)
                        .param("type", "ALERT").param("status", "PENDING").param("priority", "LOW")
                        .param("cameraId", cameraId.toString())
                        .param("from", "2026-04-01T08:00:00Z").param("to", "2026-04-02T08:00:00Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(earlier.toString()));
        mvc.perform(get(dashboard).session(manager).param("cameraId", UUID.randomUUID().toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(dashboard).session(manager).param("to", "2026-04-02T08:00:00Z"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get(dashboard).session(manager).param("priority", "UNKNOWN"))
                .andExpect(status().isBadRequest());
        mvc.perform(get(dashboard).session(manager)
                        .param("from", "2026-04-02T08:00:00Z").param("to", "2026-04-01T08:00:00Z"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("from must be earlier than to"));
    }

    @Test
    void markersGroupVisibleSituationsByOriginAndRefreshPriorityAndAssignment() throws Exception {
        String markers = "/api/map/markers";
        MockHttpSession manager = login(UserRole.MANAGER);
        MockHttpSession officer = login(UserRole.FIELD_OFFICER);
        UUID officerId = reviewers.getLast();
        UUID low = pending(true);
        jdbc.sql("UPDATE alerts SET max_priority = 'LOW' WHERE id = :id").param("id", low).update();
        UUID high = pending(true);
        createCamera(otherCameraId);
        UUID other = pending(true);
        jdbc.sql("UPDATE alerts SET camera_id = :camera, max_priority = 'LOW' WHERE id = :id")
                .param("camera", otherCameraId).param("id", other).update();

        mvc.perform(get(markers)).andExpect(status().isUnauthorized());
        mvc.perform(get(markers).session(manager))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].cameraId").value(cameraId.toString()))
                .andExpect(jsonPath("$[0].total").value(2))
                .andExpect(jsonPath("$[0].maxPriority").value("HIGH"))
                .andExpect(jsonPath("$[0].members[0].id").value(high.toString()))
                .andExpect(jsonPath("$[0].members[1].id").value(low.toString()))
                .andExpect(jsonPath("$[1].cameraId").value(otherCameraId.toString()))
                .andExpect(jsonPath("$[1].total").value(1))
                .andExpect(jsonPath("$[1].members[0].id").value(other.toString()));

        UUID incident = confirm(low, manager);
        mvc.perform(get(markers).session(officer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(assign(incident, officerId, manager).with(csrf())).andExpect(status().isOk());
        mvc.perform(get(markers).session(officer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].total").value(1))
                .andExpect(jsonPath("$[0].maxPriority").value("LOW"))
                .andExpect(jsonPath("$[0].members[0].id").value(incident.toString()))
                .andExpect(jsonPath("$[0].members[0].type").value("INCIDENT"))
                .andExpect(jsonPath("$[0].members[0].responsibleOfficerId").value(officerId.toString()));
        mvc.perform(get("/api/incidents/{id}", incident).session(officer)).andExpect(status().isOk());

        jdbc.sql("UPDATE cameras SET status = 'INACTIVE' WHERE id = :id")
                .param("id", cameraId).update();
        jdbc.sql("UPDATE incidents SET max_priority = 'MEDIUM' WHERE id = :id").param("id", incident).update();
        mvc.perform(post(ALERTS + "/{id}/discard", high).session(manager).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(get(markers).session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].total").value(1))
                .andExpect(jsonPath("$[0].maxPriority").value("MEDIUM"))
                .andExpect(jsonPath("$[0].members[0].zoneId").doesNotExist());
        mvc.perform(exceptionalClosure(incident, login(UserRole.GLOBAL_ADMIN), "Situation controlled").with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(get(markers).session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].cameraId").value(otherCameraId.toString()));
    }

    @Test
    void readingANotificationIsIdempotentAndLimitedToItsRecipient() throws Exception {
        String inbox = "/api/notifications";
        String read = inbox + "/{id}/read";
        MockHttpSession manager = login(UserRole.MANAGER);
        UUID managerId = reviewers.getLast();
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID adminId = reviewers.getLast();
        UUID notification = UUID.randomUUID();
        UUID alert = pending(true);
        for (UUID recipient : List.of(managerId, adminId)) {
            jdbc.sql("""
                    INSERT INTO internal_notifications
                        (id, recipient_id, event_type, description, occurred_at, reference_type, reference_id)
                    VALUES (:id, :recipient, 'ALERT_CREATED', 'New alert', now(), 'ALERT', :alert)
                    """).param("id", notification).param("recipient", recipient).param("alert", alert).update();
        }

        mvc.perform(get(inbox).session(manager))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].readStatus").value("PENDING"))
                .andExpect(jsonPath("$[0].target.id").value(alert.toString()))
                .andExpect(jsonPath("$[0].target.type").value("ALERT"))
                .andExpect(jsonPath("$[0].target.scope").value("ACTIVE"));
        mvc.perform(put(read, notification).session(manager)).andExpect(status().isForbidden());
        mvc.perform(put(read, notification).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(put(read, notification).session(login(UserRole.FIELD_OFFICER)).with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(put(read, notification).session(manager).with(csrf())).andExpect(status().isNoContent());
        String firstRead = jdbc.sql("""
                SELECT read_at::text FROM internal_notifications WHERE id = :id AND recipient_id = :recipient
                """).param("id", notification).param("recipient", managerId).query(String.class).single();
        mvc.perform(put(read, notification).session(manager).with(csrf())).andExpect(status().isNoContent());
        assertEquals(firstRead, jdbc.sql("""
                SELECT read_at::text FROM internal_notifications WHERE id = :id AND recipient_id = :recipient
                """).param("id", notification).param("recipient", managerId).query(String.class).single());
        mvc.perform(get(inbox).session(manager))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].readStatus").value("READ"))
                .andExpect(jsonPath("$[0].readAt").isNotEmpty());
        mvc.perform(get(inbox).session(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].readStatus").value("PENDING"));
        UUID incident = confirm(alert, admin);
        mvc.perform(get(inbox).session(manager))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(notification.toString()))
                .andExpect(jsonPath("$[0].referenceId").value(alert.toString()))
                .andExpect(jsonPath("$[0].target.id").value(incident.toString()))
                .andExpect(jsonPath("$[0].target.type").value("INCIDENT"));
    }

    @Test
    void historicalNoticeRemainsReadableWhenItsReferenceIsMissingOrForbidden() throws Exception {
        var officer = login(UserRole.FIELD_OFFICER);
        UUID recipient = reviewers.getLast();
        UUID alert = pending(true);
        for (UUID reference : List.of(alert, UUID.randomUUID())) {
            jdbc.sql("""
                    INSERT INTO internal_notifications
                        (id, recipient_id, event_type, description, occurred_at, reference_type, reference_id)
                    VALUES (:id, :recipient, 'ALERT_CREATED', 'Historical notice', now(), 'ALERT', :reference)
                    """).param("id", UUID.randomUUID()).param("recipient", recipient)
                    .param("reference", reference).update();
        }
        mvc.perform(get("/api/notifications").session(officer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].target").value(nullValue()))
                .andExpect(jsonPath("$[1].target").value(nullValue()));
        var manager = login(UserRole.MANAGER);
        mvc.perform(get("/api/notifications").session(manager))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        jdbc.sql("""
                INSERT INTO internal_notifications
                    (id, recipient_id, event_type, description, occurred_at, reference_type, reference_id)
                VALUES (:id, :recipient, 'RESOLUTION_REQUEST_SUBMITTED', :description, now(), 'RESOLUTION_REQUEST', :missing)
                """).param("id", UUID.randomUUID()).param("recipient", reviewers.getLast())
                .param("description", "Historical notice for " + alert).param("missing", UUID.randomUUID()).update();
        mvc.perform(get("/api/notifications").session(manager))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].target").value(nullValue()));
    }

    @Test
    void centralCanReviewPendingAlertAfterTrackingEndsAndFieldOfficersCannotReview() throws Exception {
        UUID id = pending(true);
        history(id, "Tracking interrupted");
        MockHttpSession manager = login(UserRole.MANAGER);
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        MockHttpSession officer = login(UserRole.FIELD_OFFICER);

        mvc.perform(get(ALERTS).session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(id.toString()))
                .andExpect(jsonPath("$[0].status").value("PENDING"));
        mvc.perform(get(ALERTS + "/{id}", id).session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.alert.cameraId").value(cameraId.toString()))
                .andExpect(jsonPath("$.alert.zoneId").doesNotExist())
                .andExpect(jsonPath("$.alert.maxPriority").value("HIGH"))
                .andExpect(jsonPath("$.alert.evidenceAvailable").value(true))
                .andExpect(jsonPath("$.history[0].description").value("Tracking interrupted"));
        mvc.perform(get(ALERTS + "/{id}", UUID.randomUUID()).session(admin)).andExpect(status().isNotFound());
        mvc.perform(get(ALERTS)).andExpect(status().isUnauthorized());
        mvc.perform(get(ALERTS).session(officer)).andExpect(status().isForbidden());
        mvc.perform(get(ALERTS + "/{id}", id).session(officer)).andExpect(status().isForbidden());
        mvc.perform(post(ALERTS + "/{id}/confirmation", id).session(officer).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(post(ALERTS + "/{id}/discard", id).session(officer).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(post(ALERTS).session(admin).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post("/api/incidents").session(admin).with(csrf())).andExpect(status().isForbidden());
        assertEquals("PENDING", alertStatus(id));
    }

    @Test
    void confirmPreservesHistoricalOriginAndAuditsTheOpenIncident() throws Exception {
        UUID id = pending(true);
        MockHttpSession manager = login(UserRole.MANAGER);
        UUID managerId = reviewers.getFirst();
        jdbc.sql("UPDATE cameras SET status = 'INACTIVE' WHERE id = :id")
                .param("id", cameraId).update();

        mvc.perform(post(ALERTS + "/{id}/confirmation", id).session(manager).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.alertId").value(id.toString()))
                .andExpect(jsonPath("$.cameraId").value(cameraId.toString()))
                .andExpect(jsonPath("$.zoneId").doesNotExist())
                .andExpect(jsonPath("$.maxPriority").value("HIGH"))
                .andExpect(jsonPath("$.status").value("OPEN"));
        mvc.perform(get(ALERTS).session(manager)).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(post(ALERTS + "/{id}/confirmation", id).session(manager).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("CONFIRMED")));
        assertEquals("CONFIRMED", alertStatus(id));
        assertEquals(1, incidentCount(id));
        assertEquals(1, decisionCount(id));
        assertEquals(1, jdbc.sql("""
                SELECT count(*) FROM audit_events JOIN incidents ON incidents.id = subject_incident_id
                WHERE alert_id = :id AND actor_user_id = :actor AND event_type = 'INCIDENT_OPENED'
                    AND occurred_at IS NOT NULL AND incidents.status = 'OPEN'
                """).param("id", id).param("actor", managerId).query(Integer.class).single());
    }

    @Test
    void bothDecisionsRequireJustificationWhenNoEvidenceIsAvailable() throws Exception {
        UUID confirmed = pending(false);
        UUID discarded = pending(false);
        history(discarded, "Detection ended");
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID adminId = reviewers.getFirst();

        mvc.perform(post(ALERTS + "/{id}/confirmation", confirmed).session(admin).with(csrf()))
                .andExpect(status().isBadRequest());
        mvc.perform(post(ALERTS + "/{id}/discard", discarded).session(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"justification\":\"  \"}"))
                .andExpect(status().isBadRequest());
        for (UUID id : List.of(confirmed, discarded)) {
            assertEquals("PENDING", alertStatus(id));
            assertEquals(0, decisionCount(id));
            assertEquals(0, incidentCount(id));
        }

        mvc.perform(post(ALERTS + "/{id}/confirmation", confirmed).session(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"justification\":\"  Seen live  \"}"))
                .andExpect(status().isCreated());
        mvc.perform(post(ALERTS + "/{id}/discard", discarded).session(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"justification\":\"  False alarm  \"}"))
                .andExpect(status().isNoContent());
        mvc.perform(post(ALERTS + "/{id}/confirmation", discarded).session(admin).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("DISCARDED")));
        mvc.perform(get(ALERTS + "/{id}", discarded).session(admin))
                .andExpect(jsonPath("$.history[0].description").value("Detection ended"));
        assertEquals("DISCARDED", alertStatus(discarded));
        assertEquals(0, incidentCount(discarded));
        assertDecisionAudit(confirmed, adminId, "ALERT_CONFIRMED", "Seen live");
        assertDecisionAudit(discarded, adminId, "ALERT_DISCARDED", "False alarm");
    }

    @Test
    void discardWithEvidencePreservesItsAvailability() throws Exception {
        UUID id = pending(true);
        MockHttpSession manager = login(UserRole.MANAGER);
        mvc.perform(post(ALERTS + "/{id}/discard", id).session(manager).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(get(ALERTS + "/{id}", id).session(manager))
                .andExpect(jsonPath("$.alert.evidenceAvailable").value(true));
        assertEquals(0, incidentCount(id));
    }

    @Test
    void concurrentConfirmationsApplyExactlyOnce() throws Exception {
        assertConcurrentDecisions("confirmation");
    }

    @Test
    void concurrentOppositeDecisionsApplyExactlyOnce() throws Exception {
        assertConcurrentDecisions("discard");
    }

    @Test
    void databaseRejectsAnUnpairedConfirmationAndIncidentsWithoutAUniqueConfirmation() throws Exception {
        UUID id = pending(true);
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbc.sql("UPDATE alerts SET status = 'CONFIRMED' WHERE id = :id").param("id", id).update());
        assertEquals("PENDING", alertStatus(id));
        assertThrows(DataIntegrityViolationException.class, () -> insertIncident(id));

        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        mvc.perform(post(ALERTS + "/{id}/confirmation", id).session(admin).with(csrf()))
                .andExpect(status().isCreated());
        assertThrows(DataIntegrityViolationException.class, () -> insertIncident(id));
        assertEquals(1, incidentCount(id));
    }

    @Test
    void failureAfterIncidentWriteRollsBackAlertIncidentAndAudits() throws Exception {
        UUID id = pending(true);
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new IllegalStateException("Simulated failure after incident and audit writes");
        }).when(reviews).openIncident(any(Incident.class), eq(reviewers.getFirst()));

        assertThrows(jakarta.servlet.ServletException.class, () ->
                mvc.perform(post(ALERTS + "/{id}/confirmation", id).session(admin).with(csrf())));
        assertEquals("PENDING", alertStatus(id));
        assertEquals(0, incidentCount(id));
        assertEquals(0, decisionCount(id));

        assertEquals(0, jdbc.sql("SELECT count(*) FROM audit_events WHERE actor_user_id = :actor")
                .param("actor", reviewers.getFirst()).query(Integer.class).single());
    }

    @Test
    void centralCanActivateAnIncidentWithoutChangingAlertTracking() throws Exception {
        MockHttpSession manager = login(UserRole.MANAGER);
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID alert = pending(true);
        history(alert, "Tracking in progress");
        UUID incident = confirm(alert, admin);

        mvc.perform(post(ACTIVATION, incident).session(manager).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(incident.toString()))
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        mvc.perform(post(ACTIVATION, incident).session(admin).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("IN_PROGRESS")));
        assertEquals(reviewers.getFirst(), activationActor(incident));
        assertEquals("IN_PROGRESS", incidentStatus(incident));
        assertEquals("CONFIRMED", alertStatus(alert));
        mvc.perform(get(ALERTS + "/{id}", alert).session(admin))
                .andExpect(jsonPath("$.history.length()").value(1))
                .andExpect(jsonPath("$.history[0].description").value("Tracking in progress"));

        UUID second = confirm(pending(true), manager);
        mvc.perform(post(ACTIVATION, second).session(admin).with(csrf()))
                .andExpect(status().isOk());
        assertEquals(reviewers.get(1), activationActor(second));
    }

    @Test
    void activationRejectsInvalidRequestsAndInvalidTransitions() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        MockHttpSession officer = login(UserRole.FIELD_OFFICER);
        UUID incident = confirm(pending(true), admin);

        mvc.perform(post(ACTIVATION, incident).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(post(ACTIVATION, incident).session(officer).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post(ACTIVATION, incident).session(admin)).andExpect(status().isForbidden());
        mvc.perform(post(ACTIVATION, "invalid").session(admin).with(csrf())).andExpect(status().isBadRequest());
        mvc.perform(post(ACTIVATION, UUID.randomUUID()).session(admin).with(csrf()))
                .andExpect(status().isNotFound());
        assertEquals("OPEN", incidentStatus(incident));

        jdbc.sql("UPDATE incidents SET status = 'RESOLVED' WHERE id = :id").param("id", incident).update();
        mvc.perform(post(ACTIVATION, incident).session(admin).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("RESOLVED")));
        assertEquals("RESOLVED", incidentStatus(incident));
        assertEquals(0, activationCount(incident));
    }

    @Test
    void concurrentActivationsApplyExactlyOnce() throws Exception {
        MockHttpSession manager = login(UserRole.MANAGER);
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID incident = confirm(pending(true), admin);
        CyclicBarrier beforeLock = new CyclicBarrier(2);
        doAnswer(invocation -> {
            beforeLock.await(5, TimeUnit.SECONDS);
            return invocation.callRealMethod();
        }).when(activations).lock(incident);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> mvc.perform(post(ACTIVATION, incident).session(manager).with(csrf()))
                    .andReturn().getResponse().getStatus());
            var second = executor.submit(() -> mvc.perform(post(ACTIVATION, incident).session(admin).with(csrf()))
                    .andReturn().getResponse().getStatus());
            int firstStatus = first.get(10, TimeUnit.SECONDS);
            int secondStatus = second.get(10, TimeUnit.SECONDS);
            assertEquals(List.of(200, 409), List.of(firstStatus, secondStatus).stream().sorted().toList());
            assertEquals("IN_PROGRESS", incidentStatus(incident));
            assertEquals(reviewers.get(firstStatus == 200 ? 0 : 1), activationActor(incident));
        }
    }

    @Test
    void failureAfterActivationWritesRollsBackStatusAndAudit() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID incident = confirm(pending(true), admin);
        doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new IllegalStateException("Simulated failure after activation and audit writes");
        }).when(activations).recordActivation(any(Incident.class), eq(reviewers.getFirst()));

        assertThrows(jakarta.servlet.ServletException.class, () ->
                mvc.perform(post(ACTIVATION, incident).session(admin).with(csrf())));
        assertEquals("OPEN", incidentStatus(incident));
        assertEquals(0, activationCount(incident));
    }

    @Test
    void centralAssignsOfficerAndOnlyTheAssigneeCanRead() throws Exception {
        MockHttpSession manager = login(UserRole.MANAGER);
        MockHttpSession officer = login(UserRole.FIELD_OFFICER);
        UUID officerId = reviewers.getLast();
        MockHttpSession other = login(UserRole.FIELD_OFFICER);
        UUID planId = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO plans (id, name, image_type, image_data)
                VALUES (:id, 'South', 'image/png', decode('00', 'hex'))
                """)
                .param("id", planId).update();
        try {
            jdbc.sql("UPDATE users SET plan_id = :plan WHERE id = :id")
                    .param("plan", planId).param("id", officerId).update();
            UUID incident = confirm(pending(true), manager);
            UUID unassigned = confirm(pending(true), manager);

            mvc.perform(get("/api/incidents").session(manager))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[?(@.id == '%s')]", incident).isNotEmpty());
            mvc.perform(get("/api/incidents/{id}", incident).session(manager))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.responsibleOfficerId").value(nullValue()));
            mvc.perform(get("/api/incidents/{id}", incident).session(officer))
                    .andExpect(status().isNotFound());

            mvc.perform(assign(incident, officerId, manager).with(csrf()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.responsibleOfficerId").value(officerId.toString()))
                    .andExpect(jsonPath("$.status").value("OPEN"))
                    .andExpect(jsonPath("$.maxPriority").value("HIGH"));

            mvc.perform(get("/api/incidents/{id}", incident).session(officer))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.zoneId").doesNotExist());
            mvc.perform(get("/api/incidents").session(officer))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].id").value(incident.toString()));
            mvc.perform(get("/api/incidents/{id}", incident).session(other))
                    .andExpect(status().isNotFound());
            mvc.perform(get("/api/incidents/{id}", unassigned).session(officer))
                    .andExpect(status().isNotFound());
            mvc.perform(get("/api/incidents/{id}", incident))
                    .andExpect(status().isUnauthorized());
            mvc.perform(post(ACTIVATION, incident).session(manager).with(csrf()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.responsibleOfficerId").value(officerId.toString()));

            assertEquals(planId, jdbc.sql("SELECT plan_id FROM users WHERE id = :id")
                    .param("id", officerId).query(UUID.class).single());
            assertEquals(1, jdbc.sql("""
                    SELECT count(*) FROM audit_events
                    WHERE event_type = 'INCIDENT_OFFICER_ASSIGNED' AND subject_incident_id = :incident
                    AND actor_user_id = :actor AND occurred_at IS NOT NULL
                    AND details ->> 'responsibleOfficerId' = :officer
                    """).param("incident", incident).param("actor", reviewers.getFirst())
                    .param("officer", officerId.toString()).query(Integer.class).single());
        } finally {
            jdbc.sql("UPDATE users SET plan_id = NULL WHERE id = :id").param("id", officerId).update();
            jdbc.sql("DELETE FROM plans WHERE id = :id").param("id", planId).update();
        }
    }

    @Test
    void assignmentRequiresCentralSessionCsrfAndAnEligibleIncidentAndOfficer() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        MockHttpSession officer = login(UserRole.FIELD_OFFICER);
        UUID officerId = reviewers.getLast();
        UUID incident = confirm(pending(true), admin);
        mvc.perform(post(ACTIVATION, incident).session(admin).with(csrf())).andExpect(status().isOk());

        mvc.perform(assign(incident, officerId, null).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(assign(incident, officerId, officer).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(assign(incident, officerId, admin)).andExpect(status().isForbidden());
        mvc.perform(post("/api/incidents/{id}/assignment", incident).session(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(assign(UUID.randomUUID(), officerId, admin).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(assign(incident, reviewers.getFirst(), admin).with(csrf())).andExpect(status().isConflict());

        jdbc.sql("UPDATE users SET enabled = false WHERE id = :id").param("id", officerId).update();
        mvc.perform(assign(incident, officerId, admin).with(csrf())).andExpect(status().isConflict());
        jdbc.sql("UPDATE users SET enabled = true WHERE id = :id").param("id", officerId).update();

        mvc.perform(assign(incident, officerId, admin).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        mvc.perform(assign(incident, officerId, admin).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        UUID resolved = confirm(pending(true), admin);
        jdbc.sql("UPDATE incidents SET status = 'RESOLVED' WHERE id = :id").param("id", resolved).update();
        mvc.perform(assign(resolved, officerId, admin).with(csrf())).andExpect(status().isConflict());
    }

    @Test
    void competingAssignmentsWriteOneOfficerAndOneAuditEvent() throws Exception {
        MockHttpSession manager = login(UserRole.MANAGER);
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        login(UserRole.FIELD_OFFICER);
        UUID firstOfficer = reviewers.getLast();
        login(UserRole.FIELD_OFFICER);
        UUID secondOfficer = reviewers.getLast();
        UUID incident = confirm(pending(true), manager);
        var start = new CyclicBarrier(2);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return mvc.perform(assign(incident, firstOfficer, manager).with(csrf()))
                        .andReturn().getResponse().getStatus();
            });
            var second = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return mvc.perform(assign(incident, secondOfficer, admin).with(csrf()))
                        .andReturn().getResponse().getStatus();
            });
            int firstStatus = first.get(10, TimeUnit.SECONDS);
            int secondStatus = second.get(10, TimeUnit.SECONDS);
            assertEquals(List.of(200, 409), java.util.stream.Stream.of(firstStatus, secondStatus).sorted().toList());
            UUID winner = firstStatus == 200 ? firstOfficer : secondOfficer;
            UUID actor = reviewers.get(firstStatus == 200 ? 0 : 1);
            assertEquals(winner, jdbc.sql("SELECT responsible_officer_id FROM incidents WHERE id = :id")
                    .param("id", incident).query(UUID.class).single());
            assertEquals(actor, jdbc.sql("""
                    SELECT actor_user_id FROM audit_events
                    WHERE event_type = 'INCIDENT_OFFICER_ASSIGNED' AND subject_incident_id = :id
                    """).param("id", incident).query(UUID.class).single());
        }
    }

    @Test
    void responsibleOfficerSubmitsAndPreviousRequestsRemainInHistory() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        MockHttpSession officer = login(UserRole.FIELD_OFFICER);
        UUID officerId = reviewers.getLast();
        UUID incident = confirm(pending(true), admin);
        mvc.perform(assign(incident, officerId, admin).with(csrf())).andExpect(status().isOk());
        mvc.perform(post(ACTIVATION, incident).session(admin).with(csrf())).andExpect(status().isOk());

        mvc.perform(submission(incident, officer).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.authorId").value(officerId.toString()))
                .andExpect(jsonPath("$.incidentId").value(incident.toString()))
                .andExpect(jsonPath("$.description").value("Patrol checked the area"))
                .andExpect(jsonPath("$.reason").value("No further activity"))
                .andExpect(jsonPath("$.submittedAt").isNotEmpty())
                .andExpect(jsonPath("$.status").value("PENDING"));
        assertEquals("IN_PROGRESS", incidentStatus(incident));
        assertEquals(1, submissionAuditCount(incident));
        mvc.perform(submission(incident, admin).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        UUID request = pendingRequestId(incident);
        MockHttpSession manager = login(UserRole.MANAGER);
        UUID managerId = reviewers.getLast();
        mvc.perform(rejection(incident, request, officer, "More details required").with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(rejection(incident, request, manager, "  ").with(csrf()))
                .andExpect(status().isBadRequest());
        mvc.perform(rejection(incident, request, manager, "  More details required  ").with(csrf()))
                .andExpect(status().isNoContent());
        assertEquals("IN_PROGRESS", incidentStatus(incident));
        assertEquals("More details required", transitionReason(incident, request, managerId, "REJECTED"));
        mvc.perform(submission(incident, officer).with(csrf())).andExpect(status().isCreated());
        mvc.perform(rejection(incident, request, admin, "Do not affect the new request").with(csrf()))
                .andExpect(status().isConflict());
        assertEquals(1, jdbc.sql("""
                SELECT count(*) FROM resolution_requests
                WHERE id = :id AND author_id = :author
                  AND description = 'Patrol checked the area' AND reason = 'No further activity'
                """).param("id", request).param("author", officerId).query(Integer.class).single());
        assertEquals(List.of("PENDING", "REJECTED"), jdbc.sql("""
                SELECT status FROM resolution_requests WHERE incident_id = :id ORDER BY status
                """).param("id", incident).query(String.class).list());
        assertEquals(2, submissionAuditCount(incident));
        mvc.perform(get("/api/notifications").session(officer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].eventType").value("RESOLUTION_REQUEST_REJECTED"))
                .andExpect(jsonPath("$[0].referenceType").value("RESOLUTION_REQUEST"))
                .andExpect(jsonPath("$[0].referenceId").value(request.toString()))
                .andExpect(jsonPath("$[0].target.id").value(incident.toString()))
                .andExpect(jsonPath("$[0].target.scope").value("ACTIVE"))
                .andExpect(jsonPath("$[0].description").isNotEmpty())
                .andExpect(jsonPath("$[0].occurredAt").isNotEmpty())
                .andExpect(jsonPath("$[1].eventType").value("INCIDENT_OFFICER_ASSIGNED"));
        mvc.perform(get("/api/notifications").session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].eventType").value("RESOLUTION_REQUEST_SUBMITTED"));
        mvc.perform(get("/api/notifications")).andExpect(status().isUnauthorized());
    }

    @Test
    void submissionRequiresSessionCsrfAssignedOfficerOrAdminAndAnInProgressIncident() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID adminId = reviewers.getLast();
        MockHttpSession manager = login(UserRole.MANAGER);
        MockHttpSession officer = login(UserRole.FIELD_OFFICER);
        MockHttpSession other = login(UserRole.FIELD_OFFICER);
        UUID incident = confirm(pending(true), admin);
        mvc.perform(assign(incident, reviewers.get(reviewers.size() - 2), admin).with(csrf()))
                .andExpect(status().isOk());

        mvc.perform(post(RESOLUTION_REQUESTS, incident).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(submission(incident, officer)).andExpect(status().isForbidden());
        mvc.perform(submission(incident, manager).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(submission(incident, other).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(submission(incident, officer).with(csrf())).andExpect(status().isConflict());
        mvc.perform(submission(incident, admin).with(csrf())).andExpect(status().isConflict());
        mvc.perform(post(ACTIVATION, incident).session(admin).with(csrf())).andExpect(status().isOk());
        mvc.perform(submission(incident, other).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(submission(incident, officer).content("""
                {"description":" ","reason":"Control confirmed"}
                """).with(csrf())).andExpect(status().isBadRequest());
        mvc.perform(submission(incident, admin).content("""
                {"description":"Patrol complete"}
                """).with(csrf())).andExpect(status().isBadRequest());
        mvc.perform(submission(UUID.randomUUID(), admin).with(csrf())).andExpect(status().isNotFound());
        assertEquals(0, submissionAuditCount(incident));

        mvc.perform(submission(incident, admin).with(csrf())).andExpect(status().isCreated())
                .andExpect(jsonPath("$.authorId").value(adminId.toString()));

        UUID resolved = confirm(pending(true), admin);
        jdbc.sql("UPDATE incidents SET status = 'RESOLVED' WHERE id = :id").param("id", resolved).update();
        mvc.perform(submission(resolved, admin).with(csrf())).andExpect(status().isConflict());
    }

    @Test
    void centralChangesAndRemovesAssignmentsAndCancelsPendingRequests() throws Exception {
        MockHttpSession manager = login(UserRole.MANAGER);
        UUID managerId = reviewers.getLast();
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID adminId = reviewers.getLast();
        MockHttpSession first = login(UserRole.FIELD_OFFICER);
        UUID firstId = reviewers.getLast();
        MockHttpSession second = login(UserRole.FIELD_OFFICER);
        UUID secondId = reviewers.getLast();
        UUID incident = confirm(pending(true), manager);

        mvc.perform(assign(incident, firstId, manager).with(csrf())).andExpect(status().isOk());
        mvc.perform(reassign(incident, secondId, manager).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("OPEN"));
        mvc.perform(delete(ASSIGNMENT, incident).session(manager).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("OPEN"));
        mvc.perform(assign(incident, firstId, manager).with(csrf())).andExpect(status().isOk());
        mvc.perform(post(ACTIVATION, incident).session(manager).with(csrf())).andExpect(status().isOk());

        mvc.perform(submission(incident, admin).with(csrf())).andExpect(status().isCreated());
        UUID firstRequest = pendingRequestId(incident);
        mvc.perform(reassign(incident, secondId, first).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(reassign(incident, firstId, manager).with(csrf())).andExpect(status().isConflict());
        mvc.perform(reassign(incident, secondId, manager).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.maxPriority").value("HIGH"))
                .andExpect(jsonPath("$.responsibleOfficerId").value(secondId.toString()));
        assertEquals("Responsible officer reassigned", transitionReason(incident, firstRequest, managerId, "CANCELLED"));
        mvc.perform(get("/api/notifications").session(first))
                .andExpect(status().isOk()).andExpect(jsonPath("$[*].target.id").isEmpty());
        mvc.perform(get("/api/notifications").session(second))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].target.id").value(incident.toString()));
        mvc.perform(rejection(incident, firstRequest, admin, "Too late").with(csrf())).andExpect(status().isConflict());
        mvc.perform(submission(incident, first).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(submission(incident, second).with(csrf())).andExpect(status().isCreated());
        UUID secondRequest = pendingRequestId(incident);

        mvc.perform(delete(ASSIGNMENT, incident).session(admin).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.responsibleOfficerId").value(nullValue()));
        assertEquals("Responsible officer removed", transitionReason(incident, secondRequest, adminId, "CANCELLED"));
        mvc.perform(submission(incident, admin).with(csrf())).andExpect(status().isConflict());
        assertEquals(List.of("CANCELLED", "CANCELLED"), jdbc.sql("""
                SELECT status FROM resolution_requests WHERE incident_id = :id
                """).param("id", incident).query(String.class).list());
        mvc.perform(get("/api/notifications").session(second))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$[0].eventType").value("INCIDENT_OFFICER_REMOVED"))
                .andExpect(jsonPath("$[1].eventType").value("RESOLUTION_REQUEST_CANCELLED"))
                .andExpect(jsonPath("$[1].referenceId").value(secondRequest.toString()))
                .andExpect(jsonPath("$[2].eventType").value("INCIDENT_OFFICER_REASSIGNED"));
        mvc.perform(get("/api/notifications").session(first))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].eventType").value("INCIDENT_OFFICER_REASSIGNED"));
    }

    @Test
    void deactivatingAssignedOfficerReleasesIncidentAndNotifiesCentralOnce() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        MockHttpSession manager = login(UserRole.MANAGER);
        MockHttpSession officer = login(UserRole.FIELD_OFFICER);
        UUID officerId = reviewers.getLast();
        UUID incident = confirm(pending(true), manager);
        mvc.perform(assign(incident, officerId, manager).with(csrf())).andExpect(status().isOk());
        mvc.perform(post(ACTIVATION, incident).session(manager).with(csrf())).andExpect(status().isOk());
        mvc.perform(submission(incident, officer).with(csrf())).andExpect(status().isCreated());
        UUID request = pendingRequestId(incident);

        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(put("/api/users/{id}/access", officerId).session(admin).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"role":"FIELD_OFFICER","enabled":false}
                                    """))
                    .andExpect(status().isNoContent());
        }
        mvc.perform(get("/api/notifications").session(officer)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/incidents/{id}", incident).session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.responsibleOfficerId").value(nullValue()));
        mvc.perform(get("/api/incidents/{id}/history", incident).session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entries[?(@.type == 'INCIDENT_OFFICER_REMOVED')].details.previousResponsibleOfficerId",
                        hasItems(officerId.toString())))
                .andExpect(jsonPath("$.entries[?(@.type == 'RESOLUTION_REQUEST_CANCELLED')].details.reason",
                        hasItems("Responsible officer lost field access")));
        assertEquals(List.of("RESOLUTION_REQUEST_CANCELLED"), terminalRequestEvents(incident, request));
        mvc.perform(get("/api/notifications").session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].eventType").value("INCIDENT_OFFICER_DEACTIVATED"))
                .andExpect(jsonPath("$[0].referenceId").value(incident.toString()));
    }

    @Test
    void onlyAnActiveGlobalAdminCanArchiveAndOnlyTerminalCasesAreEligible() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID adminId = reviewers.getLast();
        MockHttpSession manager = login(UserRole.MANAGER);
        MockHttpSession officer = login(UserRole.FIELD_OFFICER);
        UUID discarded = pending(false);
        UUID activeAlert = pending(true);
        UUID incident = confirm(activeAlert, manager);
        String alertArchive = ALERTS + "/{id}/archive";
        String incidentArchive = "/api/incidents/{id}/archive";

        mvc.perform(post(alertArchive, discarded).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(post(alertArchive, discarded).session(admin)).andExpect(status().isForbidden());
        mvc.perform(post(alertArchive, discarded).session(admin).with(csrf())).andExpect(status().isConflict());
        mvc.perform(post(incidentArchive, incident).session(admin).with(csrf())).andExpect(status().isConflict());
        mvc.perform(post(ACTIVATION, incident).session(manager).with(csrf())).andExpect(status().isOk());
        mvc.perform(post(alertArchive, activeAlert).session(admin).with(csrf())).andExpect(status().isConflict());
        mvc.perform(post(incidentArchive, incident).session(admin).with(csrf())).andExpect(status().isConflict());
        mvc.perform(post(alertArchive, UUID.randomUUID()).session(admin).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(post(incidentArchive, UUID.randomUUID()).session(admin).with(csrf())).andExpect(status().isNotFound());

        mvc.perform(post(ALERTS + "/{id}/discard", discarded).session(manager).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"justification":"Verified false alarm"}
                                """))
                .andExpect(status().isNoContent());
        mvc.perform(post(alertArchive, discarded).session(manager).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post(alertArchive, discarded).session(officer).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post(alertArchive, discarded).session(admin).with(csrf())).andExpect(status().isNoContent());

        jdbc.sql("UPDATE users SET enabled = false WHERE id = :id").param("id", adminId).update();
        mvc.perform(post(alertArchive, discarded).session(admin).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(get(ALERTS).param("archived", "true").session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItems(discarded.toString())));
        mvc.perform(get(ALERTS).param("archived", "true").session(officer)).andExpect(status().isForbidden());
        mvc.perform(get(ALERTS + "/{id}/history", discarded).session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.archivedAt").isNotEmpty())
                .andExpect(jsonPath("$.incidentId").doesNotExist())
                .andExpect(jsonPath("$.entries[0].details.justification").value("Verified false alarm"))
                .andExpect(jsonPath("$.entries[1].type").value("CASE_ARCHIVED"))
                .andExpect(jsonPath("$.entries[1].actorId").value(adminId.toString()))
                .andExpect(jsonPath("$.entries[1].occurredAt").isNotEmpty());
        mvc.perform(get("/api/dashboard/active-attention").session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItems(incident.toString())));
    }

    @Test
    void archiveCandidatesFilterByDetectionDateCategoryStateAndPriority() throws Exception {
        String candidates = "/api/cases/archive-candidates";
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        MockHttpSession manager = login(UserRole.MANAGER);
        MockHttpSession officer = login(UserRole.FIELD_OFFICER);
        UUID first = pending(true);
        UUID last = pending(true);
        UUID otherCategory = pending(true);
        UUID otherPriority = pending(true);
        pending(true);
        confirm(pending(true), manager);
        jdbc.sql("""
                UPDATE alerts
                SET detected_at = CASE WHEN id = :last THEN TIMESTAMPTZ '2026-04-02 08:00:00+00'
                                       ELSE TIMESTAMPTZ '2026-04-01 08:00:00+00' END,
                    detection_type = CASE WHEN id = :otherCategory THEN 'MOTION' ELSE 'SMOKE' END,
                    max_priority = CASE WHEN id = :otherPriority THEN 'LOW' ELSE 'MEDIUM' END
                WHERE id IN (:first, :last, :otherCategory, :otherPriority)
                """).param("first", first).param("last", last).param("otherCategory", otherCategory)
                .param("otherPriority", otherPriority).update();
        for (UUID alert : List.of(first, last, otherCategory, otherPriority)) {
            mvc.perform(post(ALERTS + "/{id}/discard", alert).session(manager).with(csrf()))
                    .andExpect(status().isNoContent());
        }

        mvc.perform(get(candidates)).andExpect(status().isUnauthorized());
        mvc.perform(get(candidates).session(manager)).andExpect(status().isForbidden());
        mvc.perform(get(candidates).session(officer)).andExpect(status().isForbidden());
        mvc.perform(get(candidates).session(admin))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].id").value(last.toString()));
        mvc.perform(get(candidates).session(admin)
                        .param("type", "ALERT").param("status", "DISCARDED")
                        .param("detectionType", "SMOKE").param("priority", "MEDIUM")
                        .param("from", "2026-04-01T08:00:00Z").param("to", "2026-04-02T08:00:00Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(first.toString()))
                .andExpect(jsonPath("$[0].alertId").value(first.toString()))
                .andExpect(jsonPath("$[0].detectedAt").value("2026-04-01T08:00:00Z"))
                .andExpect(jsonPath("$[0].detectionType").value("SMOKE"))
                .andExpect(jsonPath("$[0].maxPriority").value("MEDIUM"))
                .andExpect(jsonPath("$[0].status").value("DISCARDED"))
                .andExpect(jsonPath("$[0].archivedAt").doesNotExist());
        mvc.perform(get(candidates).session(admin).param("status", "RESOLVED"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(candidates).session(admin).param("priority", "UNKNOWN"))
                .andExpect(status().isBadRequest());
        mvc.perform(get(candidates).session(admin)
                        .param("from", "2026-04-02T08:00:00Z").param("to", "2026-04-02T08:00:00Z"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void resolvedIncidentMovesFromCandidatesToScopedArchiveWithoutDuplicatingItsAlert() throws Exception {
        String candidates = "/api/cases/archive-candidates";
        String archived = "/api/cases/archived";
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        MockHttpSession manager = login(UserRole.MANAGER);
        MockHttpSession officer = login(UserRole.FIELD_OFFICER);
        UUID officerId = reviewers.getLast();
        MockHttpSession outsider = login(UserRole.FIELD_OFFICER);
        UUID origin = pending(true);
        UUID discarded = pending(true);
        jdbc.sql("""
                UPDATE alerts SET detected_at = TIMESTAMPTZ '2026-04-01 09:00:00+00', detection_type = 'MOTION'
                WHERE id = :id
                """).param("id", origin).update();
        UUID incident = confirm(origin, manager);
        mvc.perform(assign(incident, officerId, manager).with(csrf())).andExpect(status().isOk());
        mvc.perform(exceptionalClosure(incident, admin, "Situation controlled").with(csrf()))
                .andExpect(status().isNoContent());

        mvc.perform(get("/api/notifications").session(officer))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].readStatus").value("PENDING"))
                .andExpect(jsonPath("$[0].target").value(nullValue()));
        mvc.perform(get(candidates).session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(incident.toString()))
                .andExpect(jsonPath("$[0].alertId").value(origin.toString()))
                .andExpect(jsonPath("$[0].type").value("INCIDENT"))
                .andExpect(jsonPath("$[0].status").value("RESOLVED"));
        mvc.perform(post("/api/incidents/{id}/archive", incident).session(admin).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(get(candidates).session(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(post(ALERTS + "/{id}/discard", discarded).session(admin).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(post(ALERTS + "/{id}/archive", discarded).session(admin).with(csrf()))
                .andExpect(status().isNoContent());

        mvc.perform(get("/api/notifications").session(officer))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].target.id").value(incident.toString()))
                .andExpect(jsonPath("$[0].target.type").value("INCIDENT"))
                .andExpect(jsonPath("$[0].target.scope").value("ARCHIVED"));
        mvc.perform(get(archived)).andExpect(status().isUnauthorized());
        mvc.perform(get(archived).session(manager))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get(archived).session(manager).param("type", "ALERT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(discarded.toString()));
        mvc.perform(get(archived).session(officer)
                        .param("type", "INCIDENT").param("status", "RESOLVED")
                        .param("detectionType", "MOTION").param("priority", "HIGH")
                        .param("from", "2026-04-01T09:00:00Z").param("to", "2026-04-02T00:00:00Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(incident.toString()))
                .andExpect(jsonPath("$[0].archivedAt").isNotEmpty());
        mvc.perform(get(archived).session(officer)).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get(archived).session(outsider))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void historyCombinesRecoveredDetectionsAndAuditedActionsAcrossTheLinkedCase() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID adminId = reviewers.getLast();
        MockHttpSession manager = login(UserRole.MANAGER);
        MockHttpSession assigned = login(UserRole.FIELD_OFFICER);
        UUID assignedId = reviewers.getLast();
        MockHttpSession outsider = login(UserRole.FIELD_OFFICER);
        UUID alert = pending(true);
        UUID incident = confirm(alert, manager);
        UUID event = UUID.randomUUID();
        UUID start = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO detection_events (event_id, situation_id, kind, sequence, alert_id, camera_id,
                    detection_type, detected_at, received_at, official_priority)
                VALUES (:start, :start, 'INICIO', 1, :alert, :camera, 'MOTION',
                    '2026-01-01T10:00:00Z', '2026-01-01T10:30:00Z', 'LOW')
                """).param("start", start).param("alert", alert).param("camera", cameraId)
                .update();
        jdbc.sql("""
                INSERT INTO detection_events (event_id, situation_id, kind, sequence, alert_id, camera_id,
                    detection_type, priority, detected_at, received_at, official_priority, recovered, previous_max_priority)
                VALUES (:event, :start, 'ACTUALIZACION', 2, :alert, :camera, 'MOTION', 'LOW',
                    '2026-01-01T10:00:00Z', '2026-01-01T11:00:00Z', 'HIGH', TRUE, 'LOW')
                """).param("event", event).param("start", start).param("alert", alert).param("camera", cameraId)
                .update();
        mvc.perform(assign(incident, assignedId, manager).with(csrf())).andExpect(status().isOk());
        mvc.perform(post(ACTIVATION, incident).session(manager).with(csrf())).andExpect(status().isOk());
        mvc.perform(submission(incident, assigned).with(csrf())).andExpect(status().isCreated());
        UUID request = pendingRequestId(incident);
        mvc.perform(rejection(incident, request, manager, "More checks needed").with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(exceptionalClosure(incident, admin, "Verified remotely").with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/incidents/{id}/archive", incident).session(admin).with(csrf()))
                .andExpect(status().isNoContent());
        jdbc.sql("""
                INSERT INTO detection_events (event_id, situation_id, kind, sequence, alert_id, camera_id,
                    detection_type, detected_at, received_at, official_priority, end_reason)
                VALUES (:event, :start, 'FIN_SEGUIMIENTO', 3, :alert, :camera, 'MOTION',
                    '2026-01-01T10:01:00Z', clock_timestamp(), 'HIGH', 'FIN_SOLICITADO')
                """).param("event", UUID.randomUUID()).param("start", start).param("alert", alert)
                .param("camera", cameraId).update();
        mvc.perform(put("/api/cameras/{id}", cameraId).session(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"technicalReference":"%s","status":"INACTIVE"}
                                """.formatted(cameraId)))
                .andExpect(status().isOk());
        assertEquals(1, jdbc.sql("""
                SELECT count(*) FROM audit_events WHERE actor_user_id = :actor AND occurred_at IS NOT NULL
                  AND subject_camera_id = :camera AND event_type = 'CAMERA_DEACTIVATED'
                """).param("actor", adminId).param("camera", cameraId).query(Integer.class).single());

        mvc.perform(get(ALERTS).param("archived", "true").session(manager))
                .andExpect(status().isOk()).andExpect(jsonPath("$[*].id", hasItems(alert.toString())));
        mvc.perform(get(ALERTS + "/{id}/history", alert).session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.archivedAt").isNotEmpty())
                .andExpect(jsonPath("$.maxPriority").value("HIGH"))
                .andExpect(jsonPath("$.incidentId").value(incident.toString()))
                .andExpect(jsonPath("$.cameraId").value(cameraId.toString()))
                .andExpect(jsonPath("$.zoneId").doesNotExist())
                .andExpect(jsonPath("$.entries[0].eventId").value(start.toString()))
                .andExpect(jsonPath("$.entries[0].recovered").doesNotExist())
                .andExpect(jsonPath("$.entries[1].eventId").value(event.toString()))
                .andExpect(jsonPath("$.entries[1].recovered").value(true))
                .andExpect(jsonPath("$.entries[1].detectedAt").value("2026-01-01T10:00:00Z"))
                .andExpect(jsonPath("$.entries[1].receivedAt").value("2026-01-01T11:00:00Z"))
                .andExpect(jsonPath("$.entries[1].details.previousMaxPriority").value("LOW"))
                .andExpect(jsonPath("$.entries[1].details.newMaxPriority").value("HIGH"))
                .andExpect(jsonPath("$.entries[?(@.type == 'CASE_ARCHIVED')].actorId",
                        org.hamcrest.Matchers.contains(adminId.toString())))
                .andExpect(jsonPath("$.entries[?(@.type == 'CASE_ARCHIVED')].details.incidentId",
                        org.hamcrest.Matchers.contains(incident.toString())))
                .andExpect(jsonPath("$.entries[2].type").value("ALERT_CONFIRMED"))
                .andExpect(jsonPath("$.entries[-1].type").value("FIN_SEGUIMIENTO"))
                .andExpect(jsonPath("$.entries[-1].details.endReason").value("FIN_SOLICITADO"))
                .andExpect(jsonPath("$.entries[*].type", hasItems("INCIDENT_OPENED", "INCIDENT_OFFICER_ASSIGNED",
                        "INCIDENT_ACTIVATED", "RESOLUTION_REQUEST_SUBMITTED", "RESOLUTION_REQUEST_REJECTED")))
                .andExpect(jsonPath("$.entries[?(@.type == 'RESOLUTION_REQUEST_SUBMITTED')].details.description",
                        hasItems("Patrol checked the area")))
                .andExpect(jsonPath("$.entries[?(@.type == 'RESOLUTION_REQUEST_REJECTED')].details.reason",
                        hasItems("More checks needed")));
        mvc.perform(get("/api/incidents/{id}/history", incident).session(assigned))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.alertId").value(alert.toString()));
        mvc.perform(get("/api/incidents/{id}/history", incident).session(outsider))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/incidents").param("archived", "true").session(assigned))
                .andExpect(status().isOk()).andExpect(jsonPath("$[*].id", hasItems(incident.toString())));
        mvc.perform(get("/api/incidents").param("archived", "true").session(outsider))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/incidents").session(assigned))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(ALERTS + "/{id}/history", alert).session(assigned))
                .andExpect(status().isForbidden());
    }

    @Test
    void resolvedIncidentReportIsSavedOnceAndDoesNotChangeTheOperationalState() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        MockHttpSession manager = login(UserRole.MANAGER);
        UUID managerId = reviewers.getLast();
        MockHttpSession outsider = login(UserRole.FIELD_OFFICER);
        UUID incident = incidentWithPendingRequest(admin);
        String report = "/api/incidents/{id}/report";
        String summary = "/api/dashboard/summary";
        String payload = """
                {"content":"Area checked by patrol"}
                """;
        mvc.perform(put(report, incident).session(manager).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isConflict());

        UUID reportedAlert = alerts.getLast();
        pending(true);
        mvc.perform(get(summary)).andExpect(status().isUnauthorized());
        mvc.perform(get(summary).session(outsider)).andExpect(status().isForbidden());
        mvc.perform(get(summary).session(manager))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.pendingAlerts").value(1))
                .andExpect(jsonPath("$.activeIncidents").value(1))
                .andExpect(jsonPath("$.pendingHumanReports").value(0));

        mvc.perform(approval(incident, pendingRequestId(incident), manager).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/notifications").session(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$[*].target.id").isEmpty());
        var operationalViews = List.of(summary, "/api/dashboard/active-attention", "/api/map/markers");
        var beforeArchive = new ArrayList<String>();
        for (String view : operationalViews) {
            beforeArchive.add(mvc.perform(get(view).session(admin)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString());
        }

        String alertArchive = ALERTS + "/{id}/archive";
        String incidentArchive = "/api/incidents/{id}/archive";
        mvc.perform(post(incidentArchive, incident).session(manager).with(csrf())).andExpect(status().isForbidden());
        try (var executor = Executors.newFixedThreadPool(2)) {
            var start = new CyclicBarrier(2);
            var first = executor.submit(() -> decisionStatus(start, post(alertArchive, reportedAlert).session(admin)));
            var second = executor.submit(() -> decisionStatus(start, post(incidentArchive, incident).session(admin)));
            assertEquals(204, first.get(10, TimeUnit.SECONDS));
            assertEquals(204, second.get(10, TimeUnit.SECONDS));
        }
        mvc.perform(post(incidentArchive, incident).session(admin).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/notifications").session(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[*].target.id", org.hamcrest.Matchers.everyItem(
                        org.hamcrest.Matchers.is(incident.toString()))))
                .andExpect(jsonPath("$[0].target.scope").value("ARCHIVED"))
                .andExpect(jsonPath("$[1].target.scope").value("ARCHIVED"));
        for (int i = 0; i < operationalViews.size(); i++) {
            mvc.perform(get(operationalViews.get(i)).session(admin)).andExpect(status().isOk())
                    .andExpect(content().json(beforeArchive.get(i)));
        }
        assertEquals(List.of(true), jdbc.sql("""
                SELECT e.occurred_at = a.archived_at
                FROM alerts a JOIN audit_events e ON e.subject_alert_id = a.id
                WHERE a.id = :alertId AND e.event_type = 'CASE_ARCHIVED'
                """).param("alertId", reportedAlert).query(Boolean.class).list());

        mvc.perform(get(summary).session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingAlerts").value(1))
                .andExpect(jsonPath("$.activeIncidents").value(0))
                .andExpect(jsonPath("$.pendingHumanReports").value(1))
                .andExpect(jsonPath("$.pendingReports[0].incidentId").value(incident.toString()));
        mvc.perform(get(report, incident).session(manager))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));
        mvc.perform(get(report, incident).session(outsider)).andExpect(status().isNotFound());
        mvc.perform(put(report, incident).session(outsider).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isForbidden());
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(put(report, incident).session(manager).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(payload))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("COMPLETED"))
                    .andExpect(jsonPath("$.authorId").value(managerId.toString()))
                    .andExpect(jsonPath("$.completedAt").isNotEmpty());
        }
        mvc.perform(put(report, incident).session(manager).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"content":"Different text"}
                                """))
                .andExpect(status().isConflict());
        mvc.perform(get(summary).session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingHumanReports").value(0))
                .andExpect(jsonPath("$.pendingReports.length()").value(0));
        mvc.perform(get(report, incident).session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.alertId").value(reportedAlert.toString()))
                .andExpect(jsonPath("$.content").value("Area checked by patrol"));
        mvc.perform(get("/api/incidents/{id}", incident).session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.maxPriority").value("HIGH"))
                .andExpect(jsonPath("$.humanReportStatus").value("COMPLETED"));
        mvc.perform(get("/api/incidents/{id}/history", incident).session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entries[?(@.type == 'INCIDENT_RESOLVED')].details.mode", hasItems("NORMAL")))
                .andExpect(jsonPath("$.entries[?(@.type == 'CASE_ARCHIVED' || @.type == 'INCIDENT_REPORT_COMPLETED')].type",
                        org.hamcrest.Matchers.contains("CASE_ARCHIVED", "INCIDENT_REPORT_COMPLETED")))
                .andExpect(jsonPath("$.entries[?(@.type == 'INCIDENT_REPORT_COMPLETED')].actorId",
                        org.hamcrest.Matchers.contains(managerId.toString())));
    }

    @Test
    void globalAdminCanDeleteAutomaticReportBeforeIncidentIsResolved() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID alert = pending(true);
        jdbc.sql("UPDATE alerts SET ai_report = 'Automatic report' WHERE id = :id").param("id", alert).update();
        UUID incident = confirm(alert, admin);

        mvc.perform(delete("/api/incidents/{id}/report/automatic", incident).session(admin).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.incidentId").value(incident.toString()))
                .andExpect(jsonPath("$.aiReport").doesNotExist());

        assertEquals(0, jdbc.sql("""
                SELECT count(*) FROM alerts WHERE id = :alert AND ai_report IS NOT NULL
                """).param("alert", alert).query(Integer.class).single());
        assertEquals(1, jdbc.sql("""
                SELECT count(*) FROM audit_events
                WHERE subject_incident_id = :incident AND event_type = 'INCIDENT_AI_REPORT_DELETED'
                """).param("incident", incident).query(Integer.class).single());
    }

    @Test
    void approvalResolvesPendingRequestAndRecordsActorDateAndPendingReport() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        MockHttpSession manager = login(UserRole.MANAGER);
        UUID managerId = reviewers.getLast();
        MockHttpSession officer = login(UserRole.FIELD_OFFICER);
        UUID incident = incidentWithPendingRequest(admin);
        UUID request = pendingRequestId(incident);

        mvc.perform(approval(incident, request, officer).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(approval(incident, UUID.randomUUID(), manager).with(csrf())).andExpect(status().isConflict());
        mvc.perform(approval(incident, request, manager).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(approval(incident, request, admin).with(csrf())).andExpect(status().isConflict());
        mvc.perform(get("/api/incidents/{id}", incident).session(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.humanReportStatus").value("PENDING"));
        assertEquals(List.of("RESOLUTION_REQUEST_APPROVED"), terminalRequestEvents(incident, request));
        mvc.perform(get("/api/notifications").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].eventType").value("RESOLUTION_REQUEST_APPROVED"))
                .andExpect(jsonPath("$[0].referenceId").value(request.toString()));
        assertEquals(1, jdbc.sql("""
                SELECT count(*) FROM audit_events
                WHERE subject_incident_id = :incident AND actor_user_id = :actor
                  AND event_type = 'INCIDENT_RESOLVED' AND occurred_at IS NOT NULL
                  AND details->>'mode' = 'NORMAL' AND details->>'resolutionRequestId' = :request
                """).param("incident", incident).param("actor", managerId)
                .param("request", request.toString()).query(Integer.class).single());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void exceptionalClosureWorksWithoutAssignmentOrRequest(boolean activated) throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        MockHttpSession manager = login(UserRole.MANAGER);
        UUID managerId = reviewers.getLast();
        UUID incident = confirm(pending(true), admin);
        if (activated) {
            mvc.perform(post(ACTIVATION, incident).session(admin).with(csrf())).andExpect(status().isOk());
        }
        mvc.perform(exceptionalClosure(incident, manager, "Verified remotely").with(csrf()))
                .andExpect(status().isForbidden());
        jdbc.sql("INSERT INTO exceptional_incident_closure_grants (user_id) VALUES (:user)")
                .param("user", managerId).update();
        mvc.perform(exceptionalClosure(incident, manager, "  ").with(csrf())).andExpect(status().isBadRequest());
        mvc.perform(exceptionalClosure(incident, manager, "  Verified remotely  ").with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(exceptionalClosure(incident, admin, "Duplicate").with(csrf())).andExpect(status().isConflict());
        assertEquals("RESOLVED", incidentStatus(incident));
        assertEquals(1, jdbc.sql("""
                SELECT count(*) FROM audit_events
                WHERE subject_incident_id = :incident AND actor_user_id = :actor
                  AND event_type = 'INCIDENT_RESOLVED' AND occurred_at IS NOT NULL
                  AND details->>'mode' = 'EXCEPTIONAL' AND details->>'reason' = 'Verified remotely'
                """).param("incident", incident).param("actor", managerId).query(Integer.class).single());
    }

    @Test
    void exceptionalClosureCancelsPendingRequestAndPreservesItsContents() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID adminId = reviewers.getLast();
        UUID incident = incidentWithPendingRequest(admin);
        UUID request = pendingRequestId(incident);

        mvc.perform(exceptionalClosure(incident, admin, "Verified remotely").with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(approval(incident, request, admin).with(csrf())).andExpect(status().isConflict());
        mvc.perform(rejection(incident, request, admin, "Too late").with(csrf())).andExpect(status().isConflict());

        assertEquals("RESOLVED", incidentStatus(incident));
        assertEquals(List.of("RESOLUTION_REQUEST_CANCELLED"), terminalRequestEvents(incident, request));
        assertEquals("Verified remotely", transitionReason(incident, request, adminId, "CANCELLED"));
        assertEquals(1, jdbc.sql("""
                SELECT count(*) FROM resolution_requests
                WHERE id = :id AND status = 'CANCELLED' AND author_id = :author AND submitted_at IS NOT NULL
                  AND description = 'Patrol checked the area' AND reason = 'No further activity'
                """).param("id", request).param("author", adminId).query(Integer.class).single());
    }

    @ParameterizedTest
    @ValueSource(strings = {"approval", "rejection", "removal", "exceptional-closure"})
    void concurrentApprovalLeavesOneValidOutcome(String competingAction) throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID adminId = reviewers.getLast();
        MockHttpSession manager = login(UserRole.MANAGER);
        UUID incident = incidentWithPendingRequest(admin);
        UUID request = pendingRequestId(incident);
        var competingRequest = switch (competingAction) {
            case "approval" -> approval(incident, request, admin);
            case "rejection" -> rejection(incident, request, admin, "More details required");
            case "removal" -> delete(ASSIGNMENT, incident).session(admin);
            case "exceptional-closure" -> exceptionalClosure(incident, admin, "Verified remotely");
            default -> throw new IllegalArgumentException(competingAction);
        };
        var start = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var approval = executor.submit(() -> decisionStatus(start, approval(incident, request, manager)));
            var competitor = executor.submit(() -> decisionStatus(start, competingRequest));
            int approvalStatus = approval.get(10, TimeUnit.SECONDS);
            int competingStatus = competitor.get(10, TimeUnit.SECONDS);
            boolean approvalWon = approvalStatus == 204;
            assertEquals(approvalWon ? 409 : competingAction.equals("removal") ? 200 : 204, competingStatus);
            assertEquals(approvalWon ? 204 : 409, approvalStatus);

            String requestStatus = approvalWon ? "APPROVED" : switch (competingAction) {
                case "approval" -> "APPROVED";
                case "rejection" -> "REJECTED";
                default -> "CANCELLED";
            };
            boolean resolved = "APPROVED".equals(requestStatus) || competingAction.equals("exceptional-closure");
            assertEquals(resolved ? "RESOLVED" : "IN_PROGRESS", incidentStatus(incident));
            assertEquals(requestStatus, jdbc.sql("SELECT status FROM resolution_requests WHERE id = :id")
                    .param("id", request).query(String.class).single());
            assertEquals(List.of("RESOLUTION_REQUEST_" + requestStatus), terminalRequestEvents(incident, request));
            assertEquals(resolved ? 1 : 0, jdbc.sql("""
                    SELECT count(*) FROM audit_events
                    WHERE subject_incident_id = :id AND event_type = 'INCIDENT_RESOLVED'
                    """).param("id", incident).query(Integer.class).single());
            if (!approvalWon && competingAction.equals("exceptional-closure")) {
                assertEquals("Verified remotely", transitionReason(incident, request, adminId, "CANCELLED"));
            }
        }
    }

    private UUID incidentWithPendingRequest(MockHttpSession admin) throws Exception {
        login(UserRole.FIELD_OFFICER);
        UUID incident = confirm(pending(true), admin);
        mvc.perform(assign(incident, reviewers.getLast(), admin).with(csrf())).andExpect(status().isOk());
        mvc.perform(post(ACTIVATION, incident).session(admin).with(csrf())).andExpect(status().isOk());
        mvc.perform(submission(incident, admin).with(csrf())).andExpect(status().isCreated());
        return incident;
    }

    private List<String> terminalRequestEvents(UUID incident, UUID request) {
        return jdbc.sql("""
                SELECT event_type FROM audit_events WHERE subject_incident_id = :incident
                  AND details->>'resolutionRequestId' = :request
                  AND event_type LIKE 'RESOLUTION_REQUEST_%' AND event_type <> 'RESOLUTION_REQUEST_SUBMITTED'
                """).param("incident", incident).param("request", request.toString()).query(String.class).list();
    }

    private int decisionStatus(CyclicBarrier start, MockHttpServletRequestBuilder request) throws Exception {
        start.await(5, TimeUnit.SECONDS);
        return mvc.perform(request.with(csrf())).andReturn().getResponse().getStatus();
    }

    private MockHttpServletRequestBuilder approval(UUID incident, UUID request, MockHttpSession session) {
        return post(RESOLUTION_REQUESTS + "/{requestId}/approval", incident, request).session(session);
    }

    private MockHttpServletRequestBuilder exceptionalClosure(UUID incident, MockHttpSession session, String reason) {
        return post("/api/incidents/{id}/exceptional-closure", incident).session(session)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"reason":"%s"}
                        """.formatted(reason));
    }

    @Test
    void concurrentRejectionAndRemovalProduceOneTerminalTransition() throws Exception {
        MockHttpSession manager = login(UserRole.MANAGER);
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        login(UserRole.FIELD_OFFICER);
        UUID incident = confirm(pending(true), manager);
        mvc.perform(assign(incident, reviewers.getLast(), manager).with(csrf())).andExpect(status().isOk());
        mvc.perform(post(ACTIVATION, incident).session(manager).with(csrf())).andExpect(status().isOk());
        mvc.perform(submission(incident, admin).with(csrf())).andExpect(status().isCreated());
        UUID request = pendingRequestId(incident);
        var start = new CyclicBarrier(2);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var removal = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return mvc.perform(delete(ASSIGNMENT, incident).session(admin).with(csrf()))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.responsibleOfficerId").value(nullValue()));
            });
            var rejection = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return mvc.perform(rejection(incident, request, manager, "More details required").with(csrf()))
                        .andReturn().getResponse().getStatus();
            });
            removal.get(10, TimeUnit.SECONDS);
            int rejectionStatus = rejection.get(10, TimeUnit.SECONDS);
            String finalStatus = jdbc.sql("SELECT status FROM resolution_requests WHERE id = :id")
                    .param("id", request).query(String.class).single();
            assertEquals(rejectionStatus == 204 ? "REJECTED" : "CANCELLED", finalStatus);
            assertEquals("REJECTED".equals(finalStatus) ? 204 : 409, rejectionStatus);
            assertEquals("IN_PROGRESS", incidentStatus(incident));
            assertEquals(List.of("RESOLUTION_REQUEST_" + finalStatus), jdbc.sql("""
                    SELECT event_type FROM audit_events WHERE subject_incident_id = :incident
                      AND details->>'resolutionRequestId' = :request AND event_type <> 'RESOLUTION_REQUEST_SUBMITTED'
                    """).param("incident", incident).param("request", request.toString()).query(String.class).list());
        }
    }

    @Test
    void adminCanSubmitOnlyAfterAnOfficerIsAssigned() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        UUID adminId = reviewers.getLast();
        login(UserRole.FIELD_OFFICER);
        UUID officerId = reviewers.getLast();
        UUID incident = confirm(pending(true), admin);
        mvc.perform(post(ACTIVATION, incident).session(admin).with(csrf())).andExpect(status().isOk());

        mvc.perform(submission(incident, admin).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Assign a responsible officer before requesting resolution"));
        assertEquals(0, submissionAuditCount(incident));
        assertEquals(0, jdbc.sql("SELECT count(*) FROM resolution_requests WHERE incident_id = :id")
                .param("id", incident).query(Integer.class).single());

        mvc.perform(assign(incident, officerId, admin).with(csrf())).andExpect(status().isOk());
        mvc.perform(submission(incident, admin).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.authorId").value(adminId.toString()));
        assertEquals(officerId, jdbc.sql("SELECT responsible_officer_id FROM incidents WHERE id = :id")
                .param("id", incident).query(UUID.class).single());
        assertEquals(1, submissionAuditCount(incident));
    }

    @Test
    void competingSubmissionsCreateOnePendingRequestAndOneAuditEvent() throws Exception {
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        MockHttpSession officer = login(UserRole.FIELD_OFFICER);
        UUID incident = confirm(pending(true), admin);
        mvc.perform(assign(incident, reviewers.getLast(), admin).with(csrf())).andExpect(status().isOk());
        mvc.perform(post(ACTIVATION, incident).session(admin).with(csrf())).andExpect(status().isOk());
        var start = new CyclicBarrier(2);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return mvc.perform(submission(incident, officer).with(csrf())).andReturn().getResponse().getStatus();
            });
            var second = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return mvc.perform(submission(incident, admin).with(csrf())).andReturn().getResponse().getStatus();
            });
            assertEquals(List.of(201, 409), java.util.stream.Stream.of(
                    first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)).sorted().toList());
        }

        assertEquals("IN_PROGRESS", incidentStatus(incident));
        assertEquals(1, submissionAuditCount(incident));
        assertEquals(1, jdbc.sql("""
                SELECT count(*) FROM resolution_requests WHERE incident_id = :id AND status = 'PENDING'
                """).param("id", incident).query(Integer.class).single());
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.sql("""
                INSERT INTO resolution_requests (id, incident_id, author_id, description, reason, submitted_at, status)
                SELECT :duplicate, incident_id, author_id, description, reason, submitted_at, status
                FROM resolution_requests WHERE incident_id = :id
                """).param("duplicate", UUID.randomUUID()).param("id", incident).update());
    }

    private MockHttpServletRequestBuilder submission(UUID incident, MockHttpSession session) {
        return post(RESOLUTION_REQUESTS, incident).session(session)
                .contentType(MediaType.APPLICATION_JSON).content(RESOLUTION_BODY);
    }

    private UUID pendingRequestId(UUID incident) {
        return jdbc.sql("SELECT id FROM resolution_requests WHERE incident_id = :id AND status = 'PENDING'")
                .param("id", incident).query(UUID.class).single();
    }

    private String transitionReason(UUID incident, UUID request, UUID actor, String status) {
        return jdbc.sql("""
                SELECT details->>'reason' FROM audit_events
                WHERE subject_incident_id = :incident AND actor_user_id = :actor
                  AND event_type = :event AND details->>'resolutionRequestId' = :request
                """).param("incident", incident).param("actor", actor).param("event", "RESOLUTION_REQUEST_" + status)
                .param("request", request.toString()).query(String.class).single();
    }

    private MockHttpServletRequestBuilder rejection(UUID incident, UUID request, MockHttpSession session, String reason) {
        return post(RESOLUTION_REQUESTS + "/{requestId}/rejection", incident, request).session(session)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"reason":"%s"}
                        """.formatted(reason));
    }

    private MockHttpServletRequestBuilder reassign(UUID incident, UUID officerId, MockHttpSession session) {
        return put(ASSIGNMENT, incident).session(session).contentType(MediaType.APPLICATION_JSON).content("""
                {"officerId":"%s"}
                """.formatted(officerId));
    }

    private int submissionAuditCount(UUID incident) {
        return jdbc.sql("""
                SELECT count(*) FROM audit_events
                WHERE subject_incident_id = :id AND event_type = 'RESOLUTION_REQUEST_SUBMITTED'
                """).param("id", incident).query(Integer.class).single();
    }

    private MockHttpServletRequestBuilder assign(UUID incident, UUID officerId, MockHttpSession session) {
        var request = post(ASSIGNMENT, incident)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"officerId":"%s"}
                        """.formatted(officerId));
        return session == null ? request : request.session(session);
    }

    private UUID confirm(UUID alert, MockHttpSession session) throws Exception {
        mvc.perform(post(ALERTS + "/{id}/confirmation", alert).session(session).with(csrf()))
                .andExpect(status().isCreated());
        return jdbc.sql("SELECT id FROM incidents WHERE alert_id = :id")
                .param("id", alert).query(UUID.class).single();
    }

    private String incidentStatus(UUID id) {
        return jdbc.sql("SELECT status FROM incidents WHERE id = :id").param("id", id).query(String.class).single();
    }

    private int activationCount(UUID id) {
        return jdbc.sql("""
                SELECT count(*) FROM audit_events WHERE subject_incident_id = :id AND event_type = 'INCIDENT_ACTIVATED'
                """).param("id", id).query(Integer.class).single();
    }

    private UUID activationActor(UUID id) {
        assertEquals(1, activationCount(id));
        return jdbc.sql("""
                SELECT actor_user_id FROM audit_events
                WHERE subject_incident_id = :id AND event_type = 'INCIDENT_ACTIVATED'
                    AND occurred_at IS NOT NULL AND details->>'previousStatus' = 'OPEN'
                    AND details->>'newStatus' = 'IN_PROGRESS'
                """).param("id", id).query(UUID.class).single();
    }

    private void assertConcurrentDecisions(String secondAction) throws Exception {
        UUID id = pending(true);
        MockHttpSession manager = login(UserRole.MANAGER);
        MockHttpSession admin = login(UserRole.GLOBAL_ADMIN);
        CyclicBarrier beforeLock = new CyclicBarrier(2);
        doAnswer(invocation -> {
            beforeLock.await(5, TimeUnit.SECONDS);
            return invocation.callRealMethod();
        }).when(reviews).lock(id);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> decision(manager, id, "confirmation"));
            var second = executor.submit(() -> decision(admin, id, secondAction));
            MvcResult firstResult = first.get(10, TimeUnit.SECONDS);
            MvcResult secondResult = second.get(10, TimeUnit.SECONDS);
            String effectiveStatus = alertStatus(id);
            boolean confirmed = effectiveStatus.equals("CONFIRMED");
            assertEquals(confirmed ? "CONFIRMED" : "DISCARDED", effectiveStatus);
            assertEquals(List.of(confirmed ? 201 : 204, 409),
                    List.of(firstResult.getResponse().getStatus(), secondResult.getResponse().getStatus())
                            .stream().sorted().toList());
            MvcResult conflict = firstResult.getResponse().getStatus() == 409 ? firstResult : secondResult;
            jsonPath("$.detail").value(containsString(effectiveStatus)).match(conflict);
            assertEquals(1, decisionCount(id));
            assertEquals(confirmed ? 1 : 0, incidentCount(id));
            UUID winner = reviewers.get(firstResult.getResponse().getStatus() == 409 ? 1 : 0);
            assertEquals(winner, jdbc.sql("""
                    SELECT actor_user_id FROM audit_events WHERE subject_alert_id = :id
                    """).param("id", id).query(UUID.class).single());
        }
    }

    private MvcResult decision(MockHttpSession session, UUID id, String action) throws Exception {
        return mvc.perform(post(ALERTS + "/{id}/" + action, id).session(session).with(csrf())).andReturn();
    }

    private UUID pending(boolean evidenceAvailable) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO alerts (id, camera_id, detected_at, detection_type, max_priority, evidence_available)
                VALUES (:id, :camera, clock_timestamp(), 'test-detection', 'HIGH', :evidence)
                """).param("id", id).param("camera", cameraId)
                .param("evidence", evidenceAvailable).update();
        alerts.add(id);
        return id;
    }

    private void history(UUID alertId, String description) {
        jdbc.sql("""
                INSERT INTO alert_history (alert_id, occurred_at, description)
                VALUES (:id, clock_timestamp(), :description)
                """).param("id", alertId).param("description", description).update();
    }

    private MockHttpSession login(UserRole role) throws Exception {
        UUID id = UUID.randomUUID();
        Instant now = Instant.now();
        User user = users.save(new User(id, "Test reviewer", id + "@example.com", passwords.encode(PASSWORD),
                role, ActivationStatus.ACTIVATED, true, now, now));
        reviewers.add(id);
        return (MockHttpSession) mvc.perform(post("/api/auth/login").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(user.getEmail(), PASSWORD)))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
    }

    private String alertStatus(UUID id) {
        return jdbc.sql("SELECT status FROM alerts WHERE id = :id").param("id", id).query(String.class).single();
    }

    private void insertIncident(UUID alertId) {
        jdbc.sql("""
                INSERT INTO incidents (id, alert_id, camera_id, max_priority, status)
                VALUES (:id, :alert, :camera, 'HIGH', 'OPEN')
                """).param("id", UUID.randomUUID()).param("alert", alertId).param("camera", cameraId)
                .update();
    }

    private int incidentCount(UUID id) {
        return jdbc.sql("SELECT count(*) FROM incidents WHERE alert_id = :id")
                .param("id", id).query(Integer.class).single();
    }

    private int decisionCount(UUID id) {
        return jdbc.sql("SELECT count(*) FROM audit_events WHERE subject_alert_id = :id")
                .param("id", id).query(Integer.class).single();
    }

    private void assertDecisionAudit(UUID id, UUID reviewer, String event, String reason) {
        assertEquals(1, jdbc.sql("""
                SELECT count(*) FROM audit_events WHERE subject_alert_id = :id AND actor_user_id = :actor
                    AND event_type = :event AND occurred_at IS NOT NULL
                    AND details->>'evidenceAvailable' = 'false' AND details->>'justification' = :reason
                """).param("id", id).param("actor", reviewer).param("event", event).param("reason", reason)
                .query(Integer.class).single());
    }
}
