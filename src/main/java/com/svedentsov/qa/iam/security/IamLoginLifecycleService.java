package com.svedentsov.qa.iam.security;

import com.svedentsov.qa.iam.infrastructure.IamIdentityRepository;
import com.svedentsov.qa.shared.security.auth.InvalidCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.time.Instant;

@Service
public class IamLoginLifecycleService {

    private final IamIdentityRepository repository;
    private final DatabaseReactiveUserDetailsService userDetailsService;
    private final PasswordEncoder passwordEncoder;

    public IamLoginLifecycleService(
            IamIdentityRepository repository,
            DatabaseReactiveUserDetailsService userDetailsService,
            PasswordEncoder passwordEncoder
    ) {
        this.repository = repository;
        this.userDetailsService = userDetailsService;
        this.passwordEncoder = passwordEncoder;
    }

    public Mono<Authentication> completeSuccessfulAuthentication(
            Authentication authentication,
            String rawPassword
    ) {
        if (!(authentication.getPrincipal() instanceof IamUserPrincipal principal)) {
            return Mono.just(authentication);
        }
        Instant now = Instant.now();
        String currentHash = principal.getPassword();
        Mono<Void> update = principal.usesTemporaryCredential()
                ? repository.consumeTemporaryCredential(principal.userId(), now)
                        .filter(Boolean::booleanValue)
                        .switchIfEmpty(Mono.error(InvalidCredentialsException::new))
                        .then()
                : repository.recordSuccessfulLogin(principal.userId(), now);
        return update.then(Mono.defer(() -> {
            if (currentHash == null || !passwordEncoder.upgradeEncoding(currentHash)) {
                return Mono.just(authentication);
            }
            return Mono.fromCallable(() -> passwordEncoder.encode(rawPassword))
                    .subscribeOn(Schedulers.boundedElastic())
                    .flatMap(upgraded -> repository.replacePassword(
                            principal.userId(), currentHash, upgraded, false
                    ))
                    .filter(Boolean::booleanValue)
                    .switchIfEmpty(Mono.error(InvalidCredentialsException::new))
                    .then(userDetailsService.findByUsername(principal.getUsername()))
                    .cast(UserDetails.class)
                    .map(refreshed -> UsernamePasswordAuthenticationToken.authenticated(
                            refreshed, null, refreshed.getAuthorities()
                    ));
        }));
    }
}
