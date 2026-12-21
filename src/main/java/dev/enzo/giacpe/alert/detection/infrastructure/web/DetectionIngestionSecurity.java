package dev.enzo.giacpe.alert.detection.infrastructure.web;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

@Configuration
@EnableConfigurationProperties(DetectionCredentialProperties.class)
class DetectionIngestionSecurity {

    @Bean
    @Order(1)
    SecurityFilterChain detectionIngestionFilterChain(HttpSecurity http) throws Exception {
        var paths = PathPatternRequestMatcher.withDefaults();
        return http
                .securityMatcher(new OrRequestMatcher(
                        paths.matcher(HttpMethod.POST, DetectionIngestionController.PATH),
                        paths.matcher(HttpMethod.POST, DetectionDeliveryCompletionController.PATH),
                        paths.matcher(HttpMethod.POST, DetectionDeliveryCompletionController.RECOVERY_PATH),
                        paths.matcher(HttpMethod.PUT, EvidenceDeliveryController.PATH),
                        paths.matcher(HttpMethod.PUT, UnassociatedEvidenceDeliveryController.PATH),
                        paths.matcher(HttpMethod.GET, DetectionTrackingController.END_REQUESTS_PATH),
                        paths.matcher(HttpMethod.POST, DetectionCommunicationController.HEARTBEAT_PATH),
                        paths.matcher(HttpMethod.POST, DetectionCommunicationController.FAILURE_PATH)))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
                .build();
    }
}
