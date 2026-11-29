package dev.enzo.giacpe.identity.infrastructure.web;

import dev.enzo.giacpe.identity.application.AccountEnrollmentService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class AccountEnrollmentControllerTest {

    @ParameterizedTest
    @ValueSource(strings = {"", "/activate", "ftp://localhost/activate",
            "http://localhost:abc/activate", "https://localhost:65536/activate"})
    void shouldRejectInvalidActivationPageUrlDuringConstruction(String url) {
        var enrollment = mock(AccountEnrollmentService.class);

        var error = assertThrows(IllegalArgumentException.class,
                () -> new AccountEnrollmentController(enrollment, url));

        assertTrue(error.getMessage().contains("giacpe.activation-page-url"));
    }
}
