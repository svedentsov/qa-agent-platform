package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.orchestration.execution
    .StepIdempotencyGuard;
import com.svedentsov.qa.agent.orchestration.security
    .WorkflowSecurityContextKeys;
import com.svedentsov.qa.pushquality.agent
    .PushMessageSemanticEvaluatorAgent;
import com.svedentsov.qa.pushquality.agent
    .PushSemanticAgentResultAdapter;
import com.svedentsov.qa.pushquality.agent
    .PushSemanticExecutionApprovalGuard;
import com.svedentsov.qa.pushquality.agent
    .SecuredPushSemanticAgentInvoker;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker
    .Command;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker
    .Result;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
    .EvaluationSubjectType;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
    .ExpectedReference;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
    .SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
    .SemanticTaskType;
import com.svedentsov.qa.pushquality.integration.platform.identity.PlatformPushExecutionIdentityAdapter;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.lang.reflect.Modifier;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class PushSemanticExecutionApprovalGuardTest {

    private static final UUID PROJECT_ID = id("10000000", 1);
    private static final UUID RUN_ID = id("20000000", 1);
    private static final UUID BATCH_ID = id("30000000", 1);
    private static final UUID ARTIFACT_ID = id("40000000", 1);
    private static final UUID APPROVAL_ID = id("50000000", 1);
    private static final UUID EXECUTION_ID = id("60000000", 1);
    private static final String CONFIG = "a".repeat(64);

    @Test
    void issuesExactServerFixedReferenceOnlyAgentContext() {
        AtomicReference<UUID> checkedApproval = new AtomicReference<>();
        AtomicReference<PushSemanticBatchAccess> checkedBatch =
            new AtomicReference<>();
        PushSemanticExecutionApprovalPort port = (approvalId, access) -> {
            checkedApproval.set(approvalId);
            checkedBatch.set(access);
            return Mono.empty();
        };
        PushSemanticExecutionApprovalGuard guard =
            new PushSemanticExecutionApprovalGuard(port, new PlatformPushExecutionIdentityAdapter());
        PushSemanticBatchAccess access = access();

        var approved = guard.authorize(
            new Command(
                APPROVAL_ID,
                EXECUTION_ID,
                access,
                SemanticCachePolicy.ALLOW_REUSE,
                1
            )
        ).block();

        assertThat(approved).isNotNull();
        assertThat(checkedApproval.get()).isEqualTo(APPROVAL_ID);
        assertThat(checkedBatch.get()).isSameAs(access);
        assertThat(approved.approvalId()).isEqualTo(APPROVAL_ID);
        assertThat(approved.semanticExecutionId())
            .isEqualTo(EXECUTION_ID);
        assertThat(approved.context().sessionId())
            .isEqualTo(EXECUTION_ID);
        assertThat(approved.context().traceId())
            .isEqualTo("push-semantic:" + EXECUTION_ID);

        Map<String, Object> payload = approved.context().payload();
        assertThat(payload.keySet()).containsExactlyInAnyOrder(
            "runId",
            "projectId",
            "semanticBatchId",
            "semanticTaskType",
            "evaluationSubjectType",
            "evaluationSubjectId",
            "evaluationProfileVersion",
            "configFingerprint",
            PushSemanticExecutionApprovalGuard
                .SEMANTIC_CACHE_POLICY_KEY,
            PushSemanticExecutionApprovalGuard
                .SEMANTIC_ATTEMPT_NUMBER_KEY,
            "mode",
            PushSemanticExecutionApprovalGuard.APPROVAL_ID_KEY,
            WorkflowSecurityContextKeys.REQUEST_IDENTITY,
            WorkflowSecurityContextKeys.AUTHORIZED_PROJECT_IDS,
            WorkflowSecurityContextKeys.AUTHORIZED_READ_SCOPES,
            WorkflowSecurityContextKeys.AUTHORIZED_WRITE_SCOPES
        );
        assertThat(payload)
            .containsEntry("mode", "AGENT")
            .containsEntry("projectId", PROJECT_ID.toString())
            .containsEntry(
                PushSemanticExecutionApprovalGuard
                    .SEMANTIC_CACHE_POLICY_KEY,
                "ALLOW_REUSE"
            )
            .containsEntry(
                PushSemanticExecutionApprovalGuard
                    .SEMANTIC_ATTEMPT_NUMBER_KEY,
                1
            )
            .containsEntry(
                PushSemanticExecutionApprovalGuard
                    .APPROVAL_ID_KEY,
                APPROVAL_ID.toString()
            )
            .doesNotContainKeys(
                "title",
                "description",
                "userId",
                "evidence"
            );
        assertThat(payload.get(
            WorkflowSecurityContextKeys.AUTHORIZED_PROJECT_IDS
        )).isEqualTo(List.of(PROJECT_ID.toString()));
        assertThat(payload.get(
            WorkflowSecurityContextKeys.AUTHORIZED_READ_SCOPES
        )).isEqualTo(List.of(
            PushMessageSemanticEvaluatorAgent.BATCH_READ_SCOPE
        ));
        assertThat(payload.get(
            WorkflowSecurityContextKeys.AUTHORIZED_WRITE_SCOPES
        )).isEqualTo(List.of(
            PushMessageSemanticEvaluatorAgent.STAGE_WRITE_SCOPE
        ));
        assertThat(identity(payload))
            .containsEntry(
                "username",
                PushSemanticExecutionApprovalGuard
                    .WORKLOAD_IDENTITY
            )
            .containsEntry("trustLevel", "SERVER_FIXED")
            .containsEntry(
                "permissions",
                List.of(
                    PushMessageSemanticEvaluatorAgent
                        .EXECUTE_PERMISSION
                )
            )
            .containsEntry(
                "projectIds",
                List.of(PROJECT_ID.toString())
            );
        assertThat(testAgent().canHandle(
            approved.context()
        )).isTrue();
        assertThat(approved.toString())
            .contains("context=[REFERENCE_ONLY]")
            .doesNotContain(CONFIG);
        assertThat(
            approved.getClass().getDeclaredConstructors()
        ).allMatch(constructor ->
            Modifier.isPrivate(constructor.getModifiers()));
    }

    @Test
    void reauthorizesOnlyTheExactGuardIssuedContextAndBatch() {
        java.util.concurrent.atomic.AtomicInteger checks =
            new java.util.concurrent.atomic.AtomicInteger();
        PushSemanticBatchAccess access = access();
        PushSemanticExecutionApprovalGuard guard =
            new PushSemanticExecutionApprovalGuard(
                (approvalId, batchAccess) -> {
                    assertThat(approvalId)
                        .isEqualTo(APPROVAL_ID);
                    assertThat(batchAccess).isSameAs(access);
                    checks.incrementAndGet();
                    return Mono.empty();
                }
                , new PlatformPushExecutionIdentityAdapter());
        var approved = guard.authorize(new Command(
            APPROVAL_ID,
            EXECUTION_ID,
            access,
            SemanticCachePolicy.ALLOW_REUSE,
            2
        )).block();

        var authority = guard.reauthorize(
            approved.context(),
            access
        ).block();

        assertThat(authority).isNotNull();
        assertThat(authority.approvalId()).isEqualTo(APPROVAL_ID);
        assertThat(authority.semanticExecutionId())
            .isEqualTo(EXECUTION_ID);
        assertThat(authority.batchAccess()).isSameAs(access);
        assertThat(authority.attemptNumber()).isEqualTo(2);
        assertThat(checks).hasValue(2);

        Map<String, Object> pipelinePayload = new LinkedHashMap<>(
            approved.context().payload()
        );
        String pipelineKey = EXECUTION_ID
            + ":push-message-semantic-evaluator"
            + ":push-message-semantic-evaluator";
        pipelinePayload.put(
            StepIdempotencyGuard.IDEMPOTENCY_KEY,
            pipelineKey
        );
        pipelinePayload.put(
            StepIdempotencyGuard.WORKFLOW_STEP_IDEMPOTENCY_KEY,
            pipelineKey
        );
        pipelinePayload.put(
            "workflowStepId",
            "push-message-semantic-evaluator"
        );
        AgentContext pipelineContext = new AgentContext(
            approved.context().sessionId(),
            approved.context().traceId(),
            pipelinePayload
        );
        assertThat(guard.reauthorize(pipelineContext, access).block())
            .isNotNull();
        assertThat(checks).hasValue(3);

        pipelinePayload.put(
            StepIdempotencyGuard.WORKFLOW_STEP_IDEMPOTENCY_KEY,
            "forged"
        );
        AgentContext forgedPipelineContext = new AgentContext(
            approved.context().sessionId(),
            approved.context().traceId(),
            pipelinePayload
        );
        StepVerifier.create(guard.reauthorize(
                forgedPipelineContext,
                access
            ))
            .expectErrorMessage(
                "semantic execution pipeline envelope is invalid"
            )
            .verify();
        assertThat(checks).hasValue(3);

        Map<String, Object> changed = new LinkedHashMap<>(
            approved.context().payload()
        );
        changed.put("configFingerprint", "f".repeat(64));
        AgentContext tampered = new AgentContext(
            approved.context().sessionId(),
            approved.context().traceId(),
            changed
        );
        StepVerifier.create(guard.reauthorize(tampered, access))
            .expectErrorMessage(
                "semantic execution context binding is invalid"
            )
            .verify();
        assertThat(checks).hasValue(3);
    }

    @Test
    void failsClosedWhenDurableApprovalOrBatchBindingIsRejected() {
        PushSemanticExecutionApprovalGuard guard =
            new PushSemanticExecutionApprovalGuard(
                (ignoredApproval, ignoredBatch) ->
                    Mono.error(new IllegalArgumentException(
                        "semantic execution approval "
                            + "binding is invalid"
                    ))
                , new PlatformPushExecutionIdentityAdapter());

        StepVerifier.create(guard.authorize(
                new Command(
                    APPROVAL_ID,
                    EXECUTION_ID,
                    access(),
                    SemanticCachePolicy.ALLOW_REUSE,
                    1
                )
            ))
            .expectErrorMessage(
                "semantic execution approval binding is invalid"
            )
            .verify();
    }

    @Test
    void invokerUsesOnlyApprovedPipelineEntryAndNeverDirectExecute() {
        PushMessageSemanticEvaluatorAgent agent = spy(
            testAgent()
        );
        AgentPipelineExecutionService pipelines =
            mock(AgentPipelineExecutionService.class);
        PushSemanticExecutionApprovalGuard guard =
            new PushSemanticExecutionApprovalGuard(
                (ignoredApproval, ignoredBatch) -> Mono.empty()
                , new PlatformPushExecutionIdentityAdapter());
        PushSemanticAgentInvoker invoker =
            new SecuredPushSemanticAgentInvoker(
                guard,
                pipelines,
                agent,
                new PushSemanticAgentResultAdapter()
            );
        AgentResult expected = new AgentResult(
            PushMessageSemanticEvaluatorAgent.AGENT_NAME,
            AgentResult.Status.FAILURE,
            "Provider is not wired yet.",
            Map.of(
                "failureCode", "SEMANTIC_PROVIDER_UNAVAILABLE",
                "retryable", true,
                "usageConfirmed", false,
                "inputTokens", 0,
                "outputTokens", 0
            )
        );
        when(pipelines.runSingleAgentApproved(
            eq(PushMessageSemanticEvaluatorAgent.AGENT_NAME),
            any(AgentContext.class),
            eq(APPROVAL_ID.toString())
        )).thenReturn(Mono.just(expected));

        Result actual = invoker.invoke(
            new Command(
                APPROVAL_ID,
                EXECUTION_ID,
                access(),
                SemanticCachePolicy.ALLOW_REUSE,
                1
            )
        ).block();

        assertThat(actual).isEqualTo(Result.failed(
            new PushSemanticAgentInvoker.FailureDetails(
                "SEMANTIC_PROVIDER_UNAVAILABLE",
                true,
                PushSemanticAgentInvoker.TokenUsage.unavailable()
            )
        ));
        ArgumentCaptor<AgentContext> context =
            ArgumentCaptor.forClass(AgentContext.class);
        verify(pipelines).runSingleAgentApproved(
            eq(PushMessageSemanticEvaluatorAgent.AGENT_NAME),
            context.capture(),
            eq(APPROVAL_ID.toString())
        );
        assertThat(agent.canHandle(context.getValue())).isTrue();
        verify(agent, never()).execute(any());
    }

    @Test
    void invokerTreatsRejectedApprovalAsANonRuntimeFailure() {
        PushMessageSemanticEvaluatorAgent agent = spy(
            testAgent()
        );
        AgentPipelineExecutionService pipelines =
            mock(AgentPipelineExecutionService.class);
        PushSemanticExecutionApprovalGuard guard =
            new PushSemanticExecutionApprovalGuard(
                (ignoredApproval, ignoredBatch) ->
                    Mono.error(new IllegalArgumentException(
                        "semantic execution approval "
                            + "binding is invalid"
                    ))
                , new PlatformPushExecutionIdentityAdapter());
        PushSemanticAgentInvoker invoker =
            new SecuredPushSemanticAgentInvoker(
                guard,
                pipelines,
                agent,
                new PushSemanticAgentResultAdapter()
            );

        StepVerifier.create(invoker.invoke(
                new Command(
                    APPROVAL_ID,
                    EXECUTION_ID,
                    access(),
                    SemanticCachePolicy.ALLOW_REUSE,
                    1
                )
            ))
            .expectNext(Result.failed(
                new PushSemanticAgentInvoker.FailureDetails(
                    "SEMANTIC_EXECUTION_REJECTED",
                    false,
                    PushSemanticAgentInvoker.TokenUsage
                        .unavailable()
                )
            ))
            .verifyComplete();

        verifyNoInteractions(pipelines);
        verify(agent, never()).execute(any());
    }

    @Test
    void invokerDoesNotMaskAnApprovedPipelineFailureAsARejection() {
        PushMessageSemanticEvaluatorAgent agent = spy(
            testAgent()
        );
        AgentPipelineExecutionService pipelines =
            mock(AgentPipelineExecutionService.class);
        PushSemanticExecutionApprovalGuard guard =
            new PushSemanticExecutionApprovalGuard(
                (ignoredApproval, ignoredBatch) -> Mono.empty()
                , new PlatformPushExecutionIdentityAdapter());
        when(pipelines.runSingleAgentApproved(
            eq(PushMessageSemanticEvaluatorAgent.AGENT_NAME),
            any(AgentContext.class),
            eq(APPROVAL_ID.toString())
        )).thenReturn(Mono.error(new IllegalArgumentException(
            "approved pipeline failed"
        )));
        PushSemanticAgentInvoker invoker =
            new SecuredPushSemanticAgentInvoker(
                guard,
                pipelines,
                agent,
                new PushSemanticAgentResultAdapter()
            );

        StepVerifier.create(invoker.invoke(
                new Command(
                    APPROVAL_ID,
                    EXECUTION_ID,
                    access(),
                    SemanticCachePolicy.ALLOW_REUSE,
                    1
                )
            ))
            .expectErrorMessage("approved pipeline failed")
            .verify();

        verify(pipelines).runSingleAgentApproved(
            eq(PushMessageSemanticEvaluatorAgent.AGENT_NAME),
            any(AgentContext.class),
            eq(APPROVAL_ID.toString())
        );
        verify(agent, never()).execute(any());
    }

    private static Map<String, Object> identity(
        Map<String, Object> payload
    ) {
        Map<?, ?> raw = (Map<?, ?>) payload.get(
            WorkflowSecurityContextKeys.REQUEST_IDENTITY
        );
        Map<String, Object> result = new LinkedHashMap<>();
        raw.forEach((key, value) ->
            result.put(String.valueOf(key), value));
        return result;
    }

    private static PushMessageSemanticEvaluatorAgent testAgent() {
        PushSemanticBatchService batches = mock(
            PushSemanticBatchService.class
        );
        PushSemanticAgentExecutionService execution =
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
            );
        return new PushMessageSemanticEvaluatorAgent(
            batches,
            mock(PushSemanticExecutionApprovalGuard.class),
            execution
        );
    }

    private static PushSemanticBatchAccess access() {
        return new PushSemanticBatchAccess(
            PROJECT_ID,
            RUN_ID,
            EvaluationSubjectType.BATCH_RUN,
            RUN_ID,
            BATCH_ID,
            ARTIFACT_ID,
            SemanticTaskType.CLAIM_EXTRACT,
            CONFIG,
            "b".repeat(64),
            versions(),
            Instant.parse("2026-07-29T04:00:00Z"),
            List.of(new ExpectedReference(
                "item-1",
                "c".repeat(64),
                null
            ))
        );
    }

    private static PushSemanticBatchVersions versions() {
        return new PushSemanticBatchVersions(
            "push-content-v1",
            "prompt-v1",
            "1".repeat(64),
            "rubric-v1",
            "2".repeat(64),
            "claim-extract-v1",
            "3".repeat(64),
            "gpt-oss-20b-local-v1",
            "4".repeat(64),
            PushSemanticBatchSanitizer.VERSION,
            "content-only-v1",
            PushSemanticResolvedInferenceManifest.resolve(
                SemanticTaskType.CLAIM_EXTRACT,
                null
            )
        );
    }

    private static UUID id(String prefix, int value) {
        return UUID.fromString(
            prefix + "-0000-0000-0000-"
                + "%012d".formatted(value)
        );
    }
}
