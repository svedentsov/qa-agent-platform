package com.svedentsov.qa.shared.security.auth;

import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceiptWriter;
import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceipt;
import com.svedentsov.qa.iam.security.IamSecurityMetrics;
import com.svedentsov.qa.iam.domain.IamAccountType;
import com.svedentsov.qa.iam.domain.IamIdentitySource;
import com.svedentsov.qa.iam.domain.IamUserStatus;
import com.svedentsov.qa.iam.security.IamUserPrincipal;
import com.svedentsov.qa.iam.security.LocalAuthorizationRevocationBus;
import com.svedentsov.qa.shared.config.WebFluxConfig;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import com.svedentsov.qa.orchestration.retirement.LegacyHttpTrafficObservationFilter;
import com.svedentsov.qa.orchestration.security.OrchestrationAuthorizationWebFilter;
import com.svedentsov.qa.shared.exception.GlobalExceptionHandler;
import com.svedentsov.qa.shared.web.RateLimitFilter;
import com.svedentsov.qa.tms.infrastructure.config.WebConfig;
import com.svedentsov.qa.shared.security.CsrfTokenCookieWebFilter;
import com.svedentsov.qa.shared.security.SessionIdentitySecurityConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.test.autoconfigure.web.reactive.WebFluxTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.ReactiveUserDetailsService;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import reactor.core.Disposable;
import reactor.core.publisher.Mono;

import static org.assertj.core.api.Assertions.assertThat;

@WebFluxTest(
        controllers = {AuthController.class, PreAuthSessionTestController.class},
        excludeFilters = @ComponentScan.Filter(
                type = FilterType.ASSIGNABLE_TYPE,
                classes = {
                        LegacyHttpTrafficObservationFilter.class,
                        OrchestrationAuthorizationWebFilter.class,
                        GlobalExceptionHandler.class,
                        RateLimitFilter.class,
                        WebConfig.class
                }
        ),
        properties = {
                "app.security.identity.jwt.enabled=false",
                "app.security.auth.login-throttle.user-ip-capacity=2",
                "app.security.auth.login-throttle.user-ip-refill=15m",
                "app.security.auth.login-throttle.username-capacity=100",
                "app.security.auth.login-throttle.username-refill=15m",
                "app.security.auth.login-throttle.ip-capacity=100",
                "app.security.auth.login-throttle.ip-refill=15m",
                "app.security.auth.login-throttle.max-tracked-keys=300",
                "app.security.cors.allowed-origin-patterns=http://localhost:*",
                "app.integrations.neo4j.password=test-only-password"
        }
)
@Import({
        SessionIdentitySecurityConfiguration.class,
        CsrfTokenCookieWebFilter.class,
        LoginAttemptLimiter.class,
        IamSecurityMetrics.class,
        AuthAuditLogger.class,
        AuthExceptionHandler.class,
        SecurityJsonResponseWriter.class,
        ApiAwareAuthenticationEntryPoint.class,
        JsonAccessDeniedHandler.class,
        WebFluxConfig.class,
        AuthSessionWebTest.UserConfiguration.class
})
class AuthSessionWebTest {

    private static final String USERNAME = "qa.lead@example.test";
    private static final String PASSWORD = "correct horse battery staple";
    private static final UUID USER_ID = UUID.fromString("50000000-0000-0000-0000-000000000099");
    private static final UUID OTHER_USER_ID = UUID.fromString("50000000-0000-0000-0000-000000000100");
    private static final Instant AUTHENTICATION_EPOCH = Instant.parse("2026-07-19T09:00:00Z");

    private final WebTestClient client;
    private final CorsConfigurationSource corsConfigurationSource;
    private final LocalAuthorizationRevocationBus revocations;
    private final RecordingAuthCanonicalAuditProducer canonicalAudit;
    private final RecordingRuntimeSourceReceiptWriter runtimeReceipts;
    private final LoginAttemptLimiter loginAttemptLimiter;
    private final RecordingReactiveUserDetailsService userDetailsService;

    @Autowired
    AuthSessionWebTest(
            WebTestClient client,
            CorsConfigurationSource corsConfigurationSource,
            LocalAuthorizationRevocationBus revocations,
            RecordingAuthCanonicalAuditProducer canonicalAudit,
            RecordingRuntimeSourceReceiptWriter runtimeReceipts,
            LoginAttemptLimiter loginAttemptLimiter,
            RecordingReactiveUserDetailsService userDetailsService
    ) {
        this.client = client;
        this.corsConfigurationSource = corsConfigurationSource;
        this.revocations = revocations;
        this.canonicalAudit = canonicalAudit;
        this.runtimeReceipts = runtimeReceipts;
        this.loginAttemptLimiter = loginAttemptLimiter;
        this.userDetailsService = userDetailsService;
    }

    @BeforeEach
    void isolateKnownUserThrottleBucket() {
        canonicalAudit.clear();
        runtimeReceipts.clear();
        userDetailsService.reset();
        loginAttemptLimiter.onAuthenticationSuccess(USERNAME, "unknown").block();
    }

    @Test
    void anonymousMeReturnsJson401AndMaterializesCsrfCookie() {
        EntityExchangeResult<AuthError> result = client.get()
                .uri("/api/v1/auth/me")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().contentType(MediaType.APPLICATION_JSON)
                .expectHeader().valueEquals(HttpHeaders.CACHE_CONTROL, "no-store")
                .expectCookie().exists("XSRF-TOKEN")
                .expectCookie().httpOnly("XSRF-TOKEN", false)
                .expectCookie().sameSite("XSRF-TOKEN", "Lax")
                .expectBody(AuthError.class)
                .returnResult();

        assertThat(result.getResponseBody()).isEqualTo(
                new AuthError("AUTHENTICATION_REQUIRED", "Authentication is required.")
        );
    }

    @Test
    void loginMeLogoutLifecycleRotatesAndInvalidatesTheServerSession() {
        canonicalAudit.clear();
        EntityExchangeResult<Map> bootstrap = client.get()
                .uri("/login/preauth-session")
                .exchange()
                .expectStatus().isOk()
                .expectCookie().exists("XSRF-TOKEN")
                .expectCookie().exists("QA_AGENT_SESSION")
                .expectCookie().httpOnly("QA_AGENT_SESSION", true)
                .expectCookie().sameSite("QA_AGENT_SESSION", "Lax")
                .expectBody(Map.class)
                .returnResult();
        ResponseCookie csrf = requiredCookie(bootstrap, "XSRF-TOKEN");
        ResponseCookie preAuthenticationSession = requiredCookie(bootstrap, "QA_AGENT_SESSION");

        EntityExchangeResult<AuthSessionResponse> login = client.post()
                .uri("/api/v1/auth/login")
                .cookie(csrf.getName(), csrf.getValue())
                .cookie(preAuthenticationSession.getName(), preAuthenticationSession.getValue())
                .header("X-XSRF-TOKEN", csrf.getValue())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("username", USERNAME, "password", PASSWORD))
                .exchange()
                .expectStatus().isOk()
                .expectCookie().exists("QA_AGENT_SESSION")
                .expectBody(AuthSessionResponse.class)
                .returnResult();
        ResponseCookie authenticatedSession = requiredCookie(login, "QA_AGENT_SESSION");

        assertThat(authenticatedSession.getValue())
                .isNotEqualTo(preAuthenticationSession.getValue());
        assertThat(login.getResponseBody()).isNotNull();
        assertThat(login.getResponseBody().user().username()).isEqualTo(USERNAME);
        assertThat(login.getResponseBody().user().roles()).containsExactly("ROLE_ADMIN");
        assertThat(login.getResponseBody().user().permissions()).containsExactly("AGENTOPS_VIEW");

        client.get()
                .uri("/api/v1/auth/me")
                .cookie(authenticatedSession.getName(), authenticatedSession.getValue())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.user.username").isEqualTo(USERNAME)
                .jsonPath("$.user.roles[0]").isEqualTo("ROLE_ADMIN")
                .jsonPath("$.user.permissions[0]").isEqualTo("AGENTOPS_VIEW");

        AtomicReference<UUID> revokedUser = new AtomicReference<>();
        Disposable revocationSubscription = revocations.nextFor(USER_ID).subscribe(revokedUser::set);
        try {
            client.post()
                    .uri("/api/v1/auth/logout")
                    .cookie(authenticatedSession.getName(), authenticatedSession.getValue())
                    .cookie(csrf.getName(), csrf.getValue())
                    .header("X-XSRF-TOKEN", csrf.getValue())
                    .exchange()
                    .expectStatus().isNoContent()
                    .expectCookie().maxAge("QA_AGENT_SESSION", Duration.ZERO)
                    .expectCookie().maxAge("XSRF-TOKEN", Duration.ZERO);
        } finally {
            revocationSubscription.dispose();
        }
        assertThat(revokedUser).hasValue(USER_ID);
        assertThat(canonicalAudit.events())
                .containsExactly("auth.login.succeeded", "auth.logout.completed");
        assertThat(runtimeReceipts.receipts())
                .extracting(AuditRuntimeSourceReceipt::expectedEventType)
                .containsExactly("auth.login.succeeded", "auth.logout.completed");
        canonicalAudit.calls().forEach(call -> assertThat(runtimeReceipts.receipts())
                .anySatisfy(receipt -> {
                    assertThat(receipt.expectedEventType()).isEqualTo(call.eventType());
                    assertThat(receipt.sourceRecordId()).isEqualTo(call.sourceId().toString());
                    assertThat(receipt.occurredAt()).isEqualTo(call.occurredAt());
                }));

        client.get()
                .uri("/api/v1/auth/me")
                .cookie(authenticatedSession.getName(), authenticatedSession.getValue())
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody()
                .jsonPath("$.code").isEqualTo("AUTHENTICATION_REQUIRED");
    }

    @Test
    void loginRequiresCsrfAndReturnsJson403WithoutIt() {
        client.post()
                .uri("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("username", USERNAME, "password", PASSWORD))
                .exchange()
                .expectStatus().isForbidden()
                .expectHeader().contentType(MediaType.APPLICATION_JSON)
                .expectBody()
                .jsonPath("$.code").isEqualTo("ACCESS_DENIED");
    }

    @Test
    void invalidCredentialsAreGenericForKnownAndUnknownUsers() {
        canonicalAudit.clear();
        ResponseCookie csrf = bootstrapCsrf();

        AuthError known = invalidLogin(csrf, USERNAME, "wrong-password")
                .getResponseBody();
        AuthError unknown = invalidLogin(csrf, "missing-user@example.test", "wrong-password")
                .getResponseBody();

        assertThat(known).isEqualTo(new AuthError(
                "INVALID_CREDENTIALS",
                "Invalid username or password."
        ));
        assertThat(unknown).isEqualTo(known);
        assertThat(canonicalAudit.events())
                .containsExactly("auth.login.failed", "auth.login.failed");
    }

    @Test
    void repeatedAttemptsForOneUsernameAndAddressReturn429WithRetryMetadata() {
        canonicalAudit.clear();
        ResponseCookie csrf = bootstrapCsrf();
        String unknown = "throttled-user@example.test";
        invalidLogin(csrf, unknown, "wrong-one");
        invalidLogin(csrf, unknown, "wrong-two");

        client.post()
                .uri("/api/v1/auth/login")
                .cookie(csrf.getName(), csrf.getValue())
                .header("X-XSRF-TOKEN", csrf.getValue())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("username", unknown, "password", "wrong-three"))
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.TOO_MANY_REQUESTS)
                .expectHeader().exists(HttpHeaders.RETRY_AFTER)
                .expectBody()
                .jsonPath("$.code").isEqualTo("TOO_MANY_ATTEMPTS")
                .jsonPath("$.retryAfterSeconds").isNumber();
        assertThat(canonicalAudit.events())
                .containsExactly(
                        "auth.login.failed", "auth.login.failed", "auth.login.throttled"
                );
    }

    @Test
    void canonicalWriterFailurePreventsSessionEstablishment() {
        canonicalAudit.clear();
        EntityExchangeResult<Map> bootstrap = client.get()
                .uri("/login/preauth-session")
                .exchange()
                .expectStatus().isOk()
                .expectBody(Map.class)
                .returnResult();
        ResponseCookie csrf = requiredCookie(bootstrap, "XSRF-TOKEN");
        ResponseCookie preAuthenticationSession = requiredCookie(bootstrap, "QA_AGENT_SESSION");
        canonicalAudit.failOn("auth.login.succeeded");
        try {
            client.post()
                    .uri("/api/v1/auth/login")
                    .cookie(csrf.getName(), csrf.getValue())
                    .cookie(preAuthenticationSession.getName(), preAuthenticationSession.getValue())
                    .header("X-XSRF-TOKEN", csrf.getValue())
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(Map.of("username", USERNAME, "password", PASSWORD))
                    .exchange()
                    .expectStatus().is5xxServerError();
        } finally {
            canonicalAudit.clear();
        }

        client.get()
                .uri("/api/v1/auth/me")
                .cookie(preAuthenticationSession.getName(), preAuthenticationSession.getValue())
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void outboxFailureDoesNotReturnAnUnauditedCredentialDenial() {
        canonicalAudit.clear();
        ResponseCookie csrf = bootstrapCsrf();
        canonicalAudit.failOn("auth.login.failed");
        try {
            client.post()
                    .uri("/api/v1/auth/login")
                    .cookie(csrf.getName(), csrf.getValue())
                    .header("X-XSRF-TOKEN", csrf.getValue())
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(Map.of(
                            "username", "audit-outbox-failure@example.test",
                            "password", "wrong-password"
                    ))
                    .exchange()
                    .expectStatus().is5xxServerError();
        } finally {
            canonicalAudit.clear();
        }
    }

    @Test
    void reauthenticationSuccessAndFailureUseCanonicalHooks() {
        canonicalAudit.clear();
        EntityExchangeResult<Map> bootstrap = client.get()
                .uri("/login/preauth-session")
                .exchange()
                .expectStatus().isOk()
                .expectBody(Map.class)
                .returnResult();
        ResponseCookie csrf = requiredCookie(bootstrap, "XSRF-TOKEN");
        ResponseCookie preAuthenticationSession = requiredCookie(bootstrap, "QA_AGENT_SESSION");
        EntityExchangeResult<AuthSessionResponse> login = client.post()
                .uri("/api/v1/auth/login")
                .cookie(csrf.getName(), csrf.getValue())
                .cookie(preAuthenticationSession.getName(), preAuthenticationSession.getValue())
                .header("X-XSRF-TOKEN", csrf.getValue())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("username", USERNAME, "password", PASSWORD))
                .exchange()
                .expectStatus().isOk()
                .expectBody(AuthSessionResponse.class)
                .returnResult();
        ResponseCookie authenticatedSession = requiredCookie(login, "QA_AGENT_SESSION");

        EntityExchangeResult<AuthSessionResponse> reauthentication = client.post()
                .uri("/api/v1/auth/reauthenticate")
                .cookie(csrf.getName(), csrf.getValue())
                .cookie(authenticatedSession.getName(), authenticatedSession.getValue())
                .header("X-XSRF-TOKEN", csrf.getValue())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("password", PASSWORD))
                .exchange()
                .expectStatus().isOk()
                .expectBody(AuthSessionResponse.class)
                .returnResult();
        ResponseCookie refreshedSession = requiredCookie(reauthentication, "QA_AGENT_SESSION");

        client.post()
                .uri("/api/v1/auth/reauthenticate")
                .cookie(csrf.getName(), csrf.getValue())
                .cookie(refreshedSession.getName(), refreshedSession.getValue())
                .header("X-XSRF-TOKEN", csrf.getValue())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("password", "wrong-password"))
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody()
                .jsonPath("$.code").isEqualTo("INVALID_CREDENTIALS");

        assertThat(canonicalAudit.events()).containsExactly(
                "auth.login.succeeded",
                "auth.reauthentication.succeeded",
                "auth.login.failed"
        );
    }

    @Test
    void repeatedReauthenticationPreservesTheOriginalAbsoluteSessionDeadline() {
        AuthenticatedBrowserSession browser = loginBrowserSession();
        PreAuthSessionTestController.SessionTimestamps initial = sessionTimestamps(browser.session());

        ResponseCookie firstSession = reauthenticate(browser.csrf(), browser.session());
        PreAuthSessionTestController.SessionTimestamps first = sessionTimestamps(firstSession);
        ResponseCookie secondSession = reauthenticate(browser.csrf(), firstSession);
        PreAuthSessionTestController.SessionTimestamps second = sessionTimestamps(secondSession);

        assertThat(first.userId()).isEqualTo(USER_ID.toString());
        assertThat(second.userId()).isEqualTo(USER_ID.toString());
        assertThat(first.authenticatedAt()).isEqualTo(AUTHENTICATION_EPOCH.plus(Duration.ofHours(1)));
        assertThat(second.authenticatedAt()).isEqualTo(AUTHENTICATION_EPOCH.plus(Duration.ofHours(2)));
        assertThat(first.sessionStartedAt()).isEqualTo(initial.sessionStartedAt());
        assertThat(second.sessionStartedAt()).isEqualTo(initial.sessionStartedAt());
        assertThat(first.sessionStartedAt().plus(Duration.ofHours(8)))
                .isEqualTo(initial.sessionStartedAt().plus(Duration.ofHours(8)));
        assertThat(second.sessionStartedAt().plus(Duration.ofHours(8)))
                .isEqualTo(initial.sessionStartedAt().plus(Duration.ofHours(8)));
    }

    @Test
    void reauthenticationRejectsARefreshedPrincipalWithAnotherIamUserId() {
        AuthenticatedBrowserSession browser = loginBrowserSession();
        userDetailsService.useDifferentUserIdForNextAuthentication();

        client.post()
                .uri("/api/v1/auth/reauthenticate")
                .cookie(browser.csrf().getName(), browser.csrf().getValue())
                .cookie(browser.session().getName(), browser.session().getValue())
                .header("X-XSRF-TOKEN", browser.csrf().getValue())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("password", PASSWORD))
                .exchange()
                .expectStatus().is5xxServerError();

        assertThat(sessionTimestamps(browser.session()).userId()).isEqualTo(USER_ID.toString());
    }

    @Test
    void logoutAuditFailureStillInvalidatesSessionClearsCookiesAndRevokesLocally() {
        AuthenticatedBrowserSession browser = loginBrowserSession();
        AtomicReference<UUID> revokedUser = new AtomicReference<>();
        Disposable subscription = revocations.nextFor(USER_ID).subscribe(revokedUser::set);
        canonicalAudit.failOn("auth.logout.completed");
        try {
            client.post()
                    .uri("/api/v1/auth/logout")
                    .cookie(browser.session().getName(), browser.session().getValue())
                    .cookie(browser.csrf().getName(), browser.csrf().getValue())
                    .header("X-XSRF-TOKEN", browser.csrf().getValue())
                    .exchange()
                    .expectStatus().is5xxServerError()
                    .expectCookie().maxAge("QA_AGENT_SESSION", Duration.ZERO)
                    .expectCookie().maxAge("XSRF-TOKEN", Duration.ZERO);
        } finally {
            canonicalAudit.allowAll();
            subscription.dispose();
        }

        assertThat(revokedUser).hasValue(USER_ID);
        client.get()
                .uri("/api/v1/auth/me")
                .cookie(browser.session().getName(), browser.session().getValue())
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void apiGetsJson401WhileHtmlNavigationGetsSafeLocalRedirect() {
        client.get()
                .uri("/api/v1/private-resource")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().contentType(MediaType.APPLICATION_JSON)
                .expectBody()
                .jsonPath("$.code").isEqualTo("AUTHENTICATION_REQUIRED");

        EntityExchangeResult<Void> navigation = client.get()
                .uri("/private/deep-link?tab=quality")
                .accept(MediaType.TEXT_HTML)
                .exchange()
                .expectStatus().isTemporaryRedirect()
                .expectHeader().exists(HttpHeaders.LOCATION)
                .expectBody().isEmpty();
        URI location = navigation.getResponseHeaders().getLocation();
        assertThat(location).isNotNull();
        assertThat(location.getPath()).isEqualTo("/login");
        String encodedReturnTo = UriComponentsBuilder.fromUri(location)
                .build()
                .getQueryParams()
                .getFirst("returnTo");
        assertThat(URLDecoder.decode(encodedReturnTo, StandardCharsets.UTF_8))
                .isEqualTo("/private/deep-link?tab=quality");
    }

    @Test
    void corsPreflightReachesConfiguredWebFluxCorsPolicyBeforeAuthentication() {
        CorsConfiguration cors = corsConfigurationSource.getCorsConfiguration(
                MockServerWebExchange.from(MockServerHttpRequest.options("/api/v1/private-resource").build())
        );
        assertThat(cors).isNotNull();
        assertThat(cors.checkOrigin("http://localhost:5173")).isEqualTo("http://localhost:5173");
        assertThat(cors.checkHttpMethod(HttpMethod.PATCH)).contains(HttpMethod.PATCH);

        client.options()
                // A mock request must carry an absolute server origin; otherwise Spring
                // correctly rejects the syntactically incomplete CORS exchange.
                .uri("http://localhost/api/v1/private-resource")
                .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, HttpMethod.PATCH.name())
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173")
                .expectHeader().value(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, value ->
                        assertThat(value).contains("PATCH"));
    }

    private EntityExchangeResult<AuthError> invalidLogin(
            ResponseCookie csrf,
            String username,
            String password
    ) {
        return client.post()
                .uri("/api/v1/auth/login")
                .cookie(csrf.getName(), csrf.getValue())
                .header("X-XSRF-TOKEN", csrf.getValue())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("username", username, "password", password))
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody(AuthError.class)
                .returnResult();
    }

    private AuthenticatedBrowserSession loginBrowserSession() {
        EntityExchangeResult<Map> bootstrap = client.get()
                .uri("/login/preauth-session")
                .exchange()
                .expectStatus().isOk()
                .expectBody(Map.class)
                .returnResult();
        ResponseCookie csrf = requiredCookie(bootstrap, "XSRF-TOKEN");
        ResponseCookie preAuthenticationSession = requiredCookie(bootstrap, "QA_AGENT_SESSION");
        EntityExchangeResult<AuthSessionResponse> login = client.post()
                .uri("/api/v1/auth/login")
                .cookie(csrf.getName(), csrf.getValue())
                .cookie(preAuthenticationSession.getName(), preAuthenticationSession.getValue())
                .header("X-XSRF-TOKEN", csrf.getValue())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("username", USERNAME, "password", PASSWORD))
                .exchange()
                .expectStatus().isOk()
                .expectBody(AuthSessionResponse.class)
                .returnResult();
        return new AuthenticatedBrowserSession(
                csrf,
                requiredCookie(login, "QA_AGENT_SESSION")
        );
    }

    private ResponseCookie reauthenticate(ResponseCookie csrf, ResponseCookie session) {
        EntityExchangeResult<AuthSessionResponse> result = client.post()
                .uri("/api/v1/auth/reauthenticate")
                .cookie(csrf.getName(), csrf.getValue())
                .cookie(session.getName(), session.getValue())
                .header("X-XSRF-TOKEN", csrf.getValue())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("password", PASSWORD))
                .exchange()
                .expectStatus().isOk()
                .expectBody(AuthSessionResponse.class)
                .returnResult();
        return requiredCookie(result, "QA_AGENT_SESSION");
    }

    private PreAuthSessionTestController.SessionTimestamps sessionTimestamps(ResponseCookie session) {
        PreAuthSessionTestController.SessionTimestamps timestamps = client.get()
                .uri("/test/session-timestamps")
                .cookie(session.getName(), session.getValue())
                .exchange()
                .expectStatus().isOk()
                .expectBody(PreAuthSessionTestController.SessionTimestamps.class)
                .returnResult()
                .getResponseBody();
        assertThat(timestamps).isNotNull();
        return timestamps;
    }

    private ResponseCookie bootstrapCsrf() {
        EntityExchangeResult<AuthError> result = client.get()
                .uri("/api/v1/auth/me")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectCookie().exists("XSRF-TOKEN")
                .expectBody(AuthError.class)
                .returnResult();
        return requiredCookie(result, "XSRF-TOKEN");
    }

    private ResponseCookie requiredCookie(EntityExchangeResult<?> result, String name) {
        ResponseCookie cookie = result.getResponseCookies().getFirst(name);
        assertThat(cookie).as("response cookie %s", name).isNotNull();
        return cookie;
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class UserConfiguration {

        @Bean
        @Primary
        RecordingReactiveUserDetailsService authTestUsers() {
            return new RecordingReactiveUserDetailsService();
        }

        @Bean
        LocalAuthorizationRevocationBus localAuthorizationRevocationBus() {
            return new LocalAuthorizationRevocationBus();
        }

        @Bean
        MeterRegistry authTestMeterRegistry() {
            return new SimpleMeterRegistry();
        }

        @Bean
        LoginThrottleStore authTestLoginThrottleStore() {
            return new InMemoryLoginThrottleStore();
        }

        @Bean
        RecordingAuthCanonicalAuditProducer recordingAuthCanonicalAuditProducer() {
            return new RecordingAuthCanonicalAuditProducer();
        }

        @Bean
        RecordingRuntimeSourceReceiptWriter authRuntimeSourceReceiptWriter() {
            return new RecordingRuntimeSourceReceiptWriter();
        }
    }

    static final class RecordingAuthCanonicalAuditProducer implements AuthCanonicalAuditProducer {

        private final CopyOnWriteArrayList<CanonicalCall> calls = new CopyOnWriteArrayList<>();
        private volatile String failureEvent;

        @Override
        public Mono<Void> loginSucceeded(
                UUID attemptId,
                Instant occurredAt,
                org.springframework.security.core.Authentication authentication
        ) {
            return record("auth.login.succeeded", attemptId, occurredAt);
        }

        @Override
        public Mono<Void> loginFailed(UUID attemptId, Instant occurredAt) {
            return record("auth.login.failed", attemptId, occurredAt);
        }

        @Override
        public Mono<Void> loginThrottled(UUID attemptId, Instant occurredAt) {
            return record("auth.login.throttled", attemptId, occurredAt);
        }

        @Override
        public Mono<Void> reauthenticationSucceeded(
                UUID attemptId,
                Instant occurredAt,
                org.springframework.security.core.Authentication authentication
        ) {
            return record("auth.reauthentication.succeeded", attemptId, occurredAt);
        }

        @Override
        public Mono<Void> reauthenticationFailed(UUID attemptId, Instant occurredAt) {
            return record("auth.login.failed", attemptId, occurredAt);
        }

        @Override
        public Mono<Void> reauthenticationThrottled(UUID attemptId, Instant occurredAt) {
            return record("auth.login.throttled", attemptId, occurredAt);
        }

        @Override
        public Mono<Void> logoutCompleted(
                UUID operationId,
                Instant occurredAt,
                org.springframework.security.core.Authentication authentication
        ) {
            return record("auth.logout.completed", operationId, occurredAt);
        }

        List<String> events() {
            return calls.stream().map(CanonicalCall::eventType).toList();
        }

        List<CanonicalCall> calls() {
            return List.copyOf(calls);
        }

        void clear() {
            calls.clear();
            failureEvent = null;
        }

        void failOn(String eventType) {
            failureEvent = eventType;
        }

        void allowAll() {
            failureEvent = null;
        }

        private Mono<Void> record(String eventType, UUID sourceId, Instant occurredAt) {
            return Mono.defer(() -> eventType.equals(failureEvent)
                    ? Mono.error(new IllegalStateException("simulated canonical Audit failure"))
                    : Mono.fromRunnable(() -> calls.add(new CanonicalCall(
                            eventType, sourceId, occurredAt
                    ))));
        }
    }

    static final class RecordingRuntimeSourceReceiptWriter
            implements AuditRuntimeSourceReceiptWriter {

        private final CopyOnWriteArrayList<AuditRuntimeSourceReceipt> receipts =
                new CopyOnWriteArrayList<>();

        @Override
        public Mono<Void> register(AuditRuntimeSourceReceipt receipt) {
            return Mono.fromRunnable(() -> receipts.add(receipt));
        }

        List<AuditRuntimeSourceReceipt> receipts() {
            return List.copyOf(receipts);
        }

        void clear() {
            receipts.clear();
        }
    }

    static final class RecordingReactiveUserDetailsService
            implements ReactiveUserDetailsService {

        private final AtomicInteger authenticationSequence = new AtomicInteger();
        private final AtomicReference<UUID> nextUserId = new AtomicReference<>();

        @Override
        public Mono<org.springframework.security.core.userdetails.UserDetails> findByUsername(
                String username
        ) {
            if (!USERNAME.equalsIgnoreCase(username)) {
                return Mono.empty();
            }
            int sequence = authenticationSequence.getAndIncrement();
            Instant authenticationTime = AUTHENTICATION_EPOCH.plus(Duration.ofHours(sequence));
            UUID userId = nextUserId.getAndSet(null);
            if (userId == null) {
                userId = USER_ID;
            }
            return Mono.just(new IamUserPrincipal(
                    userId,
                    IamAccountType.HUMAN,
                    IamIdentitySource.LOCAL,
                    USERNAME,
                    "QA Lead",
                    USERNAME,
                    "{noop}" + PASSWORD,
                    IamUserStatus.ACTIVE,
                    true,
                    false,
                    null,
                    null,
                    "auth-session-web-test",
                    authenticationTime,
                    authenticationTime,
                    List.of("ROLE_ADMIN"),
                    Set.of("AGENTOPS_VIEW"),
                    List.of(
                            new SimpleGrantedAuthority("ROLE_ADMIN"),
                            new SimpleGrantedAuthority("AGENTOPS_VIEW")
                    )
            ));
        }

        void useDifferentUserIdForNextAuthentication() {
            nextUserId.set(OTHER_USER_ID);
        }

        void reset() {
            authenticationSequence.set(0);
            nextUserId.set(null);
        }
    }

    private record AuthenticatedBrowserSession(ResponseCookie csrf, ResponseCookie session) {
    }

    private record CanonicalCall(String eventType, UUID sourceId, Instant occurredAt) {
    }
}
