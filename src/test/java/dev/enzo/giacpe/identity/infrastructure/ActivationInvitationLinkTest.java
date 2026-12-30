package dev.enzo.giacpe.identity.infrastructure;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ActivationInvitationLinkTest {

    @ParameterizedTest
    @ValueSource(strings = {"/activate", "ftp://localhost/activate",
            "http://localhost:abc/activate", "https://localhost:65536/activate"})
    void shouldRejectInvalidActivationPageUrlDuringConstruction(String url) {
        var error = assertThrows(IllegalArgumentException.class,
                () -> new ActivationInvitationLink(url, new MockEnvironment()));

        assertTrue(error.getMessage().contains("giacpe.activation-page-url"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://localhost:8080/activate", "http://LOCALHOST./activate",
            "http://app.localhost/activate", "http://localhost.localdomain/activate",
            "http://127.0.0.2/activate", "http://0.0.0.0/activate", "http://[::1]/activate",
            "http://[::ffff:127.0.0.1]/activate", "http://2130706433/activate", "http://0x7f000001/activate"})
    void shouldRejectLocalActivationLinksWithoutADevelopmentProfile(String url) {
        var error = assertThrows(IllegalArgumentException.class,
                () -> new ActivationInvitationLink(url, new MockEnvironment()));

        assertTrue(error.getMessage().contains("GIACPE_ACTIVATION_PAGE_URL"));
    }

    @Test
    void shouldDefaultToLocalhostInDevelopment() {
        var environment = new MockEnvironment();
        environment.setActiveProfiles("dev");

        var activationLink = new ActivationInvitationLink("", environment);

        assertEquals("http://localhost:8080/activate#token=sample", activationLink.forToken("sample"));
    }

    @Test
    void shouldRejectLocalhostWhenTheProductionProfileIsAlsoActive() {
        var environment = new MockEnvironment();
        environment.setActiveProfiles("dev", "prod");

        assertThrows(IllegalArgumentException.class,
                () -> new ActivationInvitationLink("http://localhost:8080/activate", environment));
    }
}
