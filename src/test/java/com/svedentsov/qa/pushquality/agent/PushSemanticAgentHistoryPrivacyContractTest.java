package com.svedentsov.qa.pushquality.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.history.AgentExecutionHistory;
import com.svedentsov.qa.agent.history.AgentExecutionHistoryRepository;
import com.svedentsov.qa.agent.history.AgentExecutionHistoryService;
import com.svedentsov.qa.agent.orchestration.security
        .WorkflowSecurityContextKeys;
import com.svedentsov.qa.pushquality.application.PushEvidenceGroundingValidator;
import com.svedentsov.qa.pushquality.application.PushProfileRunPromptMaterialResolver;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchReadPort;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchService;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentExecutionService;
import com.svedentsov.qa.pushquality.application.PushSemanticCacheService;
import com.svedentsov.qa.pushquality.application.PushSemanticEvaluationFingerprintFactory;
import com.svedentsov.qa.pushquality.application.PushSemanticLlmExchangePort;
import com.svedentsov.qa.pushquality.application.PushSemanticOutputValidator;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderPort;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderRequestFactory;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderResponseGuard;
import com.svedentsov.qa.pushquality.application.PushSemanticStageResultPort;
import com.svedentsov.qa.pushquality.application.PushSemanticTaskOutputDecoder;
import com.svedentsov.qa.pushquality.application.SemanticBudgetLedgerPort;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushSemanticAgentHistoryPrivacyContractTest {

    private static final String RUN_ID =
            "10000000-0000-4000-8000-000000000001";
    private static final String PROJECT_ID =
            "20000000-0000-4000-8000-000000000002";
    private static final String BATCH_ID =
            "30000000-0000-4000-8000-000000000003";
    private static final String CONFIG_FINGERPRINT = "a".repeat(64);
    private static final UUID HISTORY_ID =
            UUID.fromString("40000000-0000-4000-8000-000000000004");
    private static final ObjectMapper JSON =
            JsonMapper.builder().findAndAddModules().build();

    private static final Set<String> REFERENCE_FIELDS = Set.of(
            "runId",
            "projectId",
            "semanticBatchId",
            "semanticTaskType",
            "evaluationSubjectType",
            "evaluationSubjectId",
            "evaluationProfileVersion",
            "configFingerprint",
            "semanticCachePolicy",
            "semanticAttemptNumber"
    );
    private static final Set<String> SERVER_ENVELOPE_FIELDS = Set.of(
            "mode",
            WorkflowSecurityContextKeys.REQUEST_IDENTITY,
            WorkflowSecurityContextKeys.AUTHORIZED_PROJECT_IDS,
            WorkflowSecurityContextKeys.AUTHORIZED_READ_SCOPES,
            WorkflowSecurityContextKeys.AUTHORIZED_WRITE_SCOPES
    );
    private static final List<String> FORBIDDEN_FIELD_FRAGMENTS = List.of(
            "\"csv\"",
            "\"title\"",
            "\"body\"",
            "\"description\"",
            "\"userId\"",
            "\"maskedUserId\"",
            "\"recipientId\"",
            "\"evidence\"",
            "\"excerpt\"",
            "\"pii\""
    );
    private static final List<String> FORBIDDEN_VALUES = List.of(
            "recipient-raw-001",
            "rec***001",
            "Секретный заголовок",
            "Приватное тело push",
            "victim@example.test",
            "+79991234567",
            "секретная улика",
            "recipient-raw-001,Секретный заголовок,Приватное тело push"
    );

    @Test
    void referenceOnlyContextAndGenericResultRemainPrivateInDurableHistory()
            throws Exception {
        PushMessageSemanticEvaluatorAgent agent =
                unavailableAgent();
        AgentContext context = new AgentContext(referenceOnlyPayload());

        assertThat(agent.canHandle(context)).isTrue();
        assertThat(context.payload().keySet())
                .containsExactlyInAnyOrderElementsOf(
                        java.util.stream.Stream.concat(
                                        REFERENCE_FIELDS.stream(),
                                        SERVER_ENVELOPE_FIELDS.stream()
                                )
                                .toList()
                );

        AgentResult result = agent.execute(context).block();
        assertThat(result).isNotNull();
        assertThat(result.details()).containsExactlyInAnyOrderEntriesOf(
                Map.of(
                        "failureCode",
                        "SEMANTIC_EXECUTION_REJECTED",
                        "retryable",
                        false,
                        "usageConfirmed",
                        false,
                        "inputTokens",
                        0,
                        "outputTokens",
                        0
                )
        );

        AgentExecutionHistoryRepository repository =
                mock(AgentExecutionHistoryRepository.class);
        AtomicReference<AgentExecutionHistory> stored =
                new AtomicReference<>();
        when(repository.save(any(AgentExecutionHistory.class)))
                .thenAnswer(invocation -> {
                    AgentExecutionHistory value =
                            invocation.getArgument(0);
                    if (value.getId() == null) {
                        value.setId(HISTORY_ID);
                    }
                    stored.set(value);
                    return Mono.just(value);
                });
        when(repository.findById(HISTORY_ID))
                .thenAnswer(ignored -> Mono.just(stored.get()));
        AgentExecutionHistoryService history =
                new AgentExecutionHistoryService(repository);

        AgentExecutionHistory started = history.startExecution(
                agent.getName(),
                context.payload(),
                "push-semantic",
                UUID.fromString(RUN_ID)
        ).block();
        assertThat(started).isNotNull();
        AgentExecutionHistory completed = history.completeExecution(
                started.getId(),
                result
        ).block();

        assertThat(completed).isNotNull();
        assertThat(completed.getInputPayload())
                .containsExactlyInAnyOrderEntriesOf(context.payload());
        assertThat(completed.getOutputResult())
                .containsExactlyInAnyOrderEntriesOf(result.details());
        assertThat(completed.getSummary()).isEqualTo(result.summary());

        ArgumentCaptor<AgentExecutionHistory> persistence =
                ArgumentCaptor.forClass(AgentExecutionHistory.class);
        verify(repository, times(2)).save(persistence.capture());
        assertThat(persistence.getAllValues()).hasSize(2);
        assertPrivate(JSON.writeValueAsString(Map.of(
                "agentContext", context.payload(),
                "agentResult", Map.of(
                        "agentName", result.agentName(),
                        "status", result.status().name(),
                        "summary", result.summary(),
                        "details", result.details()
                ),
                "durableInput", completed.getInputPayload(),
                "durableOutput", completed.getOutputResult(),
                "durableSummary", completed.getSummary()
        )));
    }

    @Test
    void contentPiiRecipientAndEvidenceFieldsAreRejectedAndNotEchoed()
            throws Exception {
        PushMessageSemanticEvaluatorAgent agent =
                unavailableAgent();
        Map<String, String> attacks = new LinkedHashMap<>();
        attacks.put("csv", FORBIDDEN_VALUES.get(7));
        attacks.put("title", FORBIDDEN_VALUES.get(2));
        attacks.put("body", FORBIDDEN_VALUES.get(3));
        attacks.put("userId", FORBIDDEN_VALUES.get(0));
        attacks.put("maskedUserId", FORBIDDEN_VALUES.get(1));
        attacks.put("recipientId", FORBIDDEN_VALUES.get(4));
        attacks.put("pii", FORBIDDEN_VALUES.get(5));
        attacks.put("evidenceExcerpt", FORBIDDEN_VALUES.get(6));

        for (Map.Entry<String, String> attack : attacks.entrySet()) {
            Map<String, Object> injected =
                    new LinkedHashMap<>(referenceOnlyPayload());
            injected.put(attack.getKey(), attack.getValue());
            AgentContext context = new AgentContext(injected);

            assertThat(agent.canHandle(context))
                    .as("forbidden field %s", attack.getKey())
                    .isFalse();
            AgentResult result = agent.execute(context).block();
            assertThat(result).isNotNull();
            assertThat(result.details())
                    .containsEntry(
                            "failureCode",
                            "SEMANTIC_AGENT_CONTEXT_INVALID"
                    );
            assertPrivate(JSON.writeValueAsString(Map.of(
                    "agentName", result.agentName(),
                    "status", result.status().name(),
                    "summary", result.summary(),
                    "details", result.details()
            )));
        }
    }

    private static PushMessageSemanticEvaluatorAgent unavailableAgent() {
        PushSemanticBatchService batches = mock(PushSemanticBatchService.class);
        when(batches.loadBatchAccess(any(), any())).thenReturn(
                Mono.error(new IllegalStateException("test batch unavailable"))
        );
        return new PushMessageSemanticEvaluatorAgent(
                batches,
                mock(PushSemanticExecutionApprovalGuard.class),
                new PushSemanticAgentExecutionService(
                        batches,
                        mock(PushSemanticBatchReadPort.class),
                        mock(PushSemanticProviderRequestFactory.class),
                        mock(PushSemanticProviderPort.class),
                        mock(PushSemanticProviderResponseGuard.class),
                        mock(PushSemanticTaskOutputDecoder.class),
                        mock(PushSemanticOutputValidator.class),
                        mock(PushSemanticStageResultPort.class),
                        mock(PushSemanticCacheService.class),
                        mock(PushSemanticEvaluationFingerprintFactory.class),
                        mock(SemanticBudgetLedgerPort.class),
                        mock(PushProfileRunPromptMaterialResolver.class),
                        mock(PushSemanticLlmExchangePort.class),
                        new PushEvidenceGroundingValidator()
                )
        );
    }

    private static Map<String, Object> referenceOnlyPayload() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("runId", RUN_ID);
        payload.put("projectId", PROJECT_ID);
        payload.put("semanticBatchId", BATCH_ID);
        payload.put("semanticTaskType", "CLAIM_EXTRACT");
        payload.put("evaluationSubjectType", "BATCH_RUN");
        payload.put("evaluationSubjectId", RUN_ID);
        payload.put("evaluationProfileVersion", "push-content-v1");
        payload.put("configFingerprint", CONFIG_FINGERPRINT);
        payload.put("semanticCachePolicy", "ALLOW_REUSE");
        payload.put("semanticAttemptNumber", 1);
        payload.put("mode", "AGENT");
        payload.put(
                WorkflowSecurityContextKeys.REQUEST_IDENTITY,
                Map.of(
                        "workloadIdentity", "SERVER_FIXED",
                        "roles", List.of("ROLE_SYSTEM")
                )
        );
        payload.put(
                WorkflowSecurityContextKeys.AUTHORIZED_PROJECT_IDS,
                List.of(PROJECT_ID)
        );
        payload.put(
                WorkflowSecurityContextKeys.AUTHORIZED_READ_SCOPES,
                List.of(
                        PushMessageSemanticEvaluatorAgent.BATCH_READ_SCOPE
                )
        );
        payload.put(
                WorkflowSecurityContextKeys.AUTHORIZED_WRITE_SCOPES,
                List.of(
                        PushMessageSemanticEvaluatorAgent.STAGE_WRITE_SCOPE
                )
        );
        return payload;
    }

    private static void assertPrivate(String serialized) {
        assertThat(serialized)
                .doesNotContain(FORBIDDEN_FIELD_FRAGMENTS.toArray(String[]::new))
                .doesNotContain(FORBIDDEN_VALUES.toArray(String[]::new));
    }
}
