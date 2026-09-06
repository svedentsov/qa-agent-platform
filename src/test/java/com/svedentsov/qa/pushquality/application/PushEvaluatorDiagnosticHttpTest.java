package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.api.PushEvaluatorTestResultController;
import com.svedentsov.qa.pushquality.api.PushEvaluatorTestRunController;
import com.svedentsov.qa.pushquality.api.PushQualityFailureApiMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestRunPort.*;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetInputProjectionPort;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorAttemptResultContracts.AttemptResultValues;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorAttemptResultContracts.ExecutionAttemptResult;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.TransportConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionAttemptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionAttemptMember;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionAttemptSubject;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionRow;
import com.svedentsov.qa.pushquality.infrastructure.ApacheCommonsPushCsvParser;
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
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.*;
import static com.svedentsov.qa.pushquality.application.PushEvaluatorDiagnosticFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * HTTP transport + real authorization/material preparation, not a PostgreSQL/provider/browser E2E.
 */
class PushEvaluatorDiagnosticHttpTest {
    private static final Instant NOW = Instant.parse("2026-09-07T01:00:00Z");
    private static final String BASE = "/api/v1/projects/" + PROJECT + "/push-evaluators/" + CODE + "/versions/" + VERSION + "/test-runs";
    private final PushEvaluatorDiagnosticFixture fixture = new PushEvaluatorDiagnosticFixture();
    private final PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
    private final PushPermissionPort permissions = mock(PushPermissionPort.class);
    private final PushProjectDictionaryPort dictionaries = mock(PushProjectDictionaryPort.class);
    private final PushDatasetInputProjectionPort inputs = mock(PushDatasetInputProjectionPort.class);
    private final PushEvaluatorTestRunPort runs = mock(PushEvaluatorTestRunPort.class);
    private final PushEvaluatorExecutionHistoryPort history = mock(PushEvaluatorExecutionHistoryPort.class);
    private final PushSemanticOllamaCapabilityProbe probe = mock(PushSemanticOllamaCapabilityProbe.class);
    private final PushSemanticTransportConfigurationPort transport = mock(PushSemanticTransportConfigurationPort.class);
    private final Map<UUID, Snapshot> saved = new HashMap<>();
    private WebTestClient client;

    @BeforeEach
    void setup() {
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.just(new com.svedentsov.qa.pushquality.application.port.identity.PushActor("PRIVATE_ACTOR_SENTINEL", java.util.Optional.ofNullable("private-user"), com.svedentsov.qa.pushquality.application.port.identity.PushActor.TrustLevel.AUTHENTICATED)));
        when(permissions.require(PUSH_QUALITY_PROFILE_READ)).thenReturn(Mono.empty());
        when(permissions.require(PUSH_QUALITY_PROFILE_EDIT)).thenReturn(Mono.empty());
        when(permissions.requireAdminControlPlane(PUSH_QUALITY_PROMPT_EDIT)).thenReturn(Mono.empty());
        when(inputs.findRevision(PROJECT, DATASET, REVISION)).thenReturn(Mono.just(new PushDatasetInputProjectionPort.Revision(PROJECT, DATASET, REVISION, 7,
            DatasetPurpose.CALIBRATION, DatasetPurpose.CALIBRATION)));
        when(inputs.findInputs(PROJECT, DATASET, REVISION, List.of(ITEM))).thenReturn(Flux.just(new PushDatasetInputProjectionPort.InputSnapshot(PROJECT, DATASET, REVISION, ITEM, 17, 3,
            "{\"title\":\"Предложение\",\"body\":\"PRIVATE_INPUT_SENTINEL\"}")));
        when(probe.probe()).thenReturn(Mono.just(new PushSemanticOllamaCapabilityProbe.CapabilityDecision(PushSemanticOllamaCapabilityProbe.PROFILE_VERSION, true, List.of(), "b".repeat(64))));
        when(transport.current()).thenReturn(new TransportConfiguration("push-semantic-http-transport-v1", 180000, 10000, 262144));
        when(runs.create(any())).thenAnswer(invocation -> {
            var command = invocation.getArgument(0, Create.class);
            var result = snapshot(command, Status.PREPARING, ItemStatus.QUEUED);
            saved.put(result.job().id(), result);
            return Mono.just(result);
        });
        when(runs.find(eq(PROJECT), any())).thenAnswer(invocation -> Mono.justOrEmpty(saved.get(invocation.getArgument(1, UUID.class))));
        when(history.findRows(eq(PROJECT), eq(CODE), any())).thenReturn(Flux.empty());
        when(history.findAttemptLineage(eq(PROJECT), any(), eq(VERSION))).thenReturn(Flux.empty());
        client = client(true, true);
    }

    private WebTestClient client(boolean commands, boolean worker) {
        var refs = new PushEvaluatorProjectReferenceResolver(dictionaries);
        var deps = fixture.dependencies(refs, probe, transport);
        var sources = new PushEvaluatorMappingSourceReader(projects, permissions, inputs, new ApacheCommonsPushCsvParser(), new ObjectMapper());
        var service = new PushEvaluatorTestRunService(projects, permissions, fixture.catalog, fixture.factory, deps, sources, refs, runs,
            new PushEvaluatorTestLaunchPolicy(commands, worker), Clock.fixed(NOW, ZoneOffset.UTC));
        var mapper = new ObjectMapper().findAndRegisterModules().addMixIn(ProblemDetail.class, ProblemDetailJacksonMixin.class);
        var errors = new GlobalExceptionHandler(mock(MetricService.class), mapper);
        var transactions = mock(org.springframework.transaction.ReactiveTransactionManager.class);
        when(transactions.getReactiveTransaction(any())).thenReturn(Mono.just(mock(org.springframework.transaction.ReactiveTransaction.class)));
        when(transactions.commit(any())).thenReturn(Mono.empty());
        when(transactions.rollback(any())).thenReturn(Mono.empty());
        var results = new PushEvaluatorTestResultService(service, history, transactions);
        return WebTestClient.bindToController(new PushEvaluatorTestRunController(service), new PushEvaluatorTestResultController(results)).webFilter(new PushQualityFailureApiMapper())
            .apply(new MockServerConfigurer() {
                @Override
                public void beforeServerCreated(WebHttpHandlerBuilder builder) {
                    builder.exceptionHandlers(handlers -> handlers.addFirst(errors));
                }
            }).build();
    }

    @Test
    void launchAndPollReturnExactNoStoreMetadataWithoutPrivateExecutionMaterial() {
        var exchange = client.post().uri(BASE).contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key", "once").bodyValue(body()).exchange()
            .expectStatus().isAccepted().expectHeader().valueEquals("Cache-Control", "no-store")
            .expectHeader().exists("Location").expectHeader().exists("ETag")
            .expectBody().jsonPath("$.schemaVersion").isEqualTo("push-evaluator-test-run-v1")
            .jsonPath("$.evaluatorVersionId").isEqualTo(VERSION.toString()).jsonPath("$.evaluatorVersion").isEqualTo(1)
            .jsonPath("$.executionScope").isEqualTo("EVALUATOR_VERSION").jsonPath("$.executionKind").isEqualTo("EVALUATOR_TEST")
            .jsonPath("$.evidenceRole").isEqualTo("DIAGNOSTIC").jsonPath("$.progress.queued").isEqualTo(1)
            .jsonPath("$.items[0].itemId").isEqualTo(ITEM.toString()).jsonPath("$.items[0].frozenOrdinal").isEqualTo(17)
            .jsonPath("$.items[0].frozenItemRevision").isEqualTo(3).returnResult();
        assertPublicBody(exchange.getResponseBodyContent());
        String location = exchange.getResponseHeaders().getFirst("Location");
        clearInvocations(probe, transport, inputs, fixture.catalog, permissions);
        client.get().uri(location).exchange().expectStatus().isOk().expectHeader().valueEquals("Cache-Control", "no-store")
            .expectHeader().valueEquals("ETag", exchange.getResponseHeaders().getFirst("ETag"))
            .expectBody().jsonPath("$.status").isEqualTo("PREPARING");
        verifyNoInteractions(probe, transport, inputs, fixture.catalog);
        verify(permissions, never()).require(PUSH_QUALITY_PROFILE_EDIT);
        verify(permissions, never()).requireAdminControlPlane(anyString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"empty", "null-item", "duplicate", "too-many", "missing-revision", "oracle", "inputJson", "approvalId", "material", "budget", "lease", "bad-reference", "too-many-reference-entries"})
    void invalidOrTrustedStateBodiesAreRejectedBeforePreparation(String invalid) {
        var body = body();
        switch (invalid) {
            case "empty" -> body.put("itemIds", List.of());
            case "null-item" -> body.put("itemIds", Collections.singletonList(null));
            case "duplicate" -> body.put("itemIds", List.of(ITEM, ITEM));
            case "too-many" ->
                body.put("itemIds", java.util.stream.IntStream.range(1, 22).mapToObj(PushEvaluatorDiagnosticFixture::id).toList());
            case "missing-revision" -> body.remove("datasetRevisionId");
            case "bad-reference" -> body.put("referenceVersions", Map.of("PRODUCT_CATALOG", "not-a-uuid"));
            case "too-many-reference-entries" ->
                body.put("referenceEntries", Map.of("PRODUCT_CATALOG", Collections.nCopies(17, ITEM)));
            default -> body.put(invalid, "UNTRUSTED_SENTINEL");
        }
        client.post().uri(BASE).contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key", "once").bodyValue(body).exchange().expectStatus().isBadRequest();
        verifyNoInteractions(projects, fixture.catalog, inputs, probe, runs);
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "blank", "too-long"})
    void invalidIdempotencyHeadersCannotCreateAJob(String invalid) {
        var request = client.post().uri(BASE).contentType(MediaType.APPLICATION_JSON);
        if (!invalid.equals("missing"))
            request.header("Idempotency-Key", invalid.equals("blank") ? " " : "k".repeat(256));
        request.bodyValue(body()).exchange().expectStatus().isBadRequest();
        verifyNoInteractions(runs, inputs, probe, fixture.catalog);
    }

    @ParameterizedTest
    @ValueSource(strings = {"read", "edit", "global"})
    void launchEnforcesCurrentPermissionsBeforeReadingPrivateInputs(String denied) {
        switch (denied) {
            case "read" ->
                when(permissions.require(PUSH_QUALITY_PROFILE_READ)).thenReturn(Mono.error(new AccessDeniedException("denied")));
            case "edit" ->
                when(permissions.require(PUSH_QUALITY_PROFILE_EDIT)).thenReturn(Mono.error(new AccessDeniedException("denied")));
            case "global" ->
                when(permissions.requireAdminControlPlane(PUSH_QUALITY_PROMPT_EDIT)).thenReturn(Mono.error(new AccessDeniedException("denied")));
            default -> throw new AssertionError(denied);
        }
        client.post().uri(BASE).contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key", "once").bodyValue(body()).exchange().expectStatus().isForbidden();
        verifyNoInteractions(runs, fixture.catalog, inputs, probe);
    }

    @ParameterizedTest
    @ValueSource(strings = {"api", "worker"})
    void disabledRolloutCannotPrepareOrEnqueue(String disabled) {
        client = client(!disabled.equals("api"), !disabled.equals("worker"));
        var response = client.post().uri(BASE).contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key", "once").bodyValue(body()).exchange()
            .expectStatus().isEqualTo(503).expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .expectBody().jsonPath("$.code").isEqualTo(disabled.equals("api") ? "TEST_LAUNCH_DISABLED" : "TEST_WORKER_DISABLED")
            .jsonPath("$.diagnosticReference").isNotEmpty().returnResult();
        assertPublicBody(response.getResponseBodyContent());
        verifyNoInteractions(runs, fixture.catalog, inputs, probe);
        verify(permissions).require(PUSH_QUALITY_PROFILE_EDIT);
    }

    @Test
    void inaccessibleProjectDoesNotRevealOrReadJobsEvenWithKnownRunId() {
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.error(new NotFoundException("Проект не найден")));
        client.post().uri(BASE).contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key", "once").bodyValue(body()).exchange().expectStatus().isNotFound();
        client.get().uri(BASE + "/" + id(91)).exchange().expectStatus().isNotFound();
        client.post().uri(BASE + "/" + id(91) + "/cancel").exchange().expectStatus().isNotFound();
        client.post().uri(BASE + "/" + id(91) + "/retry").header("Idempotency-Key", "retry").exchange().expectStatus().isNotFound();
        verifyNoInteractions(runs, fixture.catalog, inputs, probe, permissions);
    }

    @Test
    void editRevokedAfterPreparationCannotEnqueueTheJob() {
        when(permissions.require(PUSH_QUALITY_PROFILE_EDIT)).thenReturn(Mono.empty(), Mono.error(new AccessDeniedException("revoked")));
        client.post().uri(BASE).contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key", "once").bodyValue(body()).exchange().expectStatus().isForbidden();
        verify(fixture.runtimeCapabilities).inspect(anyString());
        verify(runs, never()).create(any());
    }

    @Test
    void readRemainsAvailableWithLaunchDisabledButRechecksReadPermission() {
        client.post().uri(BASE).contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key", "once").bodyValue(body()).exchange().expectStatus().isAccepted();
        var job = saved.values().iterator().next().job();
        client = client(false, false);
        client.get().uri(BASE + "/" + job.id()).exchange().expectStatus().isOk();
        clearInvocations(runs, fixture.catalog, inputs, probe);
        when(permissions.require(PUSH_QUALITY_PROFILE_READ)).thenReturn(Mono.error(new AccessDeniedException("revoked")));
        client.get().uri(BASE + "/" + job.id()).exchange().expectStatus().isForbidden();
        verifyNoInteractions(runs, fixture.catalog, inputs, probe);
    }

    @Test
    void cancelStillWorksWithLaunchDisabledAndWithoutGlobalEditOrAvailableSource() {
        client.post().uri(BASE).contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key", "once").bodyValue(body()).exchange().expectStatus().isAccepted();
        var original = saved.values().iterator().next();
        when(runs.cancel(eq(PROJECT), eq(original.job().id()), any())).thenReturn(Mono.just(original));
        client = client(false, false);
        clearInvocations(runs, fixture.catalog, inputs, probe, permissions);
        when(permissions.requireAdminControlPlane(PUSH_QUALITY_PROMPT_EDIT)).thenReturn(Mono.error(new AccessDeniedException("not an admin")));
        client.post().uri(BASE + "/" + original.job().id() + "/cancel").exchange().expectStatus().isOk().expectHeader().valueEquals("Cache-Control", "no-store");
        verify(runs).cancel(PROJECT, original.job().id(), NOW);
        verifyNoInteractions(fixture.catalog, inputs, probe);
        verify(permissions, never()).requireAdminControlPlane(anyString());
    }

    @Test
    void wrongVersionAndUnknownRunAreNotFoundWithoutReadingOtherMaterial() {
        client.post().uri(BASE).contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key", "once").bodyValue(body()).exchange().expectStatus().isAccepted();
        var job = saved.values().iterator().next().job();
        clearInvocations(fixture.catalog, inputs, probe);
        client.get().uri(BASE.replace(VERSION.toString(), id(90).toString()) + "/" + job.id()).exchange().expectStatus().isNotFound();
        client.get().uri(BASE + "/" + id(99)).exchange().expectStatus().isNotFound();
        client.post().uri(BASE + "/" + job.id() + "/cancel").contentType(MediaType.APPLICATION_JSON).bodyValue(Map.of("status", "COMPLETED"))
            .exchange().expectStatus().isBadRequest();
        verifyNoInteractions(fixture.catalog, inputs, probe);
        verify(runs, never()).cancel(any(), any(), any());
    }

    @Test
    void retryRejectsActiveParentAndBodySelectionOverride() {
        client.post().uri(BASE).contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key", "once").bodyValue(body()).exchange().expectStatus().isAccepted();
        var job = saved.values().iterator().next().job();
        clearInvocations(fixture.catalog, inputs, probe);
        client.post().uri(BASE + "/" + job.id() + "/retry").header("Idempotency-Key", "retry").exchange().expectStatus().isEqualTo(409);
        client.post().uri(BASE + "/" + job.id() + "/retry").contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key", "retry")
            .bodyValue(Map.of("itemIds", List.of(ITEM))).exchange().expectStatus().isBadRequest();
        verify(runs, never()).retryFailed(any(), any(), anyString(), anyString(), any());
        verifyNoInteractions(fixture.catalog, inputs, probe);
    }

    @Test
    void retryUsesOnlyFailedItemsAndReturnsTheSameServerChildOnReplay() {
        client.post().uri(BASE).contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key", "once").bodyValue(body()).exchange().expectStatus().isAccepted();
        var original = saved.values().iterator().next().job();
        var failed = new SelectedItem(id(60), ITEM, 1, 17, 3, ItemStatus.FAILED, 3, "TEST_ITEM_EXECUTION_FAILED", NOW, NOW);
        var completed = new SelectedItem(id(61), id(18), 2, 18, 2, ItemStatus.COMPLETED, 3, null, NOW, NOW);
        var parent = new Job(original.id(), PROJECT, DATASET, REVISION, original.material(), original.dependencies(), original.requestFingerprint(), "CALIBRATION",
            SelectionMode.SELECTED, null, 1, 2, Status.PARTIAL, 5, original.createdBy(), NOW, NOW, NOW);
        saved.put(parent.id(), new Snapshot(parent, List.of(failed, completed)));
        var child = new Snapshot(new Job(id(70), PROJECT, DATASET, REVISION, parent.material(), parent.dependencies(), "d".repeat(64), "CALIBRATION",
            SelectionMode.FAILED_ONLY, parent.id(), 2, 1, Status.PREPARING, 1, parent.createdBy(), NOW, NOW, null),
            List.of(new SelectedItem(id(71), ITEM, 1, 17, 3, ItemStatus.QUEUED, 1, null, null, null)));
        when(runs.retryFailed(eq(PROJECT), eq(parent.id()), anyString(), eq(parent.createdBy()), eq(NOW))).thenReturn(Mono.just(child));
        saved.put(child.job().id(), child);
        clearInvocations(inputs);
        String key = PushSemanticPromptEnvelopeFactory.rawSha256("retry-same");
        for (int replay = 0; replay < 2; replay++) {
            var response = client.post().uri(BASE + "/" + parent.id() + "/retry").header("Idempotency-Key", "retry-same").exchange().expectStatus().isAccepted()
                .expectHeader().valueEquals("Location", BASE + "/" + child.job().id()).expectHeader().valueEquals("Cache-Control", "no-store")
                .expectBody().jsonPath("$.id").isEqualTo(child.job().id().toString()).jsonPath("$.parentRunId").isEqualTo(parent.id().toString())
                .jsonPath("$.attempt").isEqualTo(2).jsonPath("$.selectionMode").isEqualTo("FAILED_ONLY")
                .jsonPath("$.progress.total").isEqualTo(1).jsonPath("$.items[0].itemId").isEqualTo(ITEM.toString())
                .jsonPath("$.items[0].frozenOrdinal").isEqualTo(17).returnResult();
            assertPublicBody(response.getResponseBodyContent());
        }
        verify(runs, times(2)).retryFailed(PROJECT, parent.id(), key, parent.createdBy(), NOW);
        verifyNoInteractions(inputs);
    }

    @Test
    void savedDiagnosticResultsRemainReadableWithoutSourceTraceModelOrLaunchRights() throws Exception {
        var job = savedResultJob(Status.COMPLETED, ItemStatus.COMPLETED, null);
        var result = new ObjectMapper().readTree("""
            {"evaluatorCode":"%s","evaluatorVersionId":"%s","status":"COMPLETED","outcomeCode":"VIOLATION",
             "reason":"Сохранённое объяснение","score":0,"applicable":true,
             "evidence":[{"field":"title","quote":"Сохранённая цитата","oracle":"PRIVATE_INPUT_SENTINEL"}],
             "inputValues":"PRIVATE_INPUT_SENTINEL","oracle":"PRIVATE_INPUT_SENTINEL","llmRequestText":"PRIVATE_PROMPT_SENTINEL"}
            """.formatted(CODE, VERSION));
        when(history.findRows(PROJECT, CODE, job)).thenReturn(Flux.just(new ExecutionRow(id(60), 1, "EXPIRED",
            new ObjectMapper().createObjectNode().put("private", "PRIVATE_INPUT_SENTINEL"), result, List.of())));
        clearInvocations(inputs, probe, transport, fixture.catalog, permissions, history);
        var response = client(false, false).get().uri(BASE + "/" + job + "/results").exchange().expectStatus().isOk()
            .expectHeader().valueEquals("Cache-Control", "no-store").expectBody()
            .jsonPath("$.schemaVersion").isEqualTo("push-evaluator-test-results-v1")
            .jsonPath("$.run.id").isEqualTo(job.toString()).jsonPath("$.run.items[0].frozenOrdinal").isEqualTo(17)
            .jsonPath("$.items[0].executionItemId").isEqualTo(id(60).toString())
            .jsonPath("$.items[0].availability").isEqualTo("SAVED").jsonPath("$.items[0].sourceState").isEqualTo("EXPIRED")
            .jsonPath("$.items[0].result.reason").isEqualTo("Сохранённое объяснение").jsonPath("$.items[0].result.score").isEqualTo(0)
            .jsonPath("$.items[0].result.evidence[0].quote").isEqualTo("Сохранённая цитата").returnResult();
        assertPublicBody(response.getResponseBodyContent());
        verify(history).findRows(PROJECT, CODE, job);
        verifyNoMoreInteractions(history);
        verifyNoInteractions(inputs, probe, transport, fixture.catalog);
        verify(permissions).require(PUSH_QUALITY_PROFILE_READ);
        verifyNoMoreInteractions(permissions);
    }

    @Test
    void preparationFailureBeforeOperationalRowsHasAnHonestAbsentResultAndServerCode() {
        var job = savedResultJob(Status.FAILED, ItemStatus.FAILED, "TEST_SOURCE_RETENTION_EXPIRED");
        client.get().uri(BASE + "/" + job + "/results").exchange().expectStatus().isOk().expectBody()
            .jsonPath("$.run.items[0].failureCode").isEqualTo("TEST_SOURCE_RETENTION_EXPIRED")
            .jsonPath("$.items[0].availability").isEqualTo("NOT_PRODUCED")
            .jsonPath("$.items[0].sourceState").isEqualTo("UNKNOWN").jsonPath("$.items[0].result").isEmpty();
    }

    @Test
    void completedItemWithoutItsStoredEnvelopeIsUnavailableNotAZeroScore() {
        var job = savedResultJob(Status.COMPLETED, ItemStatus.COMPLETED, null);
        client.get().uri(BASE + "/" + job + "/results").exchange().expectStatus().isOk().expectBody()
            .jsonPath("$.items[0].availability").isEqualTo("UNAVAILABLE").jsonPath("$.items[0].result").isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"foreign-row", "duplicate-row", "foreign-code", "foreign-version", "missing-version"})
    void resultsFailClosedForUnselectedRowsAndForeignEnvelopeIdentity(String scenario) {
        var job = savedResultJob(Status.COMPLETED, ItemStatus.COMPLETED, null);
        var json = new ObjectMapper().createObjectNode().put("evaluatorCode", scenario.equals("foreign-code") ? "FOREIGN" : CODE)
            .put("evaluatorVersionId", scenario.equals("foreign-version") ? id(88).toString() : VERSION.toString()).put("status", "COMPLETED");
        if (scenario.equals("missing-version")) json.remove("evaluatorVersionId");
        var row = new ExecutionRow(scenario.equals("foreign-row") ? id(99) : id(60), 1, "AVAILABLE", new ObjectMapper().createObjectNode(), json, List.of());
        when(history.findRows(PROJECT, CODE, job)).thenReturn(scenario.equals("duplicate-row") ? Flux.just(row, row) : Flux.just(row));
        client.get().uri(BASE + "/" + job + "/results").exchange().expectStatus().isEqualTo(409)
            .expectBody().jsonPath("$.code").isEqualTo("TEST_RESULT_IDENTITY_CONFLICT");
    }

    @ParameterizedTest
    @ValueSource(strings = {"permission", "project", "version", "code", "run"})
    void resultAuthorizationAndExactIdentityAreCheckedBeforeReadingRows(String scenario) {
        var job = savedResultJob(Status.COMPLETED, ItemStatus.COMPLETED, null);
        String path = BASE + "/" + job + "/results";
        if (scenario.equals("permission"))
            when(permissions.require(PUSH_QUALITY_PROFILE_READ)).thenReturn(Mono.error(new AccessDeniedException("DENIED")));
        if (scenario.equals("project"))
            when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.error(new AccessDeniedException("DENIED")));
        if (scenario.equals("version")) path = path.replace(VERSION.toString(), id(81).toString());
        if (scenario.equals("code")) path = path.replace(CODE, "FOREIGN");
        if (scenario.equals("run")) path = path.replace(job.toString(), id(82).toString());
        client.get().uri(path).exchange().expectStatus().isEqualTo(scenario.equals("permission") || scenario.equals("project") ? 403 : 404);
        verifyNoInteractions(history);
    }

    private UUID savedResultJob(Status status, ItemStatus itemStatus, String failureCode) {
        client.post().uri(BASE).contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key", "saved-result").bodyValue(body()).exchange().expectStatus().isAccepted();
        var original = saved.values().iterator().next().job();
        var job = new Job(original.id(), PROJECT, DATASET, REVISION, original.material(), original.dependencies(), original.requestFingerprint(), "CALIBRATION",
            SelectionMode.SELECTED, null, 1, 1, status, 3, original.createdBy(), NOW, NOW, NOW);
        saved.put(job.id(), new Snapshot(job, List.of(new SelectedItem(id(60), ITEM, 1, 17, 3, itemStatus, 3, failureCode, NOW, NOW))));
        return job.id();
    }

    @Test
    void diagnosticAttemptsAndExactOldValuesUseManifestWithoutProfileSourceOrTrace() {
        var job = savedResultJob(Status.COMPLETED, ItemStatus.COMPLETED, null);
        var subject = attemptSubject(id(60), PushEvaluatorTestRuntimeSnapshot.evaluationId(id(60)), 1, CODE, VERSION, "item_1");
        var old = attempt(id(91), subject, id(92));
        var latest = attempt(id(93), subject, id(94));
        when(history.findAttemptLineage(PROJECT, job, VERSION)).thenReturn(Flux.just(old, latest));
        when(history.findAttemptResult(PROJECT, CODE, job, VERSION, id(91), "item_1"))
            .thenReturn(Mono.just(attemptValue(PROJECT, CODE, VERSION, job, id(91), subject)));
        clearInvocations(inputs, probe, transport, fixture.catalog, permissions, history);
        var reader = client(false, false);
        var metadata = reader.get().uri(BASE + "/" + job + "/attempts").exchange().expectStatus().isOk()
            .expectHeader().valueEquals("Cache-Control", "no-store").expectBody()
            .jsonPath("$.schemaVersion").isEqualTo("push-evaluator-test-attempts-v1")
            .jsonPath("$.run.items[0].frozenOrdinal").isEqualTo(17)
            .jsonPath("$.attempts.length()").isEqualTo(2)
            .jsonPath("$.attempts[0].subjects[0].rowNumber").isEqualTo(1)
            .jsonPath("$.attempts[0].subjects[0].sourceState").isEqualTo("EXPIRED")
            .jsonPath("$.attempts[0].attemptId").isEqualTo(id(91).toString()).returnResult();
        assertPublicBody(metadata.getResponseBodyContent());
        var values = reader.get().uri(BASE + "/" + job + "/attempts/" + id(91) + "/members/item_1/result").exchange().expectStatus().isOk()
            .expectHeader().valueEquals("Cache-Control", "no-store").expectBody()
            .jsonPath("$.runId").isEqualTo(job.toString()).jsonPath("$.attemptId").isEqualTo(id(91).toString())
            .jsonPath("$.values.rawScore").isEqualTo(0).jsonPath("$.values.reason").isEqualTo("Сохранённый ответ старой попытки")
            .returnResult();
        assertPublicBody(values.getResponseBodyContent());
        verify(history).findAttemptLineage(PROJECT, job, VERSION);
        verify(history).findAttemptResult(PROJECT, CODE, job, VERSION, id(91), "item_1");
        verifyNoMoreInteractions(history);
        verifyNoInteractions(inputs, probe, transport, fixture.catalog);
        verify(permissions, times(2)).require(PUSH_QUALITY_PROFILE_READ);
        verifyNoMoreInteractions(permissions);
    }

    @Test
    void noDispatchAndLegacyAttemptMembershipAreNotFabricated() {
        var job = savedResultJob(Status.FAILED, ItemStatus.FAILED, "TEST_SOURCE_RETENTION_EXPIRED");
        client.get().uri(BASE + "/" + job + "/attempts").exchange().expectStatus().isOk().expectBody().jsonPath("$.attempts").isEmpty();
        when(history.findAttemptLineage(PROJECT, job, VERSION)).thenReturn(Flux.just(new ExecutionAttemptLineage(id(91), "FAILED",
            "CONFIGURABLE_EVALUATOR", NOW, NOW, List.of(new ExecutionAttemptMember(VERSION)), "UNAVAILABLE", "ROW_RESULT_MEMBERS_NOT_PERSISTED")));
        client.get().uri(BASE + "/" + job + "/attempts").exchange().expectStatus().isOk().expectBody()
            .jsonPath("$.attempts[0].rowResultLineageStatus").isEqualTo("UNAVAILABLE")
            .jsonPath("$.attempts[0].subjects").isEmpty().jsonPath("$.attempts[0].stageResultId").isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"row", "evaluation", "ordinal", "code", "version", "duplicate", "overflow"})
    void diagnosticAttemptSubjectsMustMatchEveryFrozenManifestCoordinate(String scenario) {
        var job = savedResultJob(Status.COMPLETED, ItemStatus.COMPLETED, null);
        var subject = attemptSubject(scenario.equals("row") ? id(99) : id(60),
            scenario.equals("evaluation") ? id(99) : PushEvaluatorTestRuntimeSnapshot.evaluationId(id(60)),
            scenario.equals("ordinal") ? 17 : 1, scenario.equals("code") ? "OTHER_CODE" : CODE,
            scenario.equals("version") ? id(99) : VERSION, "item_1");
        var attempt = attempt(id(91), subject, id(92));
        var rows = scenario.equals("duplicate") ? Flux.just(attempt, attempt) : scenario.equals("overflow") ?
            Flux.range(1000, PushEvaluatorTestResultService.MAX_DIAGNOSTIC_ATTEMPTS + 1).map(index -> attempt(id(index), subject, id(92))) : Flux.just(attempt);
        when(history.findAttemptLineage(PROJECT, job, VERSION)).thenReturn(rows);
        client.get().uri(BASE + "/" + job + "/attempts").exchange().expectStatus().isEqualTo(409)
            .expectBody().jsonPath("$.code").isEqualTo("TEST_ATTEMPT_LINEAGE_IDENTITY_CONFLICT");
    }

    @ParameterizedTest
    @ValueSource(strings = {"permission", "project", "version", "code", "run"})
    void bothDiagnosticAttemptReadsAuthorizeBeforeLineageOrValues(String scenario) {
        var job = savedResultJob(Status.COMPLETED, ItemStatus.COMPLETED, null);
        String path = BASE + "/" + job + "/attempts";
        if (scenario.equals("permission"))
            when(permissions.require(PUSH_QUALITY_PROFILE_READ)).thenReturn(Mono.error(new AccessDeniedException("DENIED")));
        if (scenario.equals("project"))
            when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.error(new AccessDeniedException("DENIED")));
        if (scenario.equals("version")) path = path.replace(VERSION.toString(), id(81).toString());
        if (scenario.equals("code")) path = path.replace(CODE, "FOREIGN");
        if (scenario.equals("run")) path = path.replace(job.toString(), id(82).toString());
        int status = scenario.equals("permission") || scenario.equals("project") ? 403 : 404;
        client.get().uri(path).exchange().expectStatus().isEqualTo(status);
        client.get().uri(path + "/" + id(91) + "/members/item_1/result").exchange().expectStatus().isEqualTo(status);
        verifyNoInteractions(history);
    }

    @ParameterizedTest
    @ValueSource(strings = {"project", "version", "code", "run", "attempt", "member", "row", "evaluation", "ordinal", "subject-code", "subject-version"})
    void diagnosticAttemptValuesRejectForeignProjectionWithoutFallback(String scenario) {
        var job = savedResultJob(Status.COMPLETED, ItemStatus.COMPLETED, null);
        var subject = attemptSubject(scenario.equals("row") ? id(99) : id(60),
            scenario.equals("evaluation") ? id(99) : PushEvaluatorTestRuntimeSnapshot.evaluationId(id(60)),
            scenario.equals("ordinal") ? 17 : 1, scenario.equals("subject-code") ? "OTHER_CODE" : CODE, scenario.equals("subject-version") ? id(99) : VERSION,
            scenario.equals("member") ? "foreign_member" : "item_1");
        when(history.findAttemptResult(PROJECT, CODE, job, VERSION, id(91), "item_1")).thenReturn(Mono.just(attemptValue(
            scenario.equals("project") ? id(99) : PROJECT, scenario.equals("code") ? "OTHER_CODE" : CODE,
            scenario.equals("version") ? id(99) : VERSION, scenario.equals("run") ? id(99) : job,
            scenario.equals("attempt") ? id(99) : id(91), subject)));
        client.get().uri(BASE + "/" + job + "/attempts/" + id(91) + "/members/item_1/result").exchange().expectStatus().isEqualTo(409)
            .expectBody().jsonPath("$.code").isEqualTo("TEST_ATTEMPT_LINEAGE_IDENTITY_CONFLICT");
        verify(history).findAttemptResult(PROJECT, CODE, job, VERSION, id(91), "item_1");
        verifyNoMoreInteractions(history);
    }

    @Test
    void missingAttemptOrMemberIsNotFoundAndMalformedMemberIsRejected() {
        var job = savedResultJob(Status.COMPLETED, ItemStatus.COMPLETED, null);
        when(history.findAttemptResult(PROJECT, CODE, job, VERSION, id(91), "item_1")).thenReturn(Mono.empty());
        client.get().uri(BASE + "/" + job + "/attempts/" + id(91) + "/members/item_1/result").exchange().expectStatus().isNotFound()
            .expectBody().jsonPath("$.code").isEqualTo("TEST_ATTEMPT_NOT_FOUND");
        clearInvocations(history, runs);
        client.get().uri(BASE + "/" + job + "/attempts/" + id(91) + "/members/" + "x".repeat(161) + "/result").exchange().expectStatus().isBadRequest();
        verifyNoInteractions(history, runs);
    }

    private static ExecutionAttemptSubject attemptSubject(UUID row, UUID evaluation, int ordinal, String code, UUID version, String member) {
        return new ExecutionAttemptSubject(evaluation, row, ordinal, code, version, member, "EXPIRED");
    }

    private static ExecutionAttemptLineage attempt(UUID attemptId, ExecutionAttemptSubject subject, UUID resultId) {
        return new ExecutionAttemptLineage(attemptId, "COMPLETED", "CONFIGURABLE_EVALUATOR", NOW, NOW,
            List.of(new ExecutionAttemptMember(subject.evaluatorVersionId())), "RESULTS_RECORDED", null, List.of(subject), resultId);
    }

    private static ExecutionAttemptResult attemptValue(UUID project, String code, UUID version, UUID run, UUID attempt, ExecutionAttemptSubject subject) {
        var values = new AttemptResultValues("configurable-evaluator-score-v2", java.math.BigDecimal.ZERO,
            "Сохранённый ответ старой попытки", null, null, null, null, List.of());
        return new ExecutionAttemptResult(com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.CONTRACT_VERSION,
            project, code, version, run, attempt, "COMPLETED", subject, id(92), "AVAILABLE", null, values);
    }

    private static LinkedHashMap<String, Object> body() {
        var body = new LinkedHashMap<String, Object>();
        body.put("datasetId", DATASET);
        body.put("datasetRevisionId", REVISION);
        body.put("itemIds", List.of(ITEM));
        return body;
    }

    private static Snapshot snapshot(Create command, Status status, ItemStatus itemStatus) {
        var job = new Job(command.id(), command.projectId(), command.datasetId(), command.datasetRevisionId(), command.material(), command.dependencies(),
            "c".repeat(64), "CALIBRATION", SelectionMode.SELECTED, null, 1, 1, status, 1, command.actor(), NOW, NOW, null);
        return new Snapshot(job, List.of(new SelectedItem(id(60), ITEM, 1, 17, 3, itemStatus, 1, null, null, null)));
    }

    private static void assertPublicBody(byte[] body) {
        assertThat(new String(body, StandardCharsets.UTF_8)).doesNotContain("PRIVATE_PROMPT_SENTINEL", "PRIVATE_INPUT_SENTINEL", "PRIVATE_ACTOR_SENTINEL",
            "executionMaterial", "materialVersion", "promptLineage", "runtimeContracts", "inference", "approvalId", "fencingToken", "idempotency", "oracle", "artifactLocator");
    }
}
