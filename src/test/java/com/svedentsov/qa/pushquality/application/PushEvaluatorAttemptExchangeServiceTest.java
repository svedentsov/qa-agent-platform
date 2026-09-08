package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.api.PushEvaluatorAttemptExchangeController;
import com.svedentsov.qa.pushquality.api.PushQualityFailureApiMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptExchangeBindingPort.Binding;
import com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptExchangeBindingPort.Selection;
import com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptExchangeBindingPort.Visibility;
import com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptExchangeView.Cost;
import com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptExchangeView.Source;
import com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptExchangeView.State;
import com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptExchangeView.UsageScope;
import com.svedentsov.qa.pushquality.application.PushSemanticLlmExchangePort.Exchange;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorAttemptResultContracts.ExecutionAttemptResult;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionAttemptSubject;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.ReactiveTransaction;
import org.springframework.transaction.ReactiveTransactionManager;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.LLM_TRACE_READ;
import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.PROFILE_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Real trace boundary/HTTP transport with bounded mocked selection/storage; not a provider/browser E2E.
 */
class PushEvaluatorAttemptExchangeServiceTest {
    private static final UUID PROJECT = id(1), VERSION = id(2), RUN = id(3), ATTEMPT = id(4), ROW = id(5), EVALUATION = id(6), BATCH = id(7);
    private static final String CODE = "CHECK_ONE", MEMBER = "subject-17", TASK = "CONFIGURABLE_EVALUATOR_EXECUTE";
    private static final Instant NOW = Instant.parse("2026-09-07T01:00:00Z");
    private static final Selection SELECTION = new Selection(PROJECT, CODE, VERSION, RUN, ATTEMPT, MEMBER, EVALUATION, ROW, 17);
    private final PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
    private final PushPermissionPort permissions = mock(PushPermissionPort.class);
    private final PushEvaluatorExecutionHistoryService profiles = mock(PushEvaluatorExecutionHistoryService.class);
    private final PushEvaluatorTestResultService diagnostics = mock(PushEvaluatorTestResultService.class);
    private final PushEvaluatorAttemptExchangeBindingPort bindings = mock(PushEvaluatorAttemptExchangeBindingPort.class);
    private final PushSemanticLlmExchangePort exchanges = mock(PushSemanticLlmExchangePort.class);
    private final ReactiveTransactionManager transactions = mock(ReactiveTransactionManager.class);
    private PushEvaluatorAttemptExchangeService service;

    @BeforeEach
    void setup() {
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.just(new com.svedentsov.qa.pushquality.application.port.identity.PushActor("reader", java.util.Optional.ofNullable("reader"), com.svedentsov.qa.pushquality.application.port.identity.PushActor.TrustLevel.AUTHENTICATED)));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        when(profiles.attemptResult(PROJECT, CODE, RUN, ATTEMPT, MEMBER)).thenReturn(Mono.just(result(SELECTION)));
        when(diagnostics.readAttemptResult(PROJECT, CODE, VERSION, RUN, ATTEMPT, MEMBER)).thenReturn(Mono.just(result(SELECTION)));
        when(bindings.find(SELECTION)).thenReturn(Mono.just(binding(SELECTION, Visibility.AVAILABLE, "RUNNING")));
        when(bindings.findCost(any())).thenReturn(Mono.just(Cost.unavailable()));
        when(exchanges.find(PROJECT, RUN, BATCH, ATTEMPT)).thenReturn(Mono.just(exchange(false, "visible final answer", null)));
        when(transactions.getReactiveTransaction(any())).thenReturn(Mono.just(mock(ReactiveTransaction.class)));
        when(transactions.commit(any())).thenReturn(Mono.empty());
        when(transactions.rollback(any())).thenReturn(Mono.empty());
        service = new PushEvaluatorAttemptExchangeService(projects, permissions, profiles, diagnostics, bindings, exchanges, transactions);
    }

    @Test
    void bothSourcesUseTheSameExactPhysicalExchangeAfterPermissionsAndKeepUnknownTelemetry() {
        var profile = profile().block();
        assertThat(profile.source()).isEqualTo(Source.PROFILE);
        assertThat(profile.selection()).isEqualTo(SELECTION);
        assertThat(profile.request().text()).isEqualTo("[system]\nvisible instructions\n\n[user]\nvisible input");
        assertThat(profile.response().text()).isEqualTo("visible final answer");
        assertThat(profile.usage().tokenUsageConfirmed()).isFalse();
        assertThat(profile.usage().inputTokens()).isNull();
        assertThat(profile.usage().outputTokens()).isNull();
        assertThat(profile.usage().providerTotalDurationNanos()).isNull();
        assertThat(profile.metadata().inferenceManifest()).isNull();
        var order = inOrder(projects, permissions, profiles, bindings, exchanges);
        order.verify(projects).requireProjectAccess(PROJECT);
        order.verify(permissions).require(PROFILE_READ);
        order.verify(permissions).require(LLM_TRACE_READ);
        order.verify(profiles).attemptResult(PROJECT, CODE, RUN, ATTEMPT, MEMBER);
        order.verify(bindings).find(SELECTION);
        order.verify(exchanges).find(PROJECT, RUN, BATCH, ATTEMPT);
        order.verify(bindings).find(SELECTION);
        verifyNoInteractions(diagnostics);
        var diagnostic = diagnostic().block();
        assertThat(diagnostic.source()).isEqualTo(Source.EVALUATOR_TEST);
        assertThat(diagnostic.physicalExchangeId()).isEqualTo(profile.physicalExchangeId());
        assertThat(diagnostic.usage()).isEqualTo(profile.usage());
        verify(exchanges, never()).record(any());
        verify(transactions, times(2)).commit(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"project", "profile", "trace"})
    void deniedScopeOrPermissionPreventsEverySelectionAndStorageRead(String denied) {
        if (denied.equals("project"))
            when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.error(new AccessDeniedException("denied")));
        else when(permissions.require(denied.equals("profile") ? PROFILE_READ : LLM_TRACE_READ))
            .thenReturn(Mono.error(new AccessDeniedException("denied")));
        assertThatThrownBy(() -> profile().block()).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> diagnostic().block()).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(profiles, diagnostics, bindings, exchanges);
    }

    @Test
    void resubscriptionRechecksRevokedPermissionWithoutReusingPayload() {
        var read = profile();
        assertThat(read.block().request().state()).isEqualTo(State.SAVED);
        clearInvocations(profiles, bindings, exchanges);
        when(permissions.require(LLM_TRACE_READ)).thenReturn(Mono.error(new AccessDeniedException("revoked")));
        assertThatThrownBy(read::block).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(profiles, bindings, exchanges);
    }

    @ParameterizedTest
    @ValueSource(strings = {"project", "code", "version", "run", "attempt", "member"})
    void foreignAuthorizedSelectionCannotReachTraceStorage(String field) {
        var foreign = selection(field);
        when(diagnostics.readAttemptResult(PROJECT, CODE, VERSION, RUN, ATTEMPT, MEMBER)).thenReturn(Mono.just(result(foreign)));
        assertThatThrownBy(() -> diagnostic().block()).isInstanceOf(PushQualityFailure.class).hasMessageContaining("NOT_FOUND");
        verifyNoInteractions(bindings, exchanges);
    }

    @Test
    void subjectCodeAndVersionMustBothMatchNotMerelyHaveEqualBooleanComparisons() {
        var foreignSubject = new ExecutionAttemptSubject(EVALUATION, ROW, 17, "OTHER_CHECK", id(22), MEMBER, "AVAILABLE");
        var wrong = new ExecutionAttemptResult(PushEvaluatorExecutionContracts.CONTRACT_VERSION, PROJECT, CODE, VERSION, RUN,
            ATTEMPT, "RUNNING", foreignSubject, null, "PENDING", "RESULT_PENDING", null);
        when(profiles.attemptResult(PROJECT, CODE, RUN, ATTEMPT, MEMBER)).thenReturn(Mono.just(wrong));
        assertThatThrownBy(() -> profile().block()).isInstanceOf(PushQualityFailure.class).hasMessageContaining("NOT_FOUND");
        verifyNoInteractions(bindings, exchanges);
    }

    @ParameterizedTest
    @ValueSource(strings = {"row", "evaluation", "ordinal", "attempt"})
    void metadataCannotReplaceAnyAuthorizedCoordinate(String field) {
        when(bindings.find(SELECTION)).thenReturn(Mono.just(binding(selection(field), Visibility.AVAILABLE, "RUNNING")));
        assertThatThrownBy(() -> profile().block()).isInstanceOf(PushQualityFailure.class).hasMessageContaining("NOT_FOUND");
        verifyNoInteractions(exchanges);
    }

    @Test
    void logicalExecutionIdCannotBorrowAnotherPhysicalAttempt() {
        var value = binding(SELECTION, Visibility.AVAILABLE, "RUNNING");
        when(bindings.find(SELECTION)).thenReturn(Mono.just(new Binding(SELECTION, BATCH, id(31), TASK, "RUNNING", NOW,
            null, 2, value.expiresAt(), Visibility.AVAILABLE)));
        assertThatThrownBy(() -> profile().block()).isInstanceOf(PushQualityFailure.class).hasMessageContaining("NOT_FOUND");
        verifyNoInteractions(exchanges);
    }

    @ParameterizedTest
    @ValueSource(strings = {"EXPIRED", "DELETED", "UNAVAILABLE"})
    void anyBlockedSharedSourceHidesBothPartsBeforePayloadRead(String blocked) {
        when(bindings.find(SELECTION)).thenReturn(Mono.just(binding(SELECTION, Visibility.valueOf(blocked), "SUCCEEDED")));
        var view = profile().block();
        assertThat(view.request().state().name()).isEqualTo(blocked);
        assertThat(view.response()).isEqualTo(view.request());
        assertThat(view.request().text()).isNull();
        assertThat(view.metadata()).isNull();
        assertThat(view.usage()).isNull();
        verifyNoInteractions(exchanges);
    }

    @Test
    void expiryDuringStorageReadSuppressesAlreadyLoadedTextAndTelemetry() {
        when(bindings.find(SELECTION)).thenReturn(Mono.just(binding(SELECTION, Visibility.AVAILABLE, "RUNNING")),
            Mono.just(binding(SELECTION, Visibility.EXPIRED, "RUNNING")));
        var view = profile().block();
        assertThat(view.request().state()).isEqualTo(State.EXPIRED);
        assertThat(view.request().text()).isNull();
        assertThat(view.response().text()).isNull();
        assertThat(view.metadata()).isNull();
        assertThat(view.usage()).isNull();
        verify(exchanges).find(PROJECT, RUN, BATCH, ATTEMPT);
    }

    @Test
    void disappearanceOrReplacementOfTheBindingAfterPayloadReadNeverReturnsTheLoadedText() {
        var first = binding(SELECTION, Visibility.AVAILABLE, "RUNNING");
        when(bindings.find(SELECTION)).thenReturn(Mono.just(first), Mono.empty());
        assertThatThrownBy(() -> profile().block()).isInstanceOf(PushQualityFailure.class).hasMessageContaining("NOT_FOUND");
        var replacement = new Binding(SELECTION, id(51), ATTEMPT, TASK, "RUNNING", NOW, null, 2, first.expiresAt(), Visibility.AVAILABLE);
        when(bindings.find(SELECTION)).thenReturn(Mono.just(first), Mono.just(replacement));
        assertThatThrownBy(() -> profile().block()).isInstanceOf(PushQualityFailure.class).hasMessageContaining("IDENTITY_CONFLICT");
    }

    @Test
    void invalidPersistedPayloadProducesOnlyASafeConflictCodeOverHttp() {
        when(exchanges.find(PROJECT, RUN, BATCH, ATTEMPT)).thenReturn(Mono.error(new IllegalArgumentException("PRIVATE_PAYLOAD_SENTINEL")));
        var client = WebTestClient.bindToController(new PushEvaluatorAttemptExchangeController(service))
            .webFilter(new PushQualityFailureApiMapper()).build();
        var response = client.get().uri("/api/v1/projects/" + PROJECT + "/push-evaluators/" + CODE + "/executions/" + RUN
                + "/attempts/" + ATTEMPT + "/members/" + MEMBER + "/exchange").exchange()
            .expectStatus().isEqualTo(409).expectBody().returnResult();
        assertThat(new String(java.util.Objects.requireNonNullElse(response.getResponseBodyContent(), new byte[0]), java.nio.charset.StandardCharsets.UTF_8))
            .doesNotContain("PRIVATE_PAYLOAD_SENTINEL");
    }

    @ParameterizedTest
    @ValueSource(strings = {"QUEUED", "RUNNING", "SUCCEEDED", "FAILED", "CANCELLED", "INVALID_OUTPUT"})
    void absentSavedExchangeHasExplicitStateWithoutSyntheticRequestOrZeroUsage(String status) {
        when(bindings.find(SELECTION)).thenReturn(Mono.just(binding(SELECTION, Visibility.AVAILABLE, status)));
        when(exchanges.find(PROJECT, RUN, BATCH, ATTEMPT)).thenReturn(Mono.empty());
        var view = profile().block();
        assertThat(view.request().state()).isEqualTo(List.of("QUEUED", "RUNNING").contains(status) ? State.PENDING : State.UNAVAILABLE);
        assertThat(view.request().text()).isNull();
        assertThat(view.response()).isEqualTo(view.request());
        assertThat(view.metadata()).isNull();
        assertThat(view.usage()).isNull();
        verify(exchanges, times(1)).find(any(), any(), any(), any());
    }

    @Test
    void confirmedZeroIsPreservedAndRequestSurvivesMissingFinalAnswer() {
        when(exchanges.find(PROJECT, RUN, BATCH, ATTEMPT)).thenReturn(Mono.just(exchange(true, null, "PROVIDER_TIMEOUT")));
        var view = profile().block();
        assertThat(view.request().state()).isEqualTo(State.SAVED);
        assertThat(view.response().state()).isEqualTo(State.UNAVAILABLE);
        assertThat(view.response().unavailableReason()).isEqualTo("PROVIDER_TIMEOUT");
        assertThat(view.usage().tokenUsageConfirmed()).isTrue();
        assertThat(view.usage().inputTokens()).isZero();
        assertThat(view.usage().outputTokens()).isZero();
        assertThat(view.usage().scope()).isEqualTo(UsageScope.PHYSICAL_EXCHANGE);
    }

    @Test
    void differentMembersExposeOnePhysicalUsageIdentityWithoutAllocationOrProviderMutation() {
        var other = selection("member");
        when(profiles.attemptResult(PROJECT, CODE, RUN, ATTEMPT, other.memberId())).thenReturn(Mono.just(result(other)));
        when(bindings.find(other)).thenReturn(Mono.just(binding(other, Visibility.AVAILABLE, "RUNNING")));
        var a = profile().block();
        var b = service.profile(PROJECT, CODE, RUN, ATTEMPT, other.memberId()).block();
        assertThat(a.selection().memberId()).isNotEqualTo(b.selection().memberId());
        assertThat(a.physicalExchangeId()).isEqualTo(b.physicalExchangeId());
        assertThat(a.usage()).isEqualTo(b.usage());
        assertThat(a.subjectCount()).isEqualTo(2);
        verify(exchanges, never()).record(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"project", "run", "batch", "attempt", "task", "partial-tokens"})
    void returnedExchangeMustMatchEveryPersistedScopeField(String field) {
        var invalid = new Exchange(field.equals("attempt") ? id(44) : ATTEMPT, field.equals("project") ? id(45) : PROJECT,
            field.equals("run") ? id(46) : RUN, field.equals("batch") ? id(47) : BATCH,
            field.equals("task") ? "CLAIM_EXTRACT" : TASK, null, "saved-model", "saved-prompt", "private sentinel", "answer", null,
            false, null, field.equals("partial-tokens") ? 2 : null, null, null, null, null,
            null, null, null, null);
        when(exchanges.find(PROJECT, RUN, BATCH, ATTEMPT)).thenReturn(Mono.just(invalid));
        assertThatThrownBy(() -> profile().block()).isInstanceOf(PushQualityFailure.class)
            .hasMessageContaining("IDENTITY_CONFLICT").hasMessageNotContaining("private sentinel");
    }

    @Test
    void historicalInferenceSnapshotIsReturnedUnchangedWithoutResolvingCurrentDefaults() {
        var manifest = PushSemanticResolvedInferenceManifest.resolve(
            com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE, null);
        var transport = new PushSemanticTransportSnapshot(PushSemanticTransportSnapshot.VERSION,
            "historical-transport-v1", 1_000_000_001L, 10_000, 262_144, null);
        var saved = new Exchange(ATTEMPT, PROJECT, RUN, BATCH, TASK, "OLLAMA", manifest.modelName(), "historical-prompt",
            "visible request", "visible answer", null, true, 22, 7, 10L, 20L, 35L, 0L, manifest, transport, null, null);
        when(exchanges.find(PROJECT, RUN, BATCH, ATTEMPT)).thenReturn(Mono.just(saved));
        var view = diagnostic().block();
        assertThat(view.metadata().inferenceManifest()).isSameAs(manifest);
        assertThat(view.metadata().transportSnapshot()).isSameAs(transport);
        assertThat(profile().block().metadata().transportSnapshot()).isSameAs(transport);
        assertThat(view.usage().providerTotalDurationNanos()).isEqualTo(35L);
    }

    @Test
    void bothHttpRoutesReturnNoStoreWithExplicitNullsAndNoInternalCoordinates() throws Exception {
        var client = WebTestClient.bindToController(new PushEvaluatorAttemptExchangeController(service))
            .webFilter(new PushQualityFailureApiMapper()).build();
        String base = "/api/v1/projects/" + PROJECT + "/push-evaluators/" + CODE;
        for (String prefix : List.of("/executions", "/versions/" + VERSION + "/test-runs")) {
            var response = client.get().uri(base + prefix + "/" + RUN + "/attempts/" + ATTEMPT + "/members/" + MEMBER + "/exchange")
                .exchange().expectStatus().isOk().expectHeader().valueEquals("Cache-Control", "no-store")
                .expectBody().jsonPath("$.selection.rowNumber").isEqualTo(17)
                .jsonPath("$.physicalExchangeId").isEqualTo(ATTEMPT.toString())
                .jsonPath("$.usage.inputTokens").isEmpty().jsonPath("$.metadata.inferenceManifest").isEmpty()
                .jsonPath("$.metadata.transportSnapshot").isEmpty().returnResult();
            var body = new ObjectMapper().readTree(response.getResponseBodyContent());
            assertThat(body.path("usage").has("inputTokens")).isTrue();
            assertThat(body.toString()).doesNotContain("semanticBatchId", "artifactLocator", "contentHash", "outputFingerprint", "oracle", "providerPayload");
        }
    }

    private Mono<PushEvaluatorAttemptExchangeView> profile() {
        return service.profile(PROJECT, CODE, RUN, ATTEMPT, MEMBER);
    }

    private Mono<PushEvaluatorAttemptExchangeView> diagnostic() {
        return service.diagnostic(PROJECT, CODE, VERSION, RUN, ATTEMPT, MEMBER);
    }

    private static UUID id(int number) {
        return UUID.fromString("00000000-0000-0000-0000-" + String.format("%012d", number));
    }

    private static Selection selection(String field) {
        return new Selection(field.equals("project") ? id(11) : PROJECT, field.equals("code") ? "OTHER_CHECK" : CODE,
            field.equals("version") ? id(12) : VERSION, field.equals("run") ? id(13) : RUN,
            field.equals("attempt") ? id(14) : ATTEMPT, field.equals("member") ? "other-member" : MEMBER,
            field.equals("evaluation") ? id(16) : EVALUATION, field.equals("row") ? id(15) : ROW, field.equals("ordinal") ? 1 : 17);
    }

    private static ExecutionAttemptResult result(Selection selection) {
        return new ExecutionAttemptResult(PushEvaluatorExecutionContracts.CONTRACT_VERSION, selection.projectId(), selection.evaluatorCode(),
            selection.evaluatorVersionId(), selection.runId(), selection.attemptId(), "RUNNING",
            new ExecutionAttemptSubject(selection.rowEvaluationId(), selection.rowId(), selection.rowNumber(), selection.evaluatorCode(),
                selection.evaluatorVersionId(), selection.memberId(), "AVAILABLE"), null, "PENDING", "RESULT_PENDING", null);
    }

    private static Binding binding(Selection selection, Visibility visibility, String status) {
        return new Binding(selection, BATCH, ATTEMPT, TASK, status, NOW, null, 2, NOW.plusSeconds(3600), visibility);
    }

    private static Exchange exchange(boolean confirmed, String response, String reason) {
        return new Exchange(ATTEMPT, PROJECT, RUN, BATCH, TASK, null, "saved-model", "saved-prompt",
            "[system]\nvisible instructions\n\n[user]\nvisible input", response, reason, confirmed,
            confirmed ? 0 : null, confirmed ? 0 : null, null, null, null, null,
            null, null, null, null);
    }
}
