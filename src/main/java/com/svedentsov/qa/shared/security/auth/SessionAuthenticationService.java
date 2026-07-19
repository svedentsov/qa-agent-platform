package com.svedentsov.qa.shared.security.auth;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.authentication.UserDetailsRepositoryReactiveAuthenticationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.ReactiveUserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import reactor.core.publisher.Mono;

/**
 * Keeps the concrete authentication manager out of the bean type registry so
 * Spring Boot can still provision its configurable local UserDetailsService.
 */
public class SessionAuthenticationService {

    private final UserDetailsRepositoryReactiveAuthenticationManager authenticationManager;

    public SessionAuthenticationService(
            ReactiveUserDetailsService userDetailsService,
            ObjectProvider<PasswordEncoder> passwordEncoder
    ) {
        this.authenticationManager = new UserDetailsRepositoryReactiveAuthenticationManager(userDetailsService);
        passwordEncoder.ifAvailable(authenticationManager::setPasswordEncoder);
    }

    public Mono<Authentication> authenticate(Authentication candidate) {
        return authenticationManager.authenticate(candidate);
    }

    public UserDetailsRepositoryReactiveAuthenticationManager authenticationManager() {
        return authenticationManager;
    }
}
