package dev.enzo.giacpe.identity.infrastructure.security;

import dev.enzo.giacpe.identity.domain.repository.UserRepository;
import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.security.web.session.ConcurrentSessionFilter;
import org.springframework.security.web.session.HttpSessionEventPublisher;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
            SecurityContextRepository securityContextRepository,
            CsrfTokenRepository csrfTokenRepository,
            UserRepository userRepository,
            SessionRegistry sessionRegistry
    ) throws Exception {

        http
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(
                                "/actuator/health",
                                "/api/auth/csrf",
                                "/api/auth/login"
                        ).permitAll()
                        .requestMatchers(HttpMethod.GET, "/activate").permitAll()
                        .requestMatchers(HttpMethod.GET, "/swagger-ui.html", "/swagger-ui/**",
                                "/v3/api-docs", "/v3/api-docs/**", "/v3/api-docs.yaml")
                        .hasRole("GLOBAL_ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/auth/me", "/api/notifications")
                        .authenticated()
                        .requestMatchers(HttpMethod.PUT, "/api/notifications/*/read")
                        .authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/dashboard/active-attention", "/api/map/markers")
                        .hasAnyRole("GLOBAL_ADMIN", "MANAGER", "FIELD_OFFICER")
                        .requestMatchers(HttpMethod.GET, "/api/dashboard/summary")
                        .hasAnyRole("GLOBAL_ADMIN", "MANAGER")
                        .requestMatchers(HttpMethod.POST, "/api/users/activation")
                        .permitAll()
                        .requestMatchers(HttpMethod.POST,
                                "/api/users/preauthorizations",
                                "/api/users/*/activation-invitation/renew")
                        .hasRole("GLOBAL_ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/users")
                        .hasRole("GLOBAL_ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/users/*/access")
                        .hasRole("GLOBAL_ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/users/field-officers", "/api/users/*/plan")
                        .hasAnyRole("GLOBAL_ADMIN", "MANAGER")
                        .requestMatchers(HttpMethod.PUT, "/api/users/*/plan")
                        .hasAnyRole("GLOBAL_ADMIN", "MANAGER")
                        .requestMatchers(HttpMethod.DELETE, "/api/users/*/plan")
                        .hasAnyRole("GLOBAL_ADMIN", "MANAGER")
                        .requestMatchers(HttpMethod.GET, "/api/cameras", "/api/cameras/*")
                        .hasAnyRole("GLOBAL_ADMIN", "MANAGER")
                        .requestMatchers(HttpMethod.POST, "/api/cameras")
                        .hasRole("GLOBAL_ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/cameras/*", "/api/cameras/*/video-source", "/api/cameras/*/status")
                        .hasRole("GLOBAL_ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/api/cameras/*", "/api/users/*")
                        .hasRole("GLOBAL_ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/plans",
                                "/api/plans/*", "/api/plans/*/image")
                        .hasAnyRole("GLOBAL_ADMIN", "MANAGER")
                        .requestMatchers(HttpMethod.POST, "/api/plans", "/api/plans/*/cameras")
                        .hasRole("GLOBAL_ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/plans/*/activation", "/api/plans/*/deactivation",
                                "/api/plans/*/cameras/*", "/api/plans/*/restoration")
                        .hasRole("GLOBAL_ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/api/plans/*",
                                "/api/plans/*/cameras/*")
                        .hasRole("GLOBAL_ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/alerts", "/api/alerts/*", "/api/alerts/*/history",
                                "/api/alerts/*/evidence", "/api/alerts/*/evidence/*/content")
                        .hasAnyRole("GLOBAL_ADMIN", "MANAGER")
                        .requestMatchers(HttpMethod.GET, "/api/cases/archived")
                        .hasAnyRole("GLOBAL_ADMIN", "MANAGER", "FIELD_OFFICER")
                        .requestMatchers(HttpMethod.GET, "/api/cases/archive-candidates")
                        .hasRole("GLOBAL_ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/alerts/*/archive", "/api/incidents/*/archive")
                        .hasRole("GLOBAL_ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/alerts/*/evidence/*/suppression")
                        .hasRole("GLOBAL_ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/alerts/*/confirmation", "/api/alerts/*/discard",
                                "/api/incidents/*/activation", "/api/incidents/*/assignment",
                                "/api/incidents/*/resolution-requests/*/rejection",
                                "/api/incidents/*/resolution-requests/*/approval", "/api/incidents/*/exceptional-closure")
                        .hasAnyRole("GLOBAL_ADMIN", "MANAGER")
                        .requestMatchers(HttpMethod.PUT, "/api/incidents/*/assignment", "/api/incidents/*/report")
                        .hasAnyRole("GLOBAL_ADMIN", "MANAGER")
                        .requestMatchers(HttpMethod.DELETE, "/api/incidents/*/assignment")
                        .hasAnyRole("GLOBAL_ADMIN", "MANAGER")
                        .requestMatchers(HttpMethod.DELETE, "/api/incidents/*/report/*", "/api/incidents/*/evidence/*")
                        .hasRole("GLOBAL_ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/incidents/*/resolution-requests")
                        .hasAnyRole("GLOBAL_ADMIN", "FIELD_OFFICER")
                        .requestMatchers(HttpMethod.GET, "/api/incidents", "/api/incidents/*",
                                "/api/incidents/*/history", "/api/incidents/*/report",
                                "/api/incidents/*/evidence", "/api/incidents/*/evidence/*/content")
                        .hasAnyRole("GLOBAL_ADMIN", "MANAGER", "FIELD_OFFICER")
                        .requestMatchers(HttpMethod.POST, "/api/video-analysis/jobs")
                        .hasRole("GLOBAL_ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/video-analysis/jobs", "/api/video-analysis/jobs/*",
                                "/api/video-analysis/jobs/*/playback",
                                "/api/video-analysis/jobs/*/events",
                                "/api/video-analysis/jobs/*/detections",
                                "/api/video-analysis/jobs/*/detections/status",
                                "/api/video-analysis/jobs/*/unassociated-evidence",
                                "/api/video-analysis/jobs/*/unassociated-evidence/*/content")
                        .hasAnyRole("GLOBAL_ADMIN", "MANAGER")
                        .anyRequest().denyAll()
                )
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(
                                new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)
                        )
                )
                .securityContext(context -> context
                        .securityContextRepository(securityContextRepository)
                )
                .addFilterAfter(
                        new ConcurrentSessionFilter(
                                sessionRegistry,
                                event -> event.getResponse()
                                        .sendError(HttpStatus.UNAUTHORIZED.value())
                        ),
                        SecurityContextHolderFilter.class
                )
                .addFilterAfter(
                        new ActiveAccountFilter(userRepository),
                        AnonymousAuthenticationFilter.class
                )
                .csrf(csrf -> csrf
                        .csrfTokenRepository(csrfTokenRepository)
                )
                .formLogin(form -> form.disable())
                .httpBasic(basic -> basic.disable())
                .logout(logout -> logout
                        .logoutUrl("/api/auth/logout")
                        .invalidateHttpSession(true)
                        .clearAuthentication(true)
                        .logoutSuccessHandler((request, response, authentication) ->
                                response.setStatus(HttpStatus.NO_CONTENT.value()))
                );

        return http.build();
    }

    @Bean
    public AuthenticationProvider authenticationProvider(
            UserDetailsService userDetailsService,
            PasswordEncoder passwordEncoder) {

        DaoAuthenticationProvider provider =
                new DaoAuthenticationProvider(userDetailsService);

        provider.setPasswordEncoder(passwordEncoder);

        return provider;
    }

    @Bean
    public AuthenticationManager authenticationManager(
            AuthenticationProvider authenticationProvider) {

        return new ProviderManager(authenticationProvider);
    }

    @Bean
    public SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    public CsrfTokenRepository csrfTokenRepository() {
        return new HttpSessionCsrfTokenRepository();
    }
    @Bean
    public SessionRegistry sessionRegistry() {
        return new SessionRegistryImpl();
    }

    @Bean
    public HttpSessionEventPublisher httpSessionEventPublisher() {
        return new HttpSessionEventPublisher();
    }
}
