package dev.enzo.giacpe.identity.infrastructure.security;

import dev.enzo.giacpe.identity.domain.model.ActivationStatus;
import dev.enzo.giacpe.identity.domain.model.User;
import dev.enzo.giacpe.identity.domain.repository.UserRepository;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class DatabaseUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;

    public DatabaseUserDetailsService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public UserDetails loadUserByUsername(String email)
            throws UsernameNotFoundException {

        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new UsernameNotFoundException("User not found"));

        boolean canAuthenticate =
                user.getActivationStatus() == ActivationStatus.ACTIVATED
                        && user.isEnabled();

        String passwordHash = user.getPasswordHash() != null
                ? user.getPasswordHash()
                : "";

        return new AccountPrincipal(user, passwordHash, canAuthenticate);
    }

    static final class AccountPrincipal extends org.springframework.security.core.userdetails.User {

        private final UUID userId;
        private final Instant accessChangedAt;

        private AccountPrincipal(User user, String passwordHash, boolean enabled) {
            super(user.getEmail(), passwordHash, enabled, true, true, true,
                    List.of(new SimpleGrantedAuthority("ROLE_" + user.getUserRole().name())));
            this.userId = user.getUserId();
            this.accessChangedAt = user.getUpdatedAt();
        }

        boolean matchesAccount(User user) {
            return userId.equals(user.getUserId()) && accessChangedAt.equals(user.getUpdatedAt());
        }
    }
}
