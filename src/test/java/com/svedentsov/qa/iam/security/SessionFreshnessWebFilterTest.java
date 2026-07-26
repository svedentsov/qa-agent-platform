package com.svedentsov.qa.iam.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.config.IamSecurityProperties;
import com.svedentsov.qa.iam.domain.EffectiveAccess;
import com.svedentsov.qa.iam.domain.IamAccountType;
import com.svedentsov.qa.iam.domain.IamIdentitySource;
import com.svedentsov.qa.iam.domain.IamRoleGrant;
import com.svedentsov.qa.iam.domain.IamUserRecord;
import com.svedentsov.qa.iam.domain.IamUserStatus;
import com.svedentsov.qa.iam.infrastructure.IamIdentityRepository;
import com.svedentsov.qa.shared.security.auth.SecurityJsonResponseWriter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.http.server.reactive.MockServerHttpResponse;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.web.server.context.ServerSecurityContextRepository;
import org.springframework.security.web.server.csrf.ServerCsrfTokenRepository;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import org.springframework.web.server.WebSession;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SessionFreshnessWebFilterTest {

    private IamIdentityRepository identities;
    private ServerSecurityContextRepository contexts;
    private ServerCsrfTokenRepository csrf;
    private IamSecurityProperties properties;
    private LocalAuthorizationRevocationBus revocations;
    private SessionFreshnessWebFilter filter;

    @BeforeEach
    void setUp() {
        identities = mock(IamIdentityRepository.class);
        contexts = mock(ServerSecurityContextRepository.class);
        csrf = mock(ServerCsrfTokenRepository.class);
        properties = new IamSecurityProperties();
        revocations = new LocalAuthorizationRevocationBus();
        when(contexts.save(any(), isNull())).thenReturn(Mono.empty());
        when(csrf.saveToken(any(), isNull())).thenReturn(Mono.empty());
        filter = new SessionFreshnessWebFilter(
                identities,
                properties,
                contexts,
                csrf,
                new SecurityJsonResponseWriter(new ObjectMapper()),
                revocations
        );
    }

    @Test
    void currentStampContinuesChainExactlyOnce() {
        IamUserPrincipal principal = principal(false, "stamp", Instant.now());
        when(identities.findById(principal.userId())).thenReturn(Mono.just(user(principal.userId())));
        when(identities.loadEffectiveAccess(any(IamUserRecord.class)))
                .thenReturn(Mono.just(access("stamp")));
        when(identities.recordActivity(any(), any(), any())).thenReturn(Mono.empty());
        AtomicInteger invocations = new AtomicInteger();
        WebFilterChain chain = exchange -> {
            invocations.incrementAndGet();
            return Mono.empty();
        };

        StepVerifier.create(filter.filter(exchange(HttpMethod.GET, "/api/v1/projects", principal), chain))
                .verifyComplete();

        assertThat(invocations).hasValue(1);
        verify(contexts, never()).save(any(), isNull());
    }

    @Test
    void staleStampInvalidatesSessionAndReturnsJson401() {
        IamUserPrincipal principal = principal(false, "old-stamp", Instant.now());
        when(identities.findById(principal.userId())).thenReturn(Mono.just(user(principal.userId())));
        when(identities.loadEffectiveAccess(any(IamUserRecord.class)))
                .thenReturn(Mono.just(access("new-stamp")));
        AtomicInteger invocations = new AtomicInteger();
        ServerWebExchange exchange = exchange(HttpMethod.GET, "/api/v1/projects", principal);

        StepVerifier.create(filter.filter(exchange, ignored -> {
                    invocations.incrementAndGet();
                    return Mono.empty();
                }))
                .verifyComplete();

        assertThat(invocations).hasValue(0);
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(body(exchange)).contains("SESSION_STALE");
        verify(contexts).save(any(), isNull());
        verify(csrf).saveToken(any(), isNull());
    }

    @Test
    void temporaryCredentialCanOnlyReachMeLogoutAndPasswordChange() {
        IamUserPrincipal principal = principal(true, "stamp", Instant.now());
        when(identities.findById(principal.userId())).thenReturn(Mono.just(user(principal.userId())));
        when(identities.loadEffectiveAccess(any(IamUserRecord.class)))
                .thenReturn(Mono.just(access("stamp")));
        ServerWebExchange denied = exchange(HttpMethod.GET, "/api/v1/projects", principal);

        StepVerifier.create(filter.filter(denied, ignored -> Mono.error(
                        new AssertionError("restricted request reached application")
                )))
                .verifyComplete();
        assertThat(denied.getResponse().getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(body(denied))
                .contains("PASSWORD_CHANGE_REQUIRED");

        when(identities.recordActivity(any(), any(), any())).thenReturn(Mono.empty());
        AtomicInteger allowed = new AtomicInteger();
        StepVerifier.create(filter.filter(
                        exchange(HttpMethod.POST, "/api/v1/users/me/password", principal),
                        ignored -> {
                            allowed.incrementAndGet();
                            return Mono.empty();
                        }
                ))
                .verifyComplete();
        assertThat(allowed).hasValue(1);
    }

    @Test
    void absoluteTimeoutIsIndependentOfActivity() {
        properties.setAbsoluteSessionTimeout(java.time.Duration.ofHours(1));
        IamUserPrincipal principal = principal(false, "stamp", Instant.now().minusSeconds(3601));
        ServerWebExchange exchange = exchange(HttpMethod.GET, "/api/v1/projects", principal);

        StepVerifier.create(filter.filter(exchange, ignored -> Mono.empty())).verifyComplete();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(body(exchange)).contains("SESSION_EXPIRED");
        verify(identities, never()).findById(any());
    }

    @Test
    void longLivedStreamIsCancelledWithinAuthorizationLeaseAfterRevocation() {
        properties.setAuthorizationLease(Duration.ofMillis(20));
        IamUserPrincipal principal = principal(false, "stamp", Instant.now());
        when(identities.findById(principal.userId()))
                .thenReturn(Mono.just(user(principal.userId())), Mono.empty());
        when(identities.loadEffectiveAccess(any(IamUserRecord.class)))
                .thenReturn(Mono.just(access("stamp")));
        when(identities.recordActivity(any(), any(), any())).thenReturn(Mono.empty());
        Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
                principal, null, principal.getAuthorities()
        );
        ServerWebExchange exchange = MockServerWebExchange.from(
                        MockServerHttpRequest.get("/api/v1/events/stream")
                                .accept(org.springframework.http.MediaType.TEXT_EVENT_STREAM)
                                .build())
                .mutate().principal(Mono.just(authentication)).build();

        StepVerifier.create(filter.filter(exchange, ignored -> Mono.never()))
                .expectError(SessionAuthorizationRevokedException.class)
                .verify(Duration.ofSeconds(1));

        verify(contexts).save(any(), isNull());
    }

    @Test
    void localLogoutSignalImmediatelyCancelsLongLivedStream() {
        IamUserPrincipal principal = principal(false, "stamp", Instant.now());
        when(identities.findById(principal.userId())).thenReturn(Mono.just(user(principal.userId())));
        when(identities.loadEffectiveAccess(any(IamUserRecord.class)))
                .thenReturn(Mono.just(access("stamp")));
        when(identities.recordActivity(any(), any(), any())).thenReturn(Mono.empty());
        Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
                principal, null, principal.getAuthorities()
        );
        ServerWebExchange exchange = MockServerWebExchange.from(
                        MockServerHttpRequest.get("/api/v1/events/stream")
                                .accept(org.springframework.http.MediaType.TEXT_EVENT_STREAM)
                                .build())
                .mutate().principal(Mono.just(authentication)).build();

        StepVerifier.create(filter.filter(exchange, ignored -> Mono.never()))
                .then(() -> revocations.revokeUser(principal.userId()))
                .expectError(SessionAuthorizationRevokedException.class)
                .verify(Duration.ofSeconds(1));

        verify(contexts).save(any(), isNull());
    }

    @Test
    void committedLongLivedResponseRevocationCompletesQuietlyAndInvalidatesServerSession() {
        IamUserPrincipal principal = principal(false, "stamp", Instant.now());
        when(identities.findById(principal.userId())).thenReturn(Mono.just(user(principal.userId())));
        when(identities.loadEffectiveAccess(any(IamUserRecord.class)))
                .thenReturn(Mono.just(access("stamp")));
        when(identities.recordActivity(any(), any(), any())).thenReturn(Mono.empty());
        ServerWebExchange exchange = exchange(HttpMethod.GET, "/api/v1/events/stream", principal);
        WebSession session = exchange.getSession().block();
        assertThat(session).isNotNull();
        session.start();
        session.getAttributes().put("sentinel", "value");
        exchange.getResponse().setComplete().block();
        assertThat(exchange.getResponse().isCommitted()).isTrue();

        StepVerifier.create(filter.filter(exchange, ignored -> Mono.never()))
                .then(() -> revocations.revokeUser(principal.userId()))
                .verifyComplete();

        assertThat(session.isStarted()).isFalse();
        assertThat(session.getAttributes()).isEmpty();
        verify(contexts, never()).save(any(), isNull());
        verify(csrf, never()).saveToken(any(), isNull());
    }

    @Test
    void responseCommitAfterSecurityContextCleanupSkipsCsrfMutation() {
        IamUserPrincipal principal = principal(false, "stamp", Instant.now());
        when(identities.findById(principal.userId())).thenReturn(Mono.just(user(principal.userId())));
        when(identities.loadEffectiveAccess(any(IamUserRecord.class)))
                .thenReturn(Mono.just(access("stamp")));
        when(identities.recordActivity(any(), any(), any())).thenReturn(Mono.empty());
        ServerWebExchange exchange = exchange(HttpMethod.GET, "/api/v1/events/stream", principal);
        WebSession session = exchange.getSession().block();
        assertThat(session).isNotNull();
        session.start();
        session.getAttributes().put("sentinel", "value");
        when(contexts.save(any(), isNull())).thenReturn(Mono.defer(() ->
                exchange.getResponse().setComplete()
        ));

        StepVerifier.create(filter.filter(exchange, ignored -> Mono.never()))
                .then(() -> revocations.revokeUser(principal.userId()))
                .verifyComplete();

        assertThat(exchange.getResponse().isCommitted()).isTrue();
        assertThat(session.isStarted()).isFalse();
        assertThat(session.getAttributes()).isEmpty();
        verify(contexts).save(any(), isNull());
        verify(csrf, never()).saveToken(any(), isNull());
    }

    @Test
    void responseCommitRaceDuringCredentialCleanupDoesNotMaskRevocationSignal() {
        IamUserPrincipal principal = principal(false, "stamp", Instant.now());
        when(identities.findById(principal.userId())).thenReturn(Mono.just(user(principal.userId())));
        when(identities.loadEffectiveAccess(any(IamUserRecord.class)))
                .thenReturn(Mono.just(access("stamp")));
        when(identities.recordActivity(any(), any(), any())).thenReturn(Mono.empty());
        ServerWebExchange exchange = exchange(HttpMethod.GET, "/api/v1/events/stream", principal);
        WebSession session = exchange.getSession().block();
        assertThat(session).isNotNull();
        session.start();
        session.getAttributes().put("sentinel", "value");
        when(csrf.saveToken(any(), isNull())).thenReturn(Mono.defer(() ->
                exchange.getResponse().setComplete()
                        .then(Mono.error(new IllegalStateException("response already committed")))
        ));

        StepVerifier.create(filter.filter(exchange, ignored -> Mono.never()))
                .then(() -> revocations.revokeUser(principal.userId()))
                .verifyComplete();

        assertThat(exchange.getResponse().isCommitted()).isTrue();
        assertThat(session.isStarted()).isFalse();
        assertThat(session.getAttributes()).isEmpty();
        verify(contexts).save(any(), isNull());
        verify(csrf).saveToken(any(), isNull());
    }

    @Test
    void uncommittedCleanupFailureStillInvalidatesServerSession() {
        IamUserPrincipal principal = principal(false, "stamp", Instant.now());
        when(identities.findById(principal.userId())).thenReturn(Mono.just(user(principal.userId())));
        when(identities.loadEffectiveAccess(any(IamUserRecord.class)))
                .thenReturn(Mono.just(access("stamp")));
        when(identities.recordActivity(any(), any(), any())).thenReturn(Mono.empty());
        ServerWebExchange exchange = exchange(HttpMethod.GET, "/api/v1/events/stream", principal);
        WebSession session = exchange.getSession().block();
        assertThat(session).isNotNull();
        session.start();
        session.getAttributes().put("sentinel", "value");
        IllegalStateException cleanupFailure = new IllegalStateException("context cleanup failed");
        when(contexts.save(any(), isNull())).thenReturn(Mono.error(cleanupFailure));

        StepVerifier.create(filter.filter(exchange, ignored -> Mono.never()))
                .then(() -> revocations.revokeUser(principal.userId()))
                .expectErrorSatisfies(error -> assertThat(error).isSameAs(cleanupFailure))
                .verify(Duration.ofSeconds(1));

        assertThat(exchange.getResponse().isCommitted()).isFalse();
        assertThat(session.isStarted()).isFalse();
        assertThat(session.getAttributes()).isEmpty();
        verify(contexts).save(any(), isNull());
        verify(csrf, never()).saveToken(any(), isNull());
    }

    @Test
    void streamRouteIsMonitoredEvenWhenClientOmitsAcceptHeader() {
        IamUserPrincipal principal = principal(false, "stamp", Instant.now());
        when(identities.findById(principal.userId())).thenReturn(Mono.just(user(principal.userId())));
        when(identities.loadEffectiveAccess(any(IamUserRecord.class)))
                .thenReturn(Mono.just(access("stamp")));
        when(identities.recordActivity(any(), any(), any())).thenReturn(Mono.empty());
        ServerWebExchange exchange = exchange(
                HttpMethod.POST, "/api/v1/orchestration/ask-stream-v2", principal
        );

        StepVerifier.create(filter.filter(exchange, ignored -> Mono.never()))
                .then(() -> revocations.revokeUser(principal.userId()))
                .expectError(SessionAuthorizationRevokedException.class)
                .verify(Duration.ofSeconds(1));
    }

    @Test
    void wildcardAcceptDoesNotTurnOrdinaryRequestIntoRevocationStream() {
        IamUserPrincipal principal = principal(false, "stamp", Instant.now());
        when(identities.findById(principal.userId())).thenReturn(Mono.just(user(principal.userId())));
        when(identities.loadEffectiveAccess(any(IamUserRecord.class)))
                .thenReturn(Mono.just(access("stamp")));
        when(identities.recordActivity(any(), any(), any())).thenReturn(Mono.empty());
        Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
                principal, null, principal.getAuthorities()
        );
        ServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest
                        .post("/api/v1/auth/logout")
                        .accept(MediaType.ALL)
                        .build())
                .mutate().principal(Mono.just(authentication)).build();

        StepVerifier.create(filter.filter(exchange, ignored ->
                        Mono.fromRunnable(() -> revocations.revokeUser(principal.userId()))))
                .verifyComplete();
    }

    private ServerWebExchange exchange(HttpMethod method, String path, IamUserPrincipal principal) {
        Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
                principal, null, principal.getAuthorities()
        );
        return MockServerWebExchange.from(MockServerHttpRequest.method(method, path).build())
                .mutate().principal(Mono.just(authentication)).build();
    }

    private String body(ServerWebExchange exchange) {
        return ((MockServerHttpResponse) exchange.getResponse()).getBodyAsString().block();
    }

    private IamUserPrincipal principal(
            boolean mustChangePassword,
            String stamp,
            Instant sessionStartedAt
    ) {
        UUID userId = UUID.fromString("50000000-0000-0000-0000-000000000001");
        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_USER"));
        return new IamUserPrincipal(
                userId, IamAccountType.HUMAN, IamIdentitySource.LOCAL,
                "user", "User", null, "{argon2}hash", IamUserStatus.ACTIVE,
                true, mustChangePassword,
                mustChangePassword ? Instant.now().plusSeconds(3600) : null,
                null, stamp, Instant.now(), sessionStartedAt,
                List.of("ROLE_USER"), Set.of("PLATFORM_USE"), authorities
        );
    }

    private IamUserRecord user(UUID userId) {
        Instant now = Instant.now();
        return new IamUserRecord(
                userId, IamAccountType.HUMAN, IamIdentitySource.LOCAL,
                "user", "user", null, null, "User", "{argon2}hash",
                IamUserStatus.ACTIVE, true, false, null, null,
                1, now, now, now, now, now, 0
        );
    }

    private EffectiveAccess access(String stamp) {
        return new EffectiveAccess(
                List.of(new IamRoleGrant(
                        UUID.fromString("00000000-0000-0000-0000-000000000002"),
                        "USER", "User", true, true, 1
                )),
                Set.of("PLATFORM_USE"),
                Map.of(),
                stamp
        );
    }
}
