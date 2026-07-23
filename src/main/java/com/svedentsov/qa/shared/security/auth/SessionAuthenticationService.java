package com.svedentsov.qa.shared.security.auth;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.authentication.UserDetailsRepositoryReactiveAuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.AccountStatusException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.ReactiveUserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.security.SecureRandom;
import java.util.Base64;

/**
 * Keeps the concrete authentication manager out of the bean type registry so
 * Spring Boot can still provision its configurable local UserDetailsService.
 */
public class SessionAuthenticationService {

    private final UserDetailsRepositoryReactiveAuthenticationManager authenticationManager;
    private final UserDetails timingOnlyMissingUser;
    private final PasswordEncoder passwordEncoder;

    public SessionAuthenticationService(
            ReactiveUserDetailsService userDetailsService,
            ObjectProvider<PasswordEncoder> passwordEncoder
    ) {
        PasswordEncoder encoder = passwordEncoder.getIfAvailable(
                PasswordEncoderFactories::createDelegatingPasswordEncoder
        );
        this.passwordEncoder = encoder;
        byte[] randomCredential = new byte[32];
        new SecureRandom().nextBytes(randomCredential);
        this.timingOnlyMissingUser = User.withUsername("__missing_login_timing_only__")
                .password(encoder.encode(Base64.getEncoder().encodeToString(randomCredential)))
                .authorities(java.util.List.of())
                .build();
        ReactiveUserDetailsService timingSafeLookup = username -> userDetailsService
                .findByUsername(username)
                .switchIfEmpty(Mono.just(timingOnlyMissingUser));
        this.authenticationManager = new UserDetailsRepositoryReactiveAuthenticationManager(
                timingSafeLookup
        );
        this.authenticationManager.setPasswordEncoder(encoder);
    }

    public Mono<Authentication> authenticate(Authentication candidate) {
        return authenticationManager.authenticate(candidate)
                .filter(authentication -> authentication.getPrincipal() != timingOnlyMissingUser)
                .switchIfEmpty(Mono.error(() -> new BadCredentialsException(
                        "Invalid Credentials"
                )))
                .onErrorResume(AccountStatusException.class, failure -> Mono.fromCallable(() ->
                                passwordEncoder.matches(
                                        String.valueOf(candidate.getCredentials()),
                                        timingOnlyMissingUser.getPassword()
                                )
                        )
                        .subscribeOn(Schedulers.boundedElastic())
                        .then(Mono.error(failure)));
    }

    public UserDetailsRepositoryReactiveAuthenticationManager authenticationManager() {
        return authenticationManager;
    }
}
