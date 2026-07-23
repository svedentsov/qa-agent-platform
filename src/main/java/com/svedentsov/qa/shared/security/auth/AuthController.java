package com.svedentsov.qa.shared.security.auth;

import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceipt;
import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceiptWriter;
import com.svedentsov.qa.iam.security.IamLoginLifecycleService;
import com.svedentsov.qa.iam.security.IamUserPrincipal;
import com.svedentsov.qa.iam.security.LocalAuthorizationRevocationBus;
import jakarta.validation.Valid;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.server.context.ServerSecurityContextRepository;
import org.springframework.security.web.server.csrf.ServerCsrfTokenRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebSession;
import reactor.core.publisher.Mono;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/auth")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.REACTIVE)
@ConditionalOnProperty(
        name = "app.security.identity.jwt.enabled",
        havingValue = "false",
        matchIfMissing = true
)
public class AuthController {

    private final SessionAuthenticationService authenticationService;
    private final ServerSecurityContextRepository securityContextRepository;
    private final ServerCsrfTokenRepository csrfTokenRepository;
    private final LoginAttemptLimiter loginAttemptLimiter;
    private final AuthAuditLogger auditLogger;
    private final AuthCanonicalAuditProducer canonicalAudit;
    private final AuditRuntimeSourceReceiptWriter runtimeReceipts;
    private final IamLoginLifecycleService loginLifecycleService;
    private final LocalAuthorizationRevocationBus revocations;

    public AuthController(
            SessionAuthenticationService authenticationService,
            ServerSecurityContextRepository securityContextRepository,
            ServerCsrfTokenRepository csrfTokenRepository,
            LoginAttemptLimiter loginAttemptLimiter,
            AuthAuditLogger auditLogger,
            ObjectProvider<AuthCanonicalAuditProducer> canonicalAudit,
            ObjectProvider<AuditRuntimeSourceReceiptWriter> runtimeReceipts,
            ObjectProvider<IamLoginLifecycleService> loginLifecycleService,
            ObjectProvider<LocalAuthorizationRevocationBus> revocations
    ) {
        this.authenticationService = authenticationService;
        this.securityContextRepository = securityContextRepository;
        this.csrfTokenRepository = csrfTokenRepository;
        this.loginAttemptLimiter = loginAttemptLimiter;
        this.auditLogger = auditLogger;
        this.canonicalAudit = canonicalAudit.getIfAvailable(
                AuthCanonicalAuditProducer::failClosedUnconfigured
        );
        this.runtimeReceipts = runtimeReceipts.getIfAvailable(
                AuditRuntimeSourceReceiptWriter::failClosedUnconfigured
        );
        this.loginLifecycleService = loginLifecycleService.getIfAvailable();
        this.revocations = revocations.getIfAvailable();
    }

    @PostMapping("/login")
    public Mono<AuthSessionResponse> login(
            @Valid @RequestBody LoginRequest request,
            ServerWebExchange exchange
    ) {
        preventCaching(exchange);
        UUID attemptId = UUID.randomUUID();
        String username = request.username().trim();
        String remoteAddress = remoteAddress(exchange);
        return loginAttemptLimiter.tryAcquire(username, remoteAddress)
                .flatMap(throttle -> {
                    if (!throttle.permitted()) {
                        auditLogger.loginThrottled(
                                username, remoteAddress, throttle.retryAfterSeconds()
                        );
                        Instant occurredAt = Instant.now();
                        return runtimeReceipt(
                                        "auth.login.throttled", "login_attempt",
                                        attemptId, occurredAt
                                )
                                .then(canonicalAudit.loginThrottled(attemptId, occurredAt))
                                .then(Mono.error(new LoginRateLimitExceededException(
                                        throttle.retryAfterSeconds()
                                )));
                    }

                    Authentication candidate = UsernamePasswordAuthenticationToken.unauthenticated(
                            username,
                            request.password()
                    );
                    return authenticationService.authenticate(candidate)
                            .switchIfEmpty(Mono.error(InvalidCredentialsException::new))
                            .onErrorMap(
                                    AuthenticationException.class,
                                    ignored -> new InvalidCredentialsException()
                            )
                            .flatMap(authentication -> loginLifecycleService == null
                                    ? Mono.just(authentication)
                                    : loginLifecycleService.completeSuccessfulAuthentication(
                                            authentication, request.password()
                                    ))
                            .flatMap(authentication -> loginAttemptLimiter
                                    .onAuthenticationSuccess(username, remoteAddress)
                                    .then(Mono.defer(() -> {
                                        Instant occurredAt = Instant.now();
                                        return runtimeReceipt(
                                                        "auth.login.succeeded", "login_attempt",
                                                        attemptId, occurredAt
                                                )
                                                .then(canonicalAudit.loginSucceeded(
                                                        attemptId, occurredAt, authentication
                                                ))
                                                .then(establishSession(exchange, authentication))
                                                .thenReturn(authentication);
                                    })))
                            .map(authentication -> {
                                auditLogger.loginSucceeded(
                                        authentication.getName(), remoteAddress,
                                        isAdministrator(authentication)
                                );
                                return new AuthSessionResponse(AuthUser.from(authentication));
                            })
                            .onErrorResume(InvalidCredentialsException.class, failure -> {
                                auditLogger.loginFailed(username, remoteAddress);
                                return loginAttemptLimiter
                                        .onAuthenticationFailure(username, remoteAddress)
                                        .then(Mono.defer(() -> {
                                            Instant occurredAt = Instant.now();
                                            return runtimeReceipt(
                                                            "auth.login.failed", "login_attempt",
                                                            attemptId, occurredAt
                                                    )
                                                    .then(canonicalAudit.loginFailed(
                                                            attemptId, occurredAt
                                                    ))
                                                    .then(Mono.error(failure));
                                        }));
                            });
                });
    }

    @PostMapping("/reauthenticate")
    public Mono<AuthSessionResponse> reauthenticate(
            @Valid @RequestBody ReauthenticationRequest request,
            ServerWebExchange exchange
    ) {
        preventCaching(exchange);
        UUID attemptId = UUID.randomUUID();
        String remoteAddress = remoteAddress(exchange);
        return authenticated(exchange)
                .switchIfEmpty(Mono.error(AuthenticationRequiredException::new))
                .flatMap(current -> {
                    String username = current.getName();
                    return loginAttemptLimiter.tryAcquire(username, remoteAddress)
                            .flatMap(throttle -> {
                                if (!throttle.permitted()) {
                                    auditLogger.loginThrottled(
                                            username, remoteAddress, throttle.retryAfterSeconds()
                                    );
                                    Instant occurredAt = Instant.now();
                                    return runtimeReceipt(
                                                    "auth.login.throttled",
                                                    "reauthentication_attempt",
                                                    attemptId, occurredAt
                                            )
                                            .then(canonicalAudit.reauthenticationThrottled(
                                                    attemptId, occurredAt
                                            ))
                                            .then(Mono.error(new LoginRateLimitExceededException(
                                                    throttle.retryAfterSeconds()
                                            )));
                                }
                                Authentication candidate =
                                        UsernamePasswordAuthenticationToken.unauthenticated(
                                                username, request.password()
                                        );
                                return authenticationService.authenticate(candidate)
                                        .switchIfEmpty(Mono.error(InvalidCredentialsException::new))
                                        .onErrorMap(
                                                AuthenticationException.class,
                                                ignored -> new InvalidCredentialsException()
                                        )
                                        .flatMap(refreshed -> {
                                            Authentication rebound = bindReauthenticatedSession(
                                                    current, refreshed
                                            );
                                            return loginAttemptLimiter
                                                    .onAuthenticationSuccess(
                                                            username, remoteAddress
                                                    )
                                                    .then(Mono.defer(() -> {
                                                        Instant occurredAt = Instant.now();
                                                        return runtimeReceipt(
                                                                        "auth.reauthentication.succeeded",
                                                                        "reauthentication_attempt",
                                                                        attemptId, occurredAt
                                                                )
                                                                .then(canonicalAudit
                                                                        .reauthenticationSucceeded(
                                                                                attemptId,
                                                                                occurredAt,
                                                                                rebound
                                                                        ))
                                                                .then(establishSession(
                                                                        exchange, rebound
                                                                ))
                                                                .thenReturn(rebound);
                                                    }));
                                        })
                                        .map(refreshed -> {
                                            auditLogger.reauthenticated(
                                                    username, remoteAddress,
                                                    isAdministrator(refreshed)
                                            );
                                            return new AuthSessionResponse(
                                                    AuthUser.from(refreshed)
                                            );
                                        })
                                        .onErrorResume(
                                                InvalidCredentialsException.class,
                                                failure -> {
                                                    auditLogger.loginFailed(
                                                            username, remoteAddress
                                                    );
                                                    return loginAttemptLimiter
                                                            .onAuthenticationFailure(
                                                                    username, remoteAddress
                                                            )
                                                            .then(Mono.defer(() -> {
                                                                Instant occurredAt = Instant.now();
                                                                return runtimeReceipt(
                                                                                "auth.login.failed",
                                                                                "reauthentication_attempt",
                                                                                attemptId, occurredAt
                                                                        )
                                                                        .then(canonicalAudit
                                                                                .reauthenticationFailed(
                                                                                        attemptId,
                                                                                        occurredAt
                                                                                ))
                                                                        .then(Mono.error(failure));
                                                            }));
                                                }
                                        );
                            });
                });
    }

    /**
     * This endpoint is permitAll at the filter-chain level so an anonymous call
     * can materialize the CSRF cookie. It still returns the normal JSON 401
     * contract until an authenticated server-side principal is present.
     */
    @GetMapping("/me")
    public Mono<AuthSessionResponse> me(ServerWebExchange exchange) {
        preventCaching(exchange);
        return authenticated(exchange)
                .map(authentication -> new AuthSessionResponse(AuthUser.from(authentication)))
                .switchIfEmpty(Mono.error(AuthenticationRequiredException::new));
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> logout(ServerWebExchange exchange) {
        preventCaching(exchange);
        UUID operationId = UUID.randomUUID();
        Mono<LogoutIdentity> identity = authenticated(exchange)
                .map(authentication -> new LogoutIdentity(
                        authentication,
                        authentication.getName(),
                        authentication.getPrincipal() instanceof IamUserPrincipal principal
                                ? principal.userId()
                                : null
                ))
                .defaultIfEmpty(new LogoutIdentity(null, "unknown", null));
        String remoteAddress = remoteAddress(exchange);
        return identity.flatMap(logoutIdentity -> {
            Mono<Void> canonicalWrite = logoutIdentity.authentication() == null
                    ? Mono.empty()
                    : logoutAudit(operationId, logoutIdentity.authentication());
            return terminateLocalSession(exchange, logoutIdentity, remoteAddress)
                    .then(canonicalWrite);
        });
    }

    static Authentication bindReauthenticatedSession(
            Authentication current,
            Authentication refreshed
    ) {
        IamUserPrincipal currentPrincipal = iamPrincipal(current);
        IamUserPrincipal refreshedPrincipal = iamPrincipal(refreshed);
        if (!currentPrincipal.userId().equals(refreshedPrincipal.userId())
                || !current.getName().equalsIgnoreCase(refreshed.getName())) {
            throw new IllegalStateException(
                    "Reauthentication principal does not match the current IAM session"
            );
        }

        IamUserPrincipal reboundPrincipal = currentPrincipal.withAuthenticatedAt(
                refreshedPrincipal.authenticatedAt()
        );
        UsernamePasswordAuthenticationToken rebound =
                UsernamePasswordAuthenticationToken.authenticated(
                        reboundPrincipal,
                        null,
                        reboundPrincipal.getAuthorities()
                );
        rebound.setDetails(current.getDetails());
        return rebound;
    }

    private static IamUserPrincipal iamPrincipal(Authentication authentication) {
        if (authentication == null
                || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof IamUserPrincipal principal)) {
            throw new IllegalStateException("Authenticated IAM principal is required");
        }
        if (principal.userId() == null
                || principal.sessionStartedAt() == null
                || principal.authenticatedAt() == null) {
            throw new IllegalStateException("Authenticated IAM principal is incomplete");
        }
        return principal;
    }

    private Mono<Void> terminateLocalSession(
            ServerWebExchange exchange,
            LogoutIdentity logoutIdentity,
            String remoteAddress
    ) {
        return securityContextRepository.save(exchange, null)
                .then(csrfTokenRepository.saveToken(exchange, null))
                .then(exchange.getSession().flatMap(WebSession::invalidate))
                .then(Mono.fromRunnable(() -> {
                    auditLogger.loggedOut(logoutIdentity.username(), remoteAddress);
                    if (revocations != null && logoutIdentity.userId() != null) {
                        revocations.revokeUser(logoutIdentity.userId());
                    }
                }));
    }

    private Mono<Void> establishSession(ServerWebExchange exchange, Authentication authentication) {
        if (authentication instanceof AbstractAuthenticationToken token) {
            token.eraseCredentials();
        }
        SecurityContextImpl securityContext = new SecurityContextImpl(authentication);
        return exchange.getSession()
                .flatMap(WebSession::changeSessionId)
                .then(securityContextRepository.save(exchange, securityContext));
    }

    private Mono<Void> logoutAudit(UUID operationId, Authentication authentication) {
        Instant occurredAt = Instant.now();
        return runtimeReceipt("auth.logout.completed", "logout_request", operationId, occurredAt)
                .then(canonicalAudit.logoutCompleted(operationId, occurredAt, authentication));
    }

    private Mono<Void> runtimeReceipt(
            String eventType,
            String sourceRecordType,
            UUID sourceId,
            Instant occurredAt
    ) {
        return runtimeReceipts.register(new AuditRuntimeSourceReceipt(
                "authentication-boundary",
                eventType,
                occurredAt,
                "auth",
                sourceRecordType,
                sourceId.toString(),
                0
        ));
    }

    private Mono<Authentication> authenticated(ServerWebExchange exchange) {
        return exchange.getPrincipal()
                .filter(Authentication.class::isInstance)
                .cast(Authentication.class)
                .filter(authentication -> authentication.isAuthenticated()
                        && !(authentication instanceof AnonymousAuthenticationToken));
    }

    private boolean isAdministrator(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
    }

    private String remoteAddress(ServerWebExchange exchange) {
        InetSocketAddress remote = exchange.getRequest().getRemoteAddress();
        if (remote == null) {
            return "unknown";
        }
        InetAddress address = remote.getAddress();
        return address == null ? remote.getHostString() : address.getHostAddress();
    }

    private void preventCaching(ServerWebExchange exchange) {
        exchange.getResponse().getHeaders().setCacheControl("no-store");
        exchange.getResponse().getHeaders().setPragma("no-cache");
    }

    private record LogoutIdentity(Authentication authentication, String username, UUID userId) {
    }
}
