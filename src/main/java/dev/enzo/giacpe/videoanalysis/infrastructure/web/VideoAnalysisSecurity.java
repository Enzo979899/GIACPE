package dev.enzo.giacpe.videoanalysis.infrastructure.web;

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
class VideoAnalysisSecurity {

    @Bean
    @Order(2)
    SecurityFilterChain videoAnalysisMachineFilterChain(HttpSecurity http) throws Exception {
        var paths = PathPatternRequestMatcher.withDefaults();
        return http.securityMatcher(new OrRequestMatcher(
                        paths.matcher(HttpMethod.GET, "/api/video-analysis/jobs/*/video"),
                        paths.matcher(HttpMethod.PUT, "/api/video-analysis/jobs/*/status"),
                        paths.matcher(HttpMethod.PUT, "/api/video-analysis/jobs/*/detections/*"),
                        paths.matcher(HttpMethod.PUT, "/api/video-analysis/jobs/*/progress")))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
                .build();
    }
}
