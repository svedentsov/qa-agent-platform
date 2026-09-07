package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.api.PushProjectSemanticBudgetController;
import com.svedentsov.qa.pushquality.api.PushQualityFailureApiMapper;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.exception.GlobalExceptionHandler;
import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.shared.metrics.MetricService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.json.ProblemDetailJacksonMixin;
import org.springframework.test.web.reactive.server.MockServerConfigurer;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.server.adapter.WebHttpHandlerBuilder;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushProjectSemanticBudgetPort.*;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.PRECONDITION_FAILED;
import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Real controller, service authorization and production error handler; storage is a seam, not E2E.
 */
class PushProjectSemanticBudgetHttpTest {
    private static final UUID PROJECT = UUID.fromString("bb070000-0000-0000-0000-000000000001");
    private static final String BASE = "/api/v1/projects/" + PROJECT + "/push-quality/semantic-budget";
    private static final String ACTOR = "PRIVATE_SERVER_ACTOR_SENTINEL";
    private static final Instant NOW = Instant.parse("2026-09-07T00:00:00Z");
    private final PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
    private final PushPermissionPort permissions = mock(PushPermissionPort.class);
    private final PushProjectSemanticBudgetPort budgets = mock(PushProjectSemanticBudgetPort.class);
    private WebTestClient client;

    @BeforeEach
    void setup() {
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.just(new com.svedentsov.qa.pushquality.application.port.identity.PushActor(ACTOR, java.util.Optional.ofNullable("private-user"), com.svedentsov.qa.pushquality.application.port.identity.PushActor.TrustLevel.AUTHENTICATED)));
        when(permissions.require(PROFILE_READ)).thenReturn(Mono.empty());
        when(permissions.require(PROFILE_EDIT)).thenReturn(Mono.empty());
        when(permissions.requireAdminControlPlane(PROMPT_EDIT)).thenReturn(Mono.empty());
        when(budgets.read(PROJECT)).thenReturn(Mono.just(snapshot(true)));
        when(budgets.appendPolicy(eq(PROJECT), anyLong(), any(), anyString())).thenReturn(Mono.just(snapshot(true)));
        var service = new PushProjectSemanticBudgetService(projects, permissions, budgets);
        var mapper = new ObjectMapper().findAndRegisterModules().addMixIn(ProblemDetail.class, ProblemDetailJacksonMixin.class);
        var errors = new GlobalExceptionHandler(mock(MetricService.class), mapper);
        client = WebTestClient.bindToController(new PushProjectSemanticBudgetController(service))
            .webFilter(new PushQualityFailureApiMapper()).apply(new MockServerConfigurer() {
                @Override
                public void beforeServerCreated(WebHttpHandlerBuilder builder) {
                    builder.exceptionHandlers(handlers -> handlers.addFirst(errors));
                }
            }).build();
    }

    @Test
    void readerGetsNoStoreMetadataWithExplicitUnknownSpendAndRechecksRevokedAccess() {
        var response = client.get().uri(BASE).exchange().expectStatus().isOk()
            .expectHeader().valueEquals("Cache-Control", "no-store").expectHeader().doesNotExist("ETag")
            .expectBody().jsonPath("$.schemaVersion").isEqualTo(Snapshot.VERSION)
            .jsonPath("$.projectId").isEqualTo(PROJECT.toString())
            .jsonPath("$.policy.revision").isEqualTo(2)
            .jsonPath("$.total.reservedCalls").isEqualTo(2)
            .jsonPath("$.total.chargedTokens").isEqualTo(230)
            .jsonPath("$.total.heldTokens").isEqualTo(200)
            .jsonPath("$.spend[1].unpricedAttempts").isEqualTo(1)
            .jsonPath("$.spend[1].confirmedCost").isEmpty()
            .jsonPath("$.spend[1].currency").isEmpty().returnResult();
        assertSafe(response.getResponseBodyContent());
        verify(permissions, never()).require(PROFILE_EDIT);
        verify(permissions, never()).requireAdminControlPlane(anyString());
        clearInvocations(budgets);
        when(permissions.require(PROFILE_READ)).thenReturn(Mono.error(new AccessDeniedException("revoked")));
        client.get().uri(BASE).exchange().expectStatus().isForbidden();
        verifyNoInteractions(budgets);
    }

    @Test
    void missingPolicyIsExplicitlyNullAndDoesNotCreateDefaultLimitsOnRead() {
        when(budgets.read(PROJECT)).thenReturn(Mono.just(snapshot(false)));
        client.get().uri(BASE).exchange().expectStatus().isOk().expectBody().jsonPath("$.policy").isEmpty();
        verify(budgets, never()).appendPolicy(any(), anyLong(), any(), anyString());
    }

    @Test
    void updateCarriesOnlyExpectedRevisionAndLimitsWithServerOwnedActor() {
        var response = put(body()).expectStatus().isOk().expectHeader().valueEquals("Cache-Control", "no-store")
            .expectBody().jsonPath("$.policy.revision").isEqualTo(2).returnResult();
        assertSafe(response.getResponseBodyContent());
        verify(budgets).appendPolicy(PROJECT, 1, new Limits(100, 10000, 10, 1000), ACTOR);
        var order = inOrder(projects, permissions, budgets);
        order.verify(projects).requireProjectAccess(PROJECT);
        order.verify(permissions).require(PROFILE_READ);
        order.verify(permissions).require(PROFILE_EDIT);
        order.verify(permissions).requireAdminControlPlane(PROMPT_EDIT);
        order.verify(budgets).appendPolicy(any(), anyLong(), any(), anyString());
    }

    @Test
    void stalePolicyReturns412InsteadOfSilentlyOverwritingNewerLimits() {
        when(budgets.appendPolicy(any(), anyLong(), any(), anyString())).thenReturn(Mono.error(
            new PushQualityFailure(PRECONDITION_FAILED, "PROJECT_BUDGET_REVISION_CONFLICT")));
        put(body()).expectStatus().isEqualTo(412).expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .expectBody().jsonPath("$.code").isEqualTo("PROJECT_BUDGET_REVISION_CONFLICT");
    }

    @ParameterizedTest
    @ValueSource(strings = {"read", "edit", "global"})
    void updateCannotBypassAnyCurrentPermission(String denied) {
        switch (denied) {
            case "read" ->
                when(permissions.require(PROFILE_READ)).thenReturn(Mono.error(new AccessDeniedException("denied")));
            case "edit" ->
                when(permissions.require(PROFILE_EDIT)).thenReturn(Mono.error(new AccessDeniedException("denied")));
            case "global" ->
                when(permissions.requireAdminControlPlane(PROMPT_EDIT)).thenReturn(Mono.error(new AccessDeniedException("denied")));
            default -> throw new AssertionError(denied);
        }
        put(body()).expectStatus().isForbidden();
        verifyNoInteractions(budgets);
    }

    @ParameterizedTest
    @ValueSource(strings = {"not-found", "empty"})
    void inaccessibleProjectHidesBothPolicyAndUsageBeforeAnyReadOrWrite(String mode) {
        when(projects.requireProjectAccess(PROJECT)).thenReturn(mode.equals("empty") ? Mono.empty()
            : Mono.error(new NotFoundException("PRIVATE_PROJECT_SENTINEL")));
        client.get().uri(BASE).exchange().expectStatus().isNotFound();
        put(body()).expectStatus().isNotFound();
        verifyNoInteractions(permissions, budgets);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "missing", "null", "negative", "negative-revision", "fraction", "string", "boolean", "overflow",
        "diagnostic-calls-over-total", "diagnostic-tokens-over-total", "actor", "createdBy", "policy", "spend", "currency", "oracle"
    })
    void invalidOrTrustedFieldsAreRejectedWithoutRepositoryWork(String invalid) {
        var body = body();
        switch (invalid) {
            case "missing" -> body.remove("monthlyTokenLimit");
            case "null" -> body.put("monthlyCallLimit", null);
            case "negative" -> body.put("monthlyCallLimit", -1);
            case "negative-revision" -> body.put("expectedRevision", -1);
            case "fraction" -> body.put("diagnosticCallLimit", new BigDecimal("1.5"));
            case "string" -> body.put("monthlyTokenLimit", "10000");
            case "boolean" -> body.put("monthlyCallLimit", true);
            case "overflow" -> body.put("monthlyTokenLimit", new java.math.BigInteger("9223372036854775808"));
            case "diagnostic-calls-over-total" -> body.put("diagnosticCallLimit", 101);
            case "diagnostic-tokens-over-total" -> body.put("diagnosticTokenLimit", 10001);
            default -> body.put(invalid, "PRIVATE_UNTRUSTED_SENTINEL");
        }
        var response = put(body).expectStatus().isBadRequest().expectBody().returnResult();
        assertSafe(response.getResponseBodyContent());
        verifyNoInteractions(budgets, projects, permissions);
    }

    @ParameterizedTest
    @ValueSource(strings = {"empty", "unexpected"})
    void unavailableReadReturnsSafe503WithoutDatabaseOrActorDetails(String mode) {
        when(budgets.read(PROJECT)).thenReturn(mode.equals("empty") ? Mono.empty()
            : Mono.error(new IllegalStateException("PRIVATE_SQL_SENTINEL private-user " + ACTOR)));
        var response = client.get().uri(BASE).exchange().expectStatus().isEqualTo(503)
            .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON).expectBody()
            .jsonPath("$.code").isEqualTo("PROJECT_BUDGET_UNAVAILABLE")
            .jsonPath("$.diagnosticReference").isNotEmpty().returnResult();
        assertSafe(response.getResponseBodyContent());
    }

    @Test
    void unexpectedUpdateFailureDoesNotExposeSubmittedActorOrDatabaseInternals() {
        when(budgets.appendPolicy(any(), anyLong(), any(), anyString())).thenReturn(Mono.error(new IllegalStateException("PRIVATE_SQL_SENTINEL")));
        var response = put(body()).expectStatus().isEqualTo(503).expectBody()
            .jsonPath("$.code").isEqualTo("PROJECT_BUDGET_UNAVAILABLE").returnResult();
        assertSafe(response.getResponseBodyContent());
    }

    private WebTestClient.ResponseSpec put(Map<String, Object> value) {
        return client.put().uri(BASE).contentType(MediaType.APPLICATION_JSON).bodyValue(value).exchange();
    }

    private static Map<String, Object> body() {
        return new LinkedHashMap<>(Map.of("expectedRevision", 1, "monthlyCallLimit", 100, "monthlyTokenLimit", 10000,
            "diagnosticCallLimit", 10, "diagnosticTokenLimit", 1000));
    }

    private static Snapshot snapshot(boolean configured) {
        return new Snapshot(Snapshot.VERSION, PROJECT, Instant.parse("2026-09-01T00:00:00Z"),
            Instant.parse("2026-10-01T00:00:00Z"), NOW, configured ? new Policy(2, new Limits(100, 10000, 10, 1000), NOW) : null,
            new Counters(2, 1, 10, 20, 200, 230), new Counters(1, 1, 0, 0, 200, 200),
            List.of(new Spend(SpendScope.TOTAL, "USD", 1, 0, new BigDecimal("0.00005"), new BigDecimal("0.00005")),
                new Spend(SpendScope.TOTAL, null, 1, 1, BigDecimal.ZERO, null)));
    }

    private static void assertSafe(byte[] body) {
        assertThat(new String(body, StandardCharsets.UTF_8)).doesNotContain("PRIVATE_", "private-user", "createdBy", "inputJson", "oracle", "stackTrace");
    }
}
