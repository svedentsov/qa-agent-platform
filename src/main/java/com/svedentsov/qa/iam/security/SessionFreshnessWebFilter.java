package com.svedentsov.qa.iam.security;

import com.svedentsov.qa.iam.config.IamSecurityProperties;
import com.svedentsov.qa.iam.domain.IamAccountType;
import com.svedentsov.qa.iam.domain.IamUserStatus;
import com.svedentsov.qa.iam.infrastructure.IamIdentityRepository;
import com.svedentsov.qa.shared.security.auth.AuthError;
import com.svedentsov.qa.shared.security.auth.SecurityJsonResponseWriter;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.server.context.ServerSecurityContextRepository;
import org.springframework.security.web.server.csrf.ServerCsrfTokenRepository;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import org.springframework.web.server.WebSession;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;

import java.time.Instant;
import java.util.Set;

public class SessionFreshnessWebFilter implements WebFilter {

    private static final Set<String> TEMPORARY_CREDENTIAL_ALLOWED_POSTS = Set.of(
            "/api/v1/auth/logout",
            "/api/v1/users/me/password"
    );

    private final IamIdentityRepository repository;
    private final IamSecurityProperties properties;
    private final ServerSecurityContextRepository securityContextRepository;
    private final ServerCsrfTokenRepository csrfTokenRepository;
    private final SecurityJsonResponseWriter responseWriter;
    private final LocalAuthorizationRevocationBus revocations;

    public SessionFreshnessWebFilter(
            IamIdentityRepository repository,
            IamSecurityProperties properties,
            ServerSecurityContextRepository securityContextRepository,
            ServerCsrfTokenRepository csrfTokenRepository,
            SecurityJsonResponseWriter responseWriter,
            LocalAuthorizationRevocationBus revocations
    ) {
        this.repository = repository;
        this.properties = properties;
        this.securityContextRepository = securityContextRepository;
        this.csrfTokenRepository = csrfTokenRepository;
        this.responseWriter = responseWriter;
        this.revocations = revocations;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        return exchange.getPrincipal()
                .filter(Authentication.class::isInstance)
                .cast(Authentication.class)
                .map(Authentication::getPrincipal)
                .filter(IamUserPrincipal.class::isInstance)
                .cast(IamUserPrincipal.class)
                .flatMap(principal -> validate(exchange, chain, principal).thenReturn(Boolean.TRUE))
                .switchIfEmpty(Mono.defer(() -> chain.filter(exchange).thenReturn(Boolean.FALSE)))
                .then();
    }

    private Mono<Void> validate(
            ServerWebExchange exchange,
            WebFilterChain chain,
            IamUserPrincipal principal
    ) {
        Instant now = Instant.now();
        if (!principal.sessionStartedAt().plus(properties.getAbsoluteSessionTimeout()).isAfter(now)) {
            return invalidate(exchange, "SESSION_EXPIRED", "The session reached its absolute lifetime.");
        }
        return repository.findById(principal.userId())
                .filter(user -> user.status() == IamUserStatus.ACTIVE)
                .filter(user -> user.accountType() == IamAccountType.HUMAN)
                .filter(user -> user.interactiveLoginAllowed())
                .flatMap(user -> repository.loadEffectiveAccess(user)
                        .filter(access -> access.authorizationStamp().equals(principal.authorizationStamp()))
                        .flatMap(access -> {
                            Mono<Void> continuation;
                            if (principal.mustChangePassword() && !allowedForTemporaryCredential(exchange)) {
                                continuation = responseWriter.write(
                                        exchange,
                                        HttpStatus.FORBIDDEN,
                                        new AuthError(
                                                "PASSWORD_CHANGE_REQUIRED",
                                                "The temporary credential must be changed before using the platform."
                                        )
                                );
                            } else {
                                Instant threshold = now.minus(properties.getActivityUpdateInterval());
                                continuation = repository.recordActivity(principal.userId(), now, threshold)
                                        .then(continueRequest(exchange, chain, principal));
                            }
                            return continuation.thenReturn(Boolean.TRUE);
                        }))
                .switchIfEmpty(Mono.defer(() -> invalidate(
                                exchange,
                                "SESSION_STALE",
                                "The account or access grants changed. Sign in again."
                        ).thenReturn(Boolean.FALSE)))
                .then();
    }

    private Mono<Void> continueRequest(
            ServerWebExchange exchange,
            WebFilterChain chain,
            IamUserPrincipal principal
    ) {
        Mono<Void> request = chain.filter(exchange);
        if (!isLongLived(exchange)) {
            return request;
        }
        Mono<Void> monitor = Mono.defer(() -> isCurrent(principal)
                        .flatMap(current -> current
                                ? Mono.empty()
                                : revokeLongLived(exchange)))
                .delaySubscription(properties.getAuthorizationLease())
                .repeat()
                .then();
        Mono<Void> localRevocation = revocations.nextFor(principal.userId())
                .flatMap(ignored -> revokeLongLived(exchange));
        return Mono.firstWithSignal(request, monitor, localRevocation).then();
    }

    private Mono<Boolean> isCurrent(IamUserPrincipal principal) {
        if (!principal.sessionStartedAt().plus(properties.getAbsoluteSessionTimeout()).isAfter(Instant.now())) {
            return Mono.just(false);
        }
        return repository.findById(principal.userId())
                .filter(user -> user.status() == IamUserStatus.ACTIVE)
                .filter(user -> user.accountType() == IamAccountType.HUMAN)
                .filter(user -> user.interactiveLoginAllowed())
                .flatMap(repository::loadEffectiveAccess)
                .map(access -> access.authorizationStamp().equals(principal.authorizationStamp()))
                .defaultIfEmpty(false);
    }

    private Mono<Void> revokeLongLived(ServerWebExchange exchange) {
        return exchange.getSession()
                .flatMap(session -> clearAuthenticationStateUnlessCommitted(exchange)
                        .onErrorResume(cleanupFailure -> session.invalidate()
                                .then(Mono.error(cleanupFailure)))
                        .then(session.invalidate()))
                .then(Mono.defer(() -> exchange.getResponse().isCommitted()
                        ? Mono.empty()
                        : Mono.error(new SessionAuthorizationRevokedException())));
    }

    private Mono<Void> clearAuthenticationStateUnlessCommitted(ServerWebExchange exchange) {
        return Mono.defer(() -> {
            if (exchange.getResponse().isCommitted()) {
                return Mono.empty();
            }
            return securityContextRepository.save(exchange, null)
                    .then(clearCsrfTokenUnlessCommitted(exchange));
        });
    }

    private Mono<Void> clearCsrfTokenUnlessCommitted(ServerWebExchange exchange) {
        return Mono.defer(() -> {
            if (exchange.getResponse().isCommitted()) {
                return Mono.empty();
            }
            return csrfTokenRepository.saveToken(exchange, null)
                    .onErrorResume(IllegalStateException.class, failure ->
                            exchange.getResponse().isCommitted()
                                    ? Mono.empty()
                                    : Mono.error(failure));
        });
    }

    private boolean isLongLived(ServerWebExchange exchange) {
        boolean eventStream = exchange.getRequest().getHeaders().getAccept().stream()
                .anyMatch(mediaType -> "text".equalsIgnoreCase(mediaType.getType())
                        && "event-stream".equalsIgnoreCase(mediaType.getSubtype()));
        String path = exchange.getRequest().getPath().value();
        boolean eventStreamPath = path.endsWith("/stream")
                || path.matches(".*-stream(?:-v\\d+)?$");
        String upgrade = exchange.getRequest().getHeaders().getUpgrade();
        return eventStream || eventStreamPath || "websocket".equalsIgnoreCase(upgrade);
    }

    private boolean allowedForTemporaryCredential(ServerWebExchange exchange) {
        String path = exchange.getRequest().getPath().value();
        if (HttpMethod.GET.equals(exchange.getRequest().getMethod())
                && "/api/v1/auth/me".equals(path)) {
            return true;
        }
        return HttpMethod.POST.equals(exchange.getRequest().getMethod())
                && TEMPORARY_CREDENTIAL_ALLOWED_POSTS.contains(path);
    }

    private Mono<Void> invalidate(ServerWebExchange exchange, String code, String message) {
        return securityContextRepository.save(exchange, null)
                .then(csrfTokenRepository.saveToken(exchange, null))
                .then(exchange.getSession().flatMap(WebSession::invalidate))
                .then(responseWriter.write(exchange, HttpStatus.UNAUTHORIZED, new AuthError(code, message)));
    }
}
