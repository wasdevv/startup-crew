package dev.wasdevv.crew.web.security;

import dev.wasdevv.crew.application.port.UserRepository;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

public final class CrewUserDetailsService implements UserDetailsService {

    private final UserRepository users;

    public CrewUserDetailsService(UserRepository users) {
        this.users = users;
    }

    @Override
    public UserDetails loadUserByUsername(String email) {
        return users.findByEmail(AdminBootstrap.normalize(email))
                .map(account -> new CrewUser(account.id(), account.email(), account.passwordHash()))
                .orElseThrow(() -> new UsernameNotFoundException("Conta inexistente"));
    }
}
