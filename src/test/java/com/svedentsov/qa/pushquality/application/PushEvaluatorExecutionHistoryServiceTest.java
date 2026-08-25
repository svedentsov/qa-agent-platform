package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application
        .PushEvaluatorExecutionHistoryPort.ExecutionQuery;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts
        .ExecutionFinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts
        .ExecutionRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts
        .ExecutionSummary;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts
        .LlmExchange;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts
        .OutcomeState;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_PROFILE_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_LLM_TRACE_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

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
    private PermissionDecisionService permissions;
    private PushEvaluatorExecutionHistoryService service;

    @BeforeEach
    void setUp() {
        PushProjectScopeAuthorizer authorizer = mock(
                PushProjectScopeAuthorizer.class
        );
        permissions = mock(
                PermissionDecisionService.class
        );
        history = mock(PushEvaluatorExecutionHistoryPort.class);
        when(authorizer.requireProjectAccess(PROJECT_ID)).thenReturn(
                Mono.just(RequestIdentity.authenticated(
                        "user@example.test",
                        "user-id",
                        List.of(),
                        List.of(PUSH_QUALITY_PROFILE_READ),
                        List.of(PROJECT_ID.toString()),
                        List.of()
                ))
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
