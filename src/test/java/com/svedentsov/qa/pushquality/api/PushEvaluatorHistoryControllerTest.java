package com.svedentsov.qa.pushquality.api;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.svedentsov.qa.pushquality.application.*;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionSummary;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.OutcomeState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorHistoryContracts.DiagnosticSummary;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorHistoryContracts.Entry;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorHistoryContracts.Page;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.ReactiveTransaction;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_PROFILE_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Real controller/service/serialization; repositories alone are mocked.
 */
class PushEvaluatorHistoryControllerTest {
    private static final UUID PROJECT = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID VERSION = UUID.fromString("20000000-0000-0000-0000-000000000001");
    private static final UUID PROFILE = UUID.fromString("30000000-0000-0000-0000-000000000001");
    private static final UUID RUN = UUID.fromString("40000000-0000-0000-0000-000000000001");
    private static final UUID TEST = UUID.fromString("f0000000-0000-0000-0000-000000000001");
    private static final String CODE = "CHECK_CLARITY";
    private static final Instant TIME = Instant.parse("2026-09-07T00:00:00Z");
    private static final String PATH = "/api/v1/projects/" + PROJECT + "/push-evaluators/" + CODE + "/history";
    private PushProjectScopeAuthorizer projects;
    private PushPermissionPort permissions;
    private PushEvaluatorExecutionHistoryPort profiles;
    private PushEvaluatorDiagnosticHistoryPort diagnostics;
    private ReactiveTransactionManager transactions;
    private WebTestClient client;

    @BeforeEach
    void prepare() {
        projects = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PushPermissionPort.class);
        profiles = mock(PushEvaluatorExecutionHistoryPort.class);
        diagnostics = mock(PushEvaluatorDiagnosticHistoryPort.class);
        transactions = mock(ReactiveTransactionManager.class);
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.just(mock(PushActor.class)));
        when(permissions.require(PUSH_QUALITY_PROFILE_READ)).thenReturn(Mono.empty());
        when(profiles.list(any())).thenReturn(Flux.empty());
        when(diagnostics.list(any())).thenReturn(Flux.empty());
        when(transactions.getReactiveTransaction(any())).thenReturn(Mono.just(mock(ReactiveTransaction.class)));
        when(transactions.commit(any())).thenReturn(Mono.empty());
        when(transactions.rollback(any())).thenReturn(Mono.empty());
        client = WebTestClient.bindToController(new PushEvaluatorHistoryController(new PushEvaluatorHistoryService(
            projects, permissions, profiles, diagnostics, transactions))).webFilter(new PushQualityFailureApiMapper()).build();
    }

    @Test
    void mixedMetadataRequiresOnlyReaderAndUsesUnsignedUuidOrderingInOneReadOnlySnapshot() {
        when(profiles.list(any())).thenReturn(Flux.just(profile()));
        when(diagnostics.list(any())).thenReturn(Flux.just(diagnostic(PROJECT, VERSION, TEST, "FAILED")));
        client.get().uri(PATH).exchange().expectStatus().isOk().expectHeader().valueEquals("Cache-Control", "no-store")
            .expectBody().jsonPath("$.schemaVersion").isEqualTo("push-evaluator-history-v1")
            .jsonPath("$.items.length()").isEqualTo(2)
            .jsonPath("$.items[0].entryType").isEqualTo("EVALUATOR_TEST")
            .jsonPath("$.items[0].runId").isEqualTo(TEST.toString())
            .jsonPath("$.items[0].status").isEqualTo("FAILED")
            .jsonPath("$.items[0].diagnosticRun.startedAt").isEmpty()
            .jsonPath("$.items[0].diagnosticRun.sourceState").isEqualTo("UNKNOWN")
            .jsonPath("$.items[0].profileExecution").isEmpty()
            .jsonPath("$.items[0].diagnosticRun.executionMaterial").doesNotExist()
            .jsonPath("$.items[0].diagnosticRun.inputValues").doesNotExist()
            .jsonPath("$.items[0].diagnosticRun.profileId").doesNotExist()
            .jsonPath("$.items[1].entryType").isEqualTo("PROFILE")
            .jsonPath("$.items[1].profileExecution.profileVersion").isEqualTo(3);
        verify(permissions).require(PUSH_QUALITY_PROFILE_READ);
        verifyNoMoreInteractions(permissions);
        verify(transactions).getReactiveTransaction(argThat(definition -> definition.isReadOnly()
            && definition.getIsolationLevel() == TransactionDefinition.ISOLATION_REPEATABLE_READ));
        verify(profiles).list(argThat(query -> query.limit() == 26));
        verifyNoMoreInteractions(profiles);
    }

    @Test
    void cursorContinuesAcrossTypesAndRejectsDifferentProjectCodeOrFilters() {
        when(profiles.list(any())).thenReturn(Flux.just(profile()));
        when(diagnostics.list(any())).thenReturn(Flux.just(diagnostic(PROJECT, VERSION, TEST, "FAILED")));
        var page = client.get().uri(PATH + "?limit=1").exchange().expectStatus().isOk().expectBody(Page.class).returnResult().getResponseBody();
        assertThat(page.nextCursor()).isNotBlank();
        assertThat(page.items().getFirst().runId()).isEqualTo(TEST);
        when(diagnostics.list(any())).thenReturn(Flux.empty());
        client.get().uri(PATH + "?limit=1&cursor=" + page.nextCursor()).exchange().expectStatus().isOk()
            .expectBody().jsonPath("$.items[0].runId").isEqualTo(RUN.toString()).jsonPath("$.nextCursor").isEmpty();
        verify(profiles).list(argThat(query -> TEST.equals(query.cursorRunId()) && TIME.equals(query.cursorStartedAt())));
        clearInvocations(profiles, diagnostics);
        for (String suffix : List.of("&type=PROFILE", "&version=2", "&evaluatorVersionId=" + VERSION,
            "&status=FAILED", "&profileId=" + PROFILE, "&runId=" + RUN, "&from=2026-09-01T00:00:00Z", "&to=2026-10-01T00:00:00Z")) {
            client.get().uri(PATH + "?cursor=" + page.nextCursor() + suffix).exchange().expectStatus().isBadRequest();
        }
        client.get().uri(PATH.replace(PROJECT.toString(), UUID.randomUUID().toString()) + "?cursor=" + page.nextCursor())
            .exchange().expectStatus().isBadRequest();
        client.get().uri(PATH.replace(CODE, "OTHER_CHECK") + "?cursor=" + page.nextCursor()).exchange().expectStatus().isBadRequest();
        verifyNoInteractions(profiles, diagnostics);
    }

    @Test
    void exactVersionAndProfileFiltersAreAppliedToTheRightSources() {
        client.get().uri(PATH + "?type=EVALUATOR_TEST&evaluatorVersionId=" + VERSION + "&version=7&status=PREPARING")
            .exchange().expectStatus().isOk();
        verifyNoInteractions(profiles);
        verify(diagnostics).list(argThat(query -> VERSION.equals(query.versionId()) && query.version() == 7 && query.status().equals("PREPARING")));
        clearInvocations(diagnostics);
        client.get().uri(PATH + "?profileId=" + PROFILE + "&evaluatorVersionId=" + VERSION).exchange().expectStatus().isOk();
        verify(profiles).list(argThat(query -> VERSION.equals(query.evaluatorVersionId()) && PROFILE.equals(query.profileId())));
        verifyNoInteractions(diagnostics);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PREPARING", "RUNNING", "CANCEL_REQUESTED", "PARTIAL", "FAILED", "COMPLETED", "CANCELLED"})
    void diagnosticStatusesAreNeverRenamed(String status) {
        when(diagnostics.list(any())).thenReturn(Flux.just(diagnostic(PROJECT, VERSION, TEST, status)));
        client.get().uri(PATH + "?type=EVALUATOR_TEST&status=" + status).exchange().expectStatus().isOk()
            .expectBody().jsonPath("$.items[0].status").isEqualTo(status).jsonPath("$.items[0].diagnosticRun.status").isEqualTo(status);
        verifyNoInteractions(profiles);
    }

    @ParameterizedTest
    @ValueSource(strings = {"limit=0", "limit=101", "version=0", "type=UNKNOWN", "status=READY",
        "cursor=bad", "type=EVALUATOR_TEST&profileId=30000000-0000-0000-0000-000000000001",
        "from=2026-09-07T00:00:00Z&to=2026-09-07T00:00:00Z", "from=2026-09-08T00:00:00Z&to=2026-09-07T00:00:00Z"})
    void invalidQueriesDoNotReadEitherSource(String query) {
        client.get().uri(PATH + "?" + query).exchange().expectStatus().isBadRequest();
        verifyNoInteractions(profiles, diagnostics);
    }

    @Test
    void accessChecksPrecedeBothDataSourcesAndTransaction() {
        when(permissions.require(PUSH_QUALITY_PROFILE_READ)).thenReturn(Mono.error(new AccessDeniedException("denied")));
        client.get().uri(PATH).exchange().expectStatus().isForbidden();
        verifyNoInteractions(profiles, diagnostics, transactions);
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.error(new PushQualityFailure(
            PushQualityFailure.FailureKind.NOT_FOUND, "PROJECT_NOT_FOUND")));
        client.get().uri(PATH).exchange().expectStatus().isNotFound();
        verifyNoInteractions(profiles, diagnostics, transactions);
    }

    @Test
    void rejectsMismatchedProjectVersionAndDuplicateRowsInsteadOfLeakingOrSilentlyDroppingThem() {
        when(diagnostics.list(any())).thenReturn(Flux.just(diagnostic(UUID.randomUUID(), VERSION, TEST, "FAILED")));
        client.get().uri(PATH).exchange().expectStatus().isEqualTo(409);
        when(diagnostics.list(any())).thenReturn(Flux.just(diagnostic(PROJECT, UUID.randomUUID(), TEST, "FAILED")));
        client.get().uri(PATH + "?evaluatorVersionId=" + VERSION).exchange().expectStatus().isEqualTo(409);
        var row = diagnostic(PROJECT, VERSION, TEST, "FAILED");
        when(diagnostics.list(any())).thenReturn(Flux.just(row, row));
        client.get().uri(PATH).exchange().expectStatus().isEqualTo(409);
    }

    @Test
    void generatedSchemaExactlyMatchesPublicRecordFieldsAndKeepsProfileV1Required() throws Exception {
        var json = JsonMapper.builder().build().readTree(Files.readString(Path.of("src/main/resources/openapi/push-quality-audit.json")));
        var schemas = json.path("components").path("schemas");
        var shapes = java.util.Map.of("PushEvaluatorHistoryPageV1", Page.class, "PushEvaluatorHistoryEntryV1", Entry.class,
            "PushEvaluatorDiagnosticHistorySummaryV1", DiagnosticSummary.class);
        shapes.forEach((name, type) -> {
            var fields = Arrays.stream(type.getRecordComponents()).map(java.lang.reflect.RecordComponent::getName).toList();
            var schema = schemas.path(name);
            assertThat(schema.path("additionalProperties").asBoolean(true)).isFalse();
            assertThat(schema.path("properties").propertyStream().map(java.util.Map.Entry::getKey).toList()).containsExactlyInAnyOrderElementsOf(fields);
            assertThat(schema.path("required").valueStream().map(value -> value.asText()).toList()).containsExactlyInAnyOrderElementsOf(fields);
        });
        assertThat(schemas.path("PushEvaluatorExecutionSummaryV1").path("required").toString()).contains("profileId", "profileName", "profileVersion");
        var operation = json.path("paths").path("/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/history").path("get");
        assertThat(operation.path("operationId").asText()).isEqualTo("listPushEvaluatorHistory");
        assertThat(operation.path("responses").path("200").path("headers").has("Cache-Control")).isTrue();
    }

    private static ExecutionSummary profile() {
        return new ExecutionSummary(PROJECT, CODE, VERSION, 7, RUN, PROFILE, null, "Profile", 3, "STYLE", List.of("LLM"),
            "COMPLETED", "AVAILABLE", OutcomeState.NO_VIOLATIONS, "PASS", 1, 1, 0, 1, 12, 3, 30, null, false, TIME, TIME.plusSeconds(1), "/runs/" + RUN);
    }

    private static DiagnosticSummary diagnostic(UUID project, UUID version, UUID run, String status) {
        boolean active = List.of("PREPARING", "RUNNING", "CANCEL_REQUESTED").contains(status);
        return new DiagnosticSummary(project, CODE, version, 7, run, PROFILE, VERSION, "CALIBRATION", status, "UNKNOWN", null, 1,
            1, active ? 1 : 0, 0, 0, active ? 0 : 1, 0, TIME, null, active ? null : TIME.plusSeconds(1));
    }
}
