package dev.enzo.giacpe.identity.infrastructure;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.regex.Pattern;

@Component
public class ActivationInvitationLink {

    private static final Pattern NUMERIC_HOST = Pattern.compile("(?:[0-9]+|0x[0-9a-f]*)(?:\\.(?:[0-9]+|0x[0-9a-f]*))*");
    private static final Pattern DOTTED_DECIMAL = Pattern.compile("(?:0|[1-9][0-9]{0,2})(?:\\.(?:0|[1-9][0-9]{0,2})){3}");
    private final URI activationPageUrl;

    public ActivationInvitationLink(@Value("${giacpe.activation-page-url}") String configuredUrl,
                                    Environment environment) {
        boolean localProfile = environment.matchesProfiles("(dev | test) & !prod");
        if (configuredUrl.isBlank()) {
            this.activationPageUrl = localProfile ? URI.create("http://localhost:8080/activate") : null;
            return;
        }

        String error = "giacpe.activation-page-url must be an absolute HTTP or HTTPS URL with a valid host and port";
        URI url;
        try {
            url = new URI(configuredUrl).parseServerAuthority();
        } catch (URISyntaxException exception) {
            throw new IllegalArgumentException(error);
        }

        String scheme = url.getScheme();
        int port = url.getPort();
        if ((!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))
                || url.getHost() == null || port == 0 || port > 65535) {
            throw new IllegalArgumentException(error);
        }
        if (!localProfile && isLocalHost(url.getHost())) {
            throw new IllegalArgumentException("GIACPE_ACTIVATION_PAGE_URL must use a non-loopback host outside dev and test");
        }
        this.activationPageUrl = url;
    }

    public void requireConfigured() {
        if (activationPageUrl == null) {
            throw new IllegalArgumentException("GIACPE_ACTIVATION_PAGE_URL is required when SMTP_HOST is configured");
        }
    }

    public String forToken(String token) {
        requireConfigured();
        return activationPageUrl.resolve("#token=" + token).toASCIIString();
    }

    private static boolean isLocalHost(String configuredHost) {
        String host = configuredHost.toLowerCase(Locale.ROOT).replaceFirst("\\.$", "");
        if (host.equals("localhost") || host.endsWith(".localhost") || host.equals("localhost.localdomain")) {
            return true;
        }
        if (!host.startsWith("[") && !NUMERIC_HOST.matcher(host).matches()) {
            return false;
        }
        if (!host.startsWith("[") && !DOTTED_DECIMAL.matcher(host).matches()) {
            return true;
        }
        try {
            InetAddress address = InetAddress.getByName(host);
            return address.isLoopbackAddress() || address.isAnyLocalAddress();
        } catch (UnknownHostException exception) {
            return true;
        }
    }
}
