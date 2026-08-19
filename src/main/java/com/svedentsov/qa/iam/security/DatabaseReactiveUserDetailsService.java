package com.svedentsov.qa.iam.security;

import com.svedentsov.qa.iam.application.IamIdentityNormalizer;
import com.svedentsov.qa.iam.application.IamValidationException;
import com.svedentsov.qa.iam.infrastructure.IamIdentityRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.ReactiveUserDetailsService;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.LinkedHashSet;

@Service
@Primary
@ConditionalOnProperty(
        name = "app.security.identity.jwt.enabled",
        havingValue = "false",
        matchIfMissing = true
)
public class DatabaseReactiveUserDetailsService implements ReactiveUserDetailsService {

    private final IamIdentityRepository repository;
    private final IamIdentityNormalizer normalizer;

    public DatabaseReactiveUserDetailsService(
            IamIdentityRepository repository,
            IamIdentityNormalizer normalizer
    ) {
        this.repository = repository;
        this.normalizer = normalizer;
    }

    @Override
    public Mono<UserDetails> findByUsername(String login) {
        final String normalized;
        try {
            normalized = normalizer.normalizeLogin(login);
        } catch (IamValidationException exception) {
            return Mono.empty();
        }
        return repository.findByLogin(normalized)
                .flatMap(user -> Mono.zip(
                                repository.loadEffectiveAccess(user),
                                repository.findActiveProjectIds(user.id())
                                        .map(java.util.UUID::toString)
                                        .collectList()
                        )
                        .map(parts -> {
                            var access = parts.getT1();
                            LinkedHashSet<String> authorityCodes = new LinkedHashSet<>();
                            access.roles().forEach(role -> authorityCodes.add(role.authority()));
                            authorityCodes.addAll(access.permissions());
                            Instant now = Instant.now();
                            return (UserDetails) new IamUserPrincipal(
                                    user.id(), user.accountType(), user.identitySource(),
                                    user.username(), user.displayName(), user.email(), user.passwordHash(),
                                    user.status(), user.interactiveLoginAllowed(), user.mustChangePassword(),
                                    user.temporaryCredentialExpiresAt(), user.temporaryCredentialUsedAt(),
                                    access.authorizationStamp(), now, now,
                                    access.roles().stream().map(role -> role.authority()).toList(),
                                    access.permissions(),
                                    authorityCodes.stream()
                                            .<GrantedAuthority>map(SimpleGrantedAuthority::new)
                                            .toList(),
                                    parts.getT2()
                            );
                        }));
    }
}
