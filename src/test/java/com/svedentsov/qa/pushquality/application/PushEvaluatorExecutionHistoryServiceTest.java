package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application
    .PushEvaluatorExecutionHistoryPort.ExecutionQuery;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.*;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_LLM_TRACE_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_PROFILE_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PushEvaluatorExecutionHistoryServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "10000000-0000-0000-0000-000000000301"
    );
    private static final String CODE = "TOV_FRIENDLY_TONE";
    private static final UUID RUN_FIRST = UUID.fromString(
        "20000000-0000-0000-0000-000000000301"
    );
    private static final UUID RUN_SECOND = UUID.fromString(
        "20000000-0000-0000-0000-000000000302"
    );

    private PushEvaluatorExecutionHistoryPort history;
    private PushPermissionPort permissions;
    private PushEvaluatorExecutionHistoryService service;
    private PushProjectScopeAuthorizer authorizer;

    @BeforeEach
    void setUp() {
        authorizer = mock(
            PushProjectScopeAuthorizer.class
        );
        permissions = mock(
            PushPermissionPort.class
        );
        history = mock(PushEvaluatorExecutionHistoryPort.class);
        when(authorizer.requireProjectAccess(PROJECT_ID)).thenReturn(
            Mono.just(new com.svedentsov.qa.pushquality.application.port.identity.PushActor("user-id", java.util.Optional.ofNullable("user@example.test"), com.svedentsov.qa.pushquality.application.port.identity.PushActor.TrustLevel.AUTHENTICATED))
        );
        when(permissions.require(PUSH_QUALITY_PROFILE_READ))
            .thenReturn(Mono.empty());
        when(permissions.require(PUSH_QUALITY_LLM_TRACE_READ))
            .thenReturn(Mono.empty());
        service = new PushEvaluatorExecutionHistoryService(
            authorizer,
            permissions,
            history
        );
    }

    @Test
    void returnsOpaqueCursorOverExactRunAndEvaluatorVersion() {
        when(history.list(any())).thenReturn(Flux.just(
            execution(RUN_FIRST, Instant.parse("2026-08-05T12:00:00Z")),
            execution(RUN_SECOND, Instant.parse("2026-08-05T11:00:00Z"))
        ));

        var page = service.list(
            PROJECT_ID,
            CODE,
            2,
            "COMPLETED",
            null,
            null,
            null,
            null,
            null,
            1
        ).block();

        assertThat(page).isNotNull();
        assertThat(page.items()).singleElement().satisfies(item -> {
            assertThat(item.runId()).isEqualTo(RUN_FIRST);
            assertThat(item.evaluatorVersion()).isEqualTo(2);
        });
        assertThat(page.nextCursor()).isNotBlank();
        ArgumentCaptor<ExecutionQuery> query = ArgumentCaptor.forClass(
            ExecutionQuery.class
        );
        verify(history).list(query.capture());
        assertThat(query.getValue().evaluatorVersion()).isEqualTo(2);
        assertThat(query.getValue().status()).isEqualTo("COMPLETED");
        assertThat(query.getValue().limit()).isEqualTo(2);
    }

    @Test
    void rejectsMalformedCursorBeforeReadingProjection() {
        assertThatThrownBy(() -> service.list(
            PROJECT_ID,
            CODE,
            null,
            null,
            null,
            null,
            null,
            null,
            "not-a-cursor",
            25
        ).block()).isInstanceOf(PushQualityFailure.class)
            .hasMessage("PUSH_EVALUATOR_EXECUTION_CURSOR_INVALID");
    }

    @Test
    void detailIsSafeImmutableProjection() {
        ExecutionSummary execution = execution(
            RUN_FIRST,
            Instant.parse("2026-08-05T12:00:00Z")
        );
        when(history.find(PROJECT_ID, CODE, RUN_FIRST))
            .thenReturn(Mono.just(execution));
        ObjectMapper json = new ObjectMapper();
        when(history.findRows(PROJECT_ID, CODE, RUN_FIRST))
            .thenReturn(Flux.just(new ExecutionRow(
                UUID.fromString(
                    "70000000-0000-0000-0000-000000000301"
                ),
                1,
                "AVAILABLE",
                json.createObjectNode()
                    .put("titleCodePoints", 18)
                    .put("descriptionCodePoints", 36),
                json.createObjectNode()
                    .put("status", "COMPLETED")
                    .put("score", 100),
                List.of(new ExecutionFinding(
                    UUID.fromString(
                        "80000000-0000-0000-0000-000000000301"
                    ),
                    "LOW",
                    "NOT_REQUIRED",
                    json.createObjectNode().put("field", "title"),
                    json.createObjectNode().put(
                        "safeSummaryCode",
                        "COMPLIANT"
                    )
                ))
            )));
        when(history.findLlmExchanges(PROJECT_ID, CODE, RUN_FIRST))
            .thenReturn(Flux.just(new LlmExchange(
                UUID.fromString(
                    "90000000-0000-0000-0000-000000000301"
                ),
                "COMPLETED",
                "CONFIGURABLE_EVALUATOR_EXECUTE",
                "gpt-oss:20b",
                "stored-v2",
                "exact visible request",
                "{\"outcome\":\"COMPLIANT\"}",
                null,
                12,
                4,
                150,
                Instant.parse("2026-08-05T12:00:00Z"),
                Instant.parse("2026-08-05T12:00:00.150Z")
            )));

        var detail = service.detail(PROJECT_ID, CODE, RUN_FIRST).block();

        assertThat(detail).isNotNull();
        assertThat(detail.immutableSourceProjection()).isTrue();
        assertThat(detail.rawPushIncluded()).isFalse();
        assertThat(detail.providerPayloadIncluded()).isFalse();
        assertThat(detail.chainOfThoughtIncluded()).isFalse();
        assertThat(detail.llmExchanges()).singleElement().satisfies(
            exchange -> {
                assertThat(exchange.llmRequestText())
                    .isEqualTo("exact visible request");
                assertThat(exchange.llmResponseText())
                    .isEqualTo("{\"outcome\":\"COMPLIANT\"}");
            }
        );
        assertThat(detail.rows()).singleElement().satisfies(row -> {
            assertThat(row.inputValues().get("titleCodePoints").asInt())
                .isEqualTo(18);
            assertThat(row.result().get("score").asInt()).isEqualTo(100);
            assertThat(row.findings()).hasSize(1);
        });
    }

    @Test
    void detailCannotReadRowsOrLlmExchangeWithoutDedicatedTracePermission() {
        when(permissions.require(PUSH_QUALITY_LLM_TRACE_READ)).thenReturn(
            Mono.error(new AccessDeniedException(
                "LLM trace permission required"
            ))
        );

        assertThatThrownBy(() -> service.detail(
            PROJECT_ID, CODE, RUN_FIRST
        ).block()).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(history);
    }

    @Test
    void resultReaderSeesNormalizedOutcomeButNoTraceOracleOrRawFindingFields() throws Exception {
        when(permissions.require(PUSH_QUALITY_LLM_TRACE_READ))
            .thenReturn(Mono.error(new AccessDeniedException("trace denied")));
        var execution = execution(RUN_FIRST, Instant.parse("2026-08-05T12:00:00Z"));
        when(history.find(PROJECT_ID, CODE, RUN_FIRST)).thenReturn(Mono.just(execution));
        ObjectMapper json = new ObjectMapper().findAndRegisterModules();
        when(history.findRows(PROJECT_ID, CODE, RUN_FIRST)).thenReturn(Flux.just(
            new ExecutionRow(UUID.randomUUID(), 1, "AVAILABLE",
                json.readTree("{\"title\":\"hidden raw input\",\"protectedOracle\":true}"),
                json.readTree("""
                    {"evaluatorCode":"TOV_FRIENDLY_TONE","status":"COMPLETED",
                     "rawScore":0.75,"reason":"Observed rule violation",
                     "evidence":[{"field":"title","quote":"Visible excerpt",
                       "protectedOracle":"hidden expected score","providerPayload":{"secret":true}}],
                     "llmRequestText":"secret request","llmResponseText":"secret response",
                     "provider":"secret provider","chainOfThought":"secret reasoning",
                     "protectedOracle":{"expectedScore":1}}
                    """),
                List.of(new ExecutionFinding(UUID.randomUUID(), "LOW", "NOT_REQUIRED",
                    json.readTree("{\"protectedOracle\":\"hidden evidence\"}"),
                    json.readTree("{\"providerPayload\":\"hidden details\"}")))
            )
        ));
        when(history.findAttemptLineage(PROJECT_ID, RUN_FIRST, execution.evaluatorVersionId()))
            .thenReturn(Flux.empty());

        var result = service.results(PROJECT_ID, CODE, RUN_FIRST).block();

        assertThat(result).isNotNull();
        assertThat(result.execution().runStatus()).isEqualTo("COMPLETED");
        assertThat(result.rows()).singleElement().satisfies(row -> {
            assertThat(row.result().path("rawScore").decimalValue()).isEqualByComparingTo("0.75");
            assertThat(row.result().path("reason").asText()).isEqualTo("Observed rule violation");
            assertThat(row.result().path("evidence").get(0).path("quote").asText())
                .isEqualTo("Visible excerpt");
            assertThat(row.findings()).singleElement().satisfies(finding ->
                assertThat(finding.severity()).isEqualTo("LOW"));
        });
        assertThat(json.writeValueAsString(result))
            .doesNotContain("llmRequest", "llmResponse", "provider", "chainOfThought",
                "protectedOracle", "hidden", "secret", "inputValues", "llmExchanges");
        verify(permissions, never()).require(PUSH_QUALITY_LLM_TRACE_READ);
        verify(history, never()).findLlmExchanges(any(), any(), any());
    }

    @Test
    void resultReaderReceivesOnlyServerReservedEvaluatorMembership() {
        var execution = execution(RUN_FIRST, Instant.parse("2026-08-05T12:00:00Z"));
        when(history.find(PROJECT_ID, CODE, RUN_FIRST)).thenReturn(Mono.just(execution));
        when(history.findRows(PROJECT_ID, CODE, RUN_FIRST)).thenReturn(Flux.empty());
        UUID physicalAttemptId = UUID.randomUUID();
        UUID secondEvaluatorVersion = UUID.randomUUID();
        when(history.findAttemptLineage(PROJECT_ID, RUN_FIRST, execution.evaluatorVersionId()))
            .thenReturn(Flux.just(new com.svedentsov.qa.pushquality.domain
                .PushEvaluatorExecutionContracts.ExecutionAttemptLineage(
                physicalAttemptId, "COMPLETED", "CONFIGURABLE_EVALUATOR_EXECUTE",
                execution.startedAt(), execution.completedAt(),
                List.of(
                    new com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts
                        .ExecutionAttemptMember(execution.evaluatorVersionId()),
                    new com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts
                        .ExecutionAttemptMember(secondEvaluatorVersion)
                ), "UNAVAILABLE", "ROW_RESULT_MEMBERS_NOT_PERSISTED"
            )));

        var result = service.results(PROJECT_ID, CODE, RUN_FIRST).block();

        assertThat(result.attemptLineage()).singleElement().satisfies(attempt -> {
            assertThat(attempt.attemptId()).isEqualTo(physicalAttemptId);
            assertThat(attempt.members()).extracting(member -> member.evaluatorVersionId())
                .containsExactly(execution.evaluatorVersionId(), secondEvaluatorVersion);
            assertThat(attempt.rowResultLineageStatus()).isEqualTo("UNAVAILABLE");
        });
    }

    @Test
    void resultReadRequiresProjectMembershipAndProfileReadBeforeDataAccess() {
        when(permissions.require(PUSH_QUALITY_PROFILE_READ))
            .thenReturn(Mono.error(new AccessDeniedException("read denied")));
        assertThatThrownBy(() -> service.results(PROJECT_ID, CODE, RUN_FIRST).block())
            .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(history);

        UUID otherProject = UUID.randomUUID();
        when(authorizer.requireProjectAccess(otherProject)).thenReturn(Mono.error(
            new PushQualityFailure(PushQualityFailure.FailureKind.NOT_FOUND, "PROJECT_NOT_FOUND")
        ));
        assertThatThrownBy(() -> service.results(otherProject, CODE, RUN_FIRST).block())
            .hasMessage("PROJECT_NOT_FOUND");
        verifyNoInteractions(history);
    }

    @Test
    void resultReadRejectsMissingOrMismatchedRunBeforeReadingRows() {
        when(history.find(PROJECT_ID, CODE, RUN_FIRST)).thenReturn(Mono.empty());
        assertThatThrownBy(() -> service.results(PROJECT_ID, CODE, RUN_FIRST).block())
            .hasMessage("PUSH_EVALUATOR_EXECUTION_NOT_FOUND");
        when(history.find(PROJECT_ID, CODE, RUN_FIRST)).thenReturn(Mono.just(
            execution(RUN_SECOND, Instant.parse("2026-08-05T12:00:00Z"))
        ));
        assertThatThrownBy(() -> service.results(PROJECT_ID, CODE, RUN_FIRST).block())
            .hasMessage("PUSH_EVALUATOR_EXECUTION_NOT_FOUND");
        verify(history, never()).findRows(any(), any(), any());
        verify(history, never()).findAttemptLineage(any(), any(), any());
    }

    @Test
    void resultReadRejectsResultWithDifferentEvaluatorVersion() {
        var execution = execution(RUN_FIRST, Instant.parse("2026-08-05T12:00:00Z"));
        when(history.find(PROJECT_ID, CODE, RUN_FIRST)).thenReturn(Mono.just(execution));
        when(history.findRows(PROJECT_ID, CODE, RUN_FIRST)).thenReturn(Flux.just(
            new ExecutionRow(UUID.randomUUID(), 1, "AVAILABLE",
                new ObjectMapper().createObjectNode(),
                new ObjectMapper().createObjectNode()
                    .put("evaluatorVersionId", UUID.randomUUID().toString()), List.of())
        ));
        when(history.findAttemptLineage(PROJECT_ID, RUN_FIRST, execution.evaluatorVersionId()))
            .thenReturn(Flux.empty());

        assertThatThrownBy(() -> service.results(PROJECT_ID, CODE, RUN_FIRST).block())
            .hasMessage("PUSH_EVALUATOR_EXECUTION_NOT_FOUND");
    }

    @ParameterizedTest
    @CsvSource({"true,true", "true,false", "false,true", "false,false"})
    void exactAttemptResultAllowsEverySavedSubjectOfAnchoredSharedAttempt(boolean sameCode, boolean sameVersion) {
        var execution = execution(RUN_FIRST, Instant.parse("2026-08-05T12:00:00Z"));
        UUID attemptId = UUID.randomUUID();
        var subject = new com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionAttemptSubject(
            UUID.randomUUID(), UUID.randomUUID(), 1, sameCode ? CODE : "TOV_OTHER_EVALUATOR",
            sameVersion ? execution.evaluatorVersionId() : UUID.randomUUID(), "shared-member", "AVAILABLE");
        var result = new com.svedentsov.qa.pushquality.domain.PushEvaluatorAttemptResultContracts.ExecutionAttemptResult(
            com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.CONTRACT_VERSION,
            PROJECT_ID, CODE, execution.evaluatorVersionId(), RUN_FIRST, attemptId, "RUNNING", subject,
            null, "PENDING", "RESULT_PENDING", null);
        when(history.find(PROJECT_ID, CODE, RUN_FIRST)).thenReturn(Mono.just(execution));
        when(history.findAttemptResult(PROJECT_ID, CODE, RUN_FIRST, execution.evaluatorVersionId(), attemptId, "shared-member"))
            .thenReturn(Mono.just(result));
        assertThat(service.attemptResult(PROJECT_ID, CODE, RUN_FIRST, attemptId, "shared-member").block()).isEqualTo(result);
    }

    private static ExecutionSummary execution(UUID runId, Instant startedAt) {
        return new ExecutionSummary(
            PROJECT_ID,
            CODE,
            UUID.fromString("30000000-0000-0000-0000-000000000301"),
            2,
            runId,
            UUID.fromString("40000000-0000-0000-0000-000000000301"),
            UUID.fromString("50000000-0000-0000-0000-000000000301"),
            "Основной профиль",
            3,
            "ADDRESS_STYLE",
            List.of("SEMANTIC"),
            "COMPLETED",
            "AVAILABLE",
            OutcomeState.NO_VIOLATIONS,
            "PASS",
            10,
            10,
            0,
            1,
            120,
            42,
            450,
            UUID.fromString("60000000-0000-0000-0000-000000000301"),
            false,
            startedAt,
            startedAt.plusMillis(450),
            "/ai-agent-testing/push-quality/" + runId
        );
    }
}
