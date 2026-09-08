package com.svedentsov.qa.pushquality.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorExecutionHistoryPort;
import com.svedentsov.qa.pushquality.application.PushEvaluatorExecutionHistoryService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorAttemptResultContracts.AttemptResultValues;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorAttemptResultContracts.ExecutionAttemptResult;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionAttemptSubject;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionSummary;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.OutcomeState;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_LLM_TRACE_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_PROFILE_READ;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PushEvaluatorExecutionHistoryControllerTest {

    private static final UUID PROJECT = UUID.randomUUID();
    private static final UUID RUN = UUID.randomUUID();
    private static final UUID VERSION = UUID.randomUUID();
    private static final String CODE = "CUSTOM_CHECK";
    private static final String PATH = "/api/v1/projects/{projectId}/push-evaluators/{code}/executions/{runId}";
    private PushProjectScopeAuthorizer authorizer;
    private PushPermissionPort permissions;
    private PushEvaluatorExecutionHistoryPort history;
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        authorizer = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PushPermissionPort.class);
        history = mock(PushEvaluatorExecutionHistoryPort.class);
        when(authorizer.requireProjectAccess(PROJECT)).thenReturn(Mono.just(mock(PushActor.class)));
        when(permissions.require(PUSH_QUALITY_PROFILE_READ)).thenReturn(Mono.empty());
        when(permissions.require(PUSH_QUALITY_LLM_TRACE_READ))
            .thenReturn(Mono.error(new AccessDeniedException("trace denied")));
        client = WebTestClient.bindToController(new PushEvaluatorExecutionHistoryController(
            new PushEvaluatorExecutionHistoryService(authorizer, permissions, history)
        )).webFilter(new PushQualityFailureApiMapper()).build();
    }

    @Test
    void profileReaderGetsResultsWhileTraceRouteRemainsForbidden() {
        Instant started = Instant.parse("2026-09-06T00:00:00Z");
        when(history.find(PROJECT, CODE, RUN)).thenReturn(Mono.just(new ExecutionSummary(
            PROJECT, CODE, VERSION, 1, RUN, UUID.randomUUID(), null,
            "Profile", 1, "QUALITY", List.of("DETERMINISTIC"), "COMPLETED",
            "AVAILABLE", OutcomeState.NO_VIOLATIONS, "PASS", 1, 1, 0, 0,
            0, 0, 0, null, false, started, started.plusSeconds(1), "/runs/" + RUN
        )));
        ObjectMapper json = new ObjectMapper();
        when(history.findRows(PROJECT, CODE, RUN)).thenReturn(Flux.just(new ExecutionRow(
            UUID.randomUUID(), 1, "AVAILABLE", json.createObjectNode().put("title", "raw input"),
            json.createObjectNode().put("evaluatorCode", CODE).put("status", "COMPLETED")
                .put("score", 100).put("protectedOracle", "must not disclose"), List.of()
        )));
        when(history.findAttemptLineage(PROJECT, RUN, VERSION)).thenReturn(Flux.empty());

        client.get().uri(PATH + "/results", PROJECT, CODE, RUN).exchange()
            .expectStatus().isOk()
            .expectHeader().valueEquals(HttpHeaders.CACHE_CONTROL, "no-store")
            .expectBody()
            .jsonPath("$.execution.evaluatorVersionId").isEqualTo(VERSION.toString())
            .jsonPath("$.rows[0].result.score").isEqualTo(100)
            .jsonPath("$.rows[0].result.protectedOracle").doesNotExist()
            .jsonPath("$.rows[0].inputValues").doesNotExist()
            .jsonPath("$.execution.usageAttribution").doesNotExist()
            .jsonPath("$.llmExchanges").doesNotExist()
            .jsonPath("$.attemptLineage").isEmpty();
        verify(permissions, never()).require(PUSH_QUALITY_LLM_TRACE_READ);

        client.get().uri(PATH, PROJECT, CODE, RUN).exchange().expectStatus().isForbidden();
        verify(history, never()).findLlmExchanges(any(), any(), any());
    }

    @Test
    void exactMembershipIsReadableWithoutTracePermissionAndCannotSwapEvaluatorIdentity() {
        Instant started = Instant.parse("2026-09-07T00:00:00Z");
        var execution = new ExecutionSummary(PROJECT, CODE, VERSION, 1, RUN, UUID.randomUUID(), null,
            "Profile", 1, "QUALITY", List.of("LLM"), "COMPLETED", "EXPIRED", OutcomeState.NO_VIOLATIONS, "PASS", 1, 1, 0, 1,
            10, 5, 100, null, false, started, started.plusSeconds(1), "/runs/" + RUN);
        when(history.find(PROJECT, CODE, RUN)).thenReturn(Mono.just(execution));
        when(history.findRows(PROJECT, CODE, RUN)).thenReturn(Flux.empty());
        UUID row = UUID.randomUUID(), evaluation = UUID.randomUUID(), attempt = UUID.randomUUID(), result = UUID.randomUUID();
        var subject = new com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionAttemptSubject(
            evaluation, row, 7, CODE, VERSION, "item-7", "EXPIRED");
        var lineage = new com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionAttemptLineage(
            attempt, "COMPLETED", "CONFIGURABLE_EVALUATOR_EXECUTE", started, started.plusSeconds(1),
            List.of(new com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionAttemptMember(VERSION)),
            "RESULTS_RECORDED", null, List.of(subject), result);
        when(history.findAttemptLineage(PROJECT, RUN, VERSION)).thenReturn(Flux.just(lineage));
        client.get().uri(PATH + "/results", PROJECT, CODE, RUN).exchange().expectStatus().isOk()
            .expectHeader().valueEquals(HttpHeaders.CACHE_CONTROL, "no-store").expectBody()
            .jsonPath("$.attemptLineage[0].stageResultId").isEqualTo(result.toString())
            .jsonPath("$.attemptLineage[0].subjects[0].rowId").isEqualTo(row.toString())
            .jsonPath("$.attemptLineage[0].subjects[0].itemRef").isEqualTo("item-7")
            .jsonPath("$.attemptLineage[0].subjects[0].sourceState").isEqualTo("EXPIRED")
            .jsonPath("$.attemptLineage[0].subjects[0].contentHash").doesNotExist()
            .jsonPath("$.llmExchanges").doesNotExist();
        verify(permissions, never()).require(PUSH_QUALITY_LLM_TRACE_READ);
        verify(history, never()).findLlmExchanges(any(), any(), any());
        var foreign = new com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionAttemptSubject(
            evaluation, row, 7, "OTHER_CHECK", VERSION, "item-7", "EXPIRED");
        when(history.findAttemptLineage(PROJECT, RUN, VERSION)).thenReturn(Flux.just(
            new com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionAttemptLineage(
                attempt, "COMPLETED", "CONFIGURABLE_EVALUATOR_EXECUTE", started, started.plusSeconds(1), lineage.members(),
                "RESULTS_RECORDED", null, List.of(foreign), result)));
        client.get().uri(PATH + "/results", PROJECT, CODE, RUN).exchange().expectStatus().isNotFound();
    }

    @Test
    void exactAttemptResultIsLazyReaderOnlyAndRejectsForeignMembers() {
        Instant started = Instant.parse("2026-09-07T00:00:00Z");
        when(history.find(PROJECT, CODE, RUN)).thenReturn(Mono.just(new ExecutionSummary(PROJECT, CODE, VERSION, 1, RUN,
            UUID.randomUUID(), null, "Profile", 1, "QUALITY", List.of("LLM"), "COMPLETED", "EXPIRED", OutcomeState.NO_VIOLATIONS,
            "PASS", 1, 1, 0, 1, 10, 5, 100, null, false, started, started.plusSeconds(1), "/runs/" + RUN)));
        UUID attempt = UUID.randomUUID(), result = UUID.randomUUID();
        var subject = new ExecutionAttemptSubject(UUID.randomUUID(), UUID.randomUUID(), 2, CODE, VERSION, "row:2", "EXPIRED");
        var values = new AttemptResultValues("configurable-evaluator-score-v2", java.math.BigDecimal.ZERO, "Saved reason", null, null, null, null, List.of());
        var response = new ExecutionAttemptResult(com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.CONTRACT_VERSION,
            PROJECT, CODE, VERSION, RUN, attempt, "COMPLETED", subject, result, "AVAILABLE", null, values);
        when(history.findAttemptResult(PROJECT, CODE, RUN, VERSION, attempt, "row:2")).thenReturn(Mono.just(response));
        String path = PATH + "/attempts/{attemptId}/members/{memberId}/result";
        client.get().uri(path, PROJECT, CODE, RUN, attempt, "row:2").exchange().expectStatus().isOk()
            .expectHeader().valueEquals(HttpHeaders.CACHE_CONTROL, "no-store").expectBody()
            .jsonPath("$.values.rawScore").isEqualTo(0).jsonPath("$.values.reason").isEqualTo("Saved reason")
            .jsonPath("$.subject.itemRef").isEqualTo("row:2").jsonPath("$.subject.sourceState").isEqualTo("EXPIRED")
            .jsonPath("$.subject.contentHash").doesNotExist().jsonPath("$.llmExchanges").doesNotExist()
            .jsonPath("$.values.applicability").doesNotExist().jsonPath("$.values.providerPayload").doesNotExist();
        verify(permissions, never()).require(PUSH_QUALITY_LLM_TRACE_READ);
        verify(history, never()).findRows(any(), any(), any());
        verify(history, never()).findLlmExchanges(any(), any(), any());
        // An adapter returning a different member cannot turn an unknown URL into a successful fallback.
        when(history.findAttemptResult(PROJECT, CODE, RUN, VERSION, attempt, "other")).thenReturn(Mono.just(response));
        client.get().uri(path, PROJECT, CODE, RUN, attempt, "other").exchange().expectStatus().isNotFound();
        when(history.findAttemptResult(PROJECT, CODE, RUN, VERSION, attempt, "missing")).thenReturn(Mono.empty());
        client.get().uri(path, PROJECT, CODE, RUN, attempt, "missing").exchange().expectStatus().isNotFound();
    }

    @Test
    void attemptValuesRequireProjectAndReadPermissionBeforeAnyRead() {
        String path = PATH + "/attempts/{attemptId}/members/{memberId}/result";
        when(permissions.require(PUSH_QUALITY_PROFILE_READ)).thenReturn(Mono.error(new AccessDeniedException("read denied")));
        client.get().uri(path, PROJECT, CODE, RUN, UUID.randomUUID(), "row:2").exchange().expectStatus().isForbidden();
        verifyNoInteractions(history);
        UUID otherProject = UUID.randomUUID();
        when(authorizer.requireProjectAccess(otherProject)).thenReturn(Mono.error(new PushQualityFailure(
            PushQualityFailure.FailureKind.NOT_FOUND, "PROJECT_NOT_FOUND")));
        client.get().uri(path, otherProject, CODE, RUN, UUID.randomUUID(), "row:2").exchange().expectStatus().isNotFound();
        verifyNoInteractions(history);
    }

    @Test
    void resultRouteRejectsMissingReadPermissionBeforeReadingData() {
        when(permissions.require(PUSH_QUALITY_PROFILE_READ))
            .thenReturn(Mono.error(new AccessDeniedException("read denied")));
        client.get().uri(PATH + "/results", PROJECT, CODE, RUN)
            .exchange().expectStatus().isForbidden();
        verifyNoInteractions(history);
    }

    @Test
    void resultRouteRejectsForeignProjectAndUnknownRun() {
        UUID otherProject = UUID.randomUUID();
        when(authorizer.requireProjectAccess(otherProject)).thenReturn(Mono.error(
            new PushQualityFailure(PushQualityFailure.FailureKind.NOT_FOUND, "PROJECT_NOT_FOUND")
        ));
        client.get().uri(PATH + "/results", otherProject, CODE, RUN)
            .exchange().expectStatus().isNotFound();
        verifyNoInteractions(history);
        when(history.find(PROJECT, CODE, RUN)).thenReturn(Mono.empty());
        client.get().uri(PATH + "/results", PROJECT, CODE, RUN)
            .exchange().expectStatus().isNotFound();
        verify(history, never()).findRows(any(), any(), any());
    }
}
