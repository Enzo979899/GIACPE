package dev.enzo.giacpe.alert.incident.resolution.domain.model;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;
import java.util.UUID;

import static dev.enzo.giacpe.alert.incident.resolution.domain.model.ResolutionRequest.Status.PENDING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ResolutionRequestTest {

    @ParameterizedTest
    @EnumSource(value = ResolutionRequest.Status.class, names = "PENDING", mode = EnumSource.Mode.EXCLUDE)
    void onlyPendingRequestsCanTransitionToATerminalState(ResolutionRequest.Status terminal) {
        var pending = ResolutionRequest.submit(UUID.randomUUID(), UUID.randomUUID(), "Patrol completed",
                "Area under control", Instant.now());
        assertEquals(PENDING, pending.status());
        assertThrows(IllegalStateException.class, () -> pending.transitionTo(PENDING));

        var finished = pending.transitionTo(terminal);
        assertEquals(new ResolutionRequest(pending.id(), pending.incidentId(), pending.authorId(),
                pending.description(), pending.reason(), pending.submittedAt(), terminal), finished);
        for (var status : ResolutionRequest.Status.values()) {
            assertThrows(IllegalStateException.class, () -> finished.transitionTo(status));
        }
    }
}
