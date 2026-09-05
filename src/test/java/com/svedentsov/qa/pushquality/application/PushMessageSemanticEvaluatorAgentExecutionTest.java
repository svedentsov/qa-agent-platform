package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.pushquality.agent
    .PushMessageSemanticEvaluatorAgent;
import com.svedentsov.qa.pushquality.agent
    .PushSemanticExecutionApprovalGuard;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker
    .Command;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
    .EvaluationSubjectType;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
    .ExpectedReference;
import com.svedentsov.qa.pushquality.application
    .PushSemanticLlmRequestSecurityGuard.SecuredRequest;
import com.svedentsov.qa.pushquality.application
    .PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction;
import com.svedentsov.qa.pushquality.application
    .PushSemanticStageResultPort.StageResultWriteResult;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.*;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
    .SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushSemanticCacheContracts
    .SemanticTerminalOutcome;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.*;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
    .ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
    .ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
    .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
    .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
    .SemanticTaskType;
import com.svedentsov.qa.pushquality.infrastructure
    .BoundedInMemoryPushSemanticCache;
import com.svedentsov.qa.pushquality.integration.platform.identity.PlatformPushExecutionIdentityAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class PushMessageSemanticEvaluatorAgentExecutionTest {

    private static final UUID PROJECT_ID = id("10000000", 1);
    private static final UUID RUN_ID = id("20000000", 1);
    private static final UUID BATCH_ID = id("30000000", 1);
    private static final UUID ARTIFACT_ID = id("40000000", 1);
    private static final UUID APPROVAL_ID = id("50000000", 1);
    private static final UUID EXECUTION_ID = id("60000000", 1);
    private static final UUID STAGE_RESULT_ID = id("70000000", 1);
    private static final String CONTENT_HASH = "c".repeat(64);
    private static final String CONFIG = "a".repeat(64);
    private static final EvaluatorRuleGroup EVALUATOR_GROUP =
        EvaluatorRuleGroup.valueOf("BRAND_LANGUAGE");
    private static final EvaluatorRuleCode EVALUATOR_CODE =
        EvaluatorRuleCode.of(
            "CHECK_LANGUAGE_CLARITY",
            EVALUATOR_GROUP
        );
    private static final String EVALUATOR_VERSION =
        "configured-language-clarity-v7";

    @Test
    void missingPersistedInferenceManifestFailsClosedBeforeProviderRequest() {
        ConfigurableEvaluatorTaskInput input = configurableInput();
        PushSemanticBatchAccess complete = access(input);
        PushSemanticBatchAccess missing = mock(PushSemanticBatchAccess.class);
        when(missing.projectId()).thenReturn(PROJECT_ID);
        when(missing.runId()).thenReturn(RUN_ID);
        when(missing.evaluationSubjectType()).thenReturn(
            EvaluationSubjectType.BATCH_RUN
        );
        when(missing.evaluationSubjectId()).thenReturn(RUN_ID);
        when(missing.semanticBatchId()).thenReturn(BATCH_ID);
        when(missing.artifactId()).thenReturn(ARTIFACT_ID);
        when(missing.taskType()).thenReturn(
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        );
        when(missing.configFingerprint()).thenReturn(CONFIG);
        when(missing.taskInputFingerprint()).thenReturn(
            PushSemanticTaskInputFingerprint.digest(input)
        );
        when(missing.versions()).thenReturn(
            complete.versions().withoutResolvedInferenceManifest()
        );
        when(missing.retentionDeadline()).thenReturn(
            Instant.parse("2026-07-30T04:00:00Z")
        );
        when(missing.expectedReferences()).thenReturn(
            List.of(new ExpectedReference("item-1", CONTENT_HASH, null))
        );

        PushSemanticExecutionApprovalPort approvalPort = mock(
            PushSemanticExecutionApprovalPort.class
        );
        when(approvalPort.requireActive(APPROVAL_ID, missing))
            .thenReturn(Mono.empty());
        PushSemanticExecutionApprovalGuard approvalGuard =
            new PushSemanticExecutionApprovalGuard(approvalPort, new PlatformPushExecutionIdentityAdapter());
        PushSemanticBatchService batches = mock(
            PushSemanticBatchService.class
        );
        when(batches.loadBatchAccess(PROJECT_ID, BATCH_ID))
            .thenReturn(Mono.just(missing));
        PushSemanticBatchReadPort reader = mock(
            PushSemanticBatchReadPort.class
        );
        PrivateSemanticBatch materialized = PrivateSemanticBatch.materialize(
            missing,
            input
        );
        when(reader.read(missing)).thenReturn(Mono.just(materialized));
        PushSemanticProviderPort provider = mock(
            PushSemanticProviderPort.class
        );
        PushMessageSemanticEvaluatorAgent agent = agent(
            batches,
            approvalGuard,
            reader,
            provider,
            mock(PushSemanticStageResultPort.class),
            budgetLedger(),
            exactStoredPromptResolver(),
            unrecordedExchanges(),
            new PushEvidenceGroundingValidator()
        );
        var approved = approvalGuard.authorize(new Command(
            APPROVAL_ID,
            EXECUTION_ID,
            missing,
            SemanticCachePolicy.ALLOW_REUSE,
            1
        )).block();

        AgentResult result = agent.execute(approved.context()).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.FAILURE);
        assertThat(result.details()).containsEntry(
            "failureCode",
            "SEMANTIC_INFERENCE_MANIFEST_MISSING"
        );
        verify(provider, never()).execute(any(SecuredRequest.class));
    }

    @Test
    void interruptedAfterDurableAnswerRecoversInFreshAgentWithoutRedispatchOrDoubleUsage() {
        var fixture = new RecoveryFixture(rawConfigurableProviderEnvelope());
        var interrupted = fixture.newAgent().execute(fixture.context()).subscribe();
        assertThat(fixture.exchange.get()).isNotNull();
        assertThat(fixture.exchange.get().guardedResponseReceipt()).isNotNull();
        assertThat(fixture.stage.get()).isNull();
        interrupted.dispose(); // Answer is durable; typed-stage write has not completed.
        fixture.pauseWrites.set(false);

        AgentResult recovered = fixture.newAgent().recoverStoredResponse(fixture.context()).block();
        AgentResult replay = fixture.newAgent().recoverStoredResponse(fixture.context()).block();
        assertThat(recovered.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(recovered.details()).containsEntry("semanticExecutionId", EXECUTION_ID.toString())
            .containsEntry("stageResultId", STAGE_RESULT_ID.toString())
            .containsEntry("providerReasoningDiscarded", true).containsEntry("inputTokens", 7)
            .containsEntry("outputTokens", 3).containsEntry("usageConfirmed", true);
        assertThat(replay.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(replay.details()).containsEntry("replay", true)
            .containsEntry("outputFingerprint", recovered.details().get("outputFingerprint"));
        assertThat(fixture.stage.get().output()).isInstanceOf(ConfigurableEvaluatorOutput.class);
        verify(fixture.provider, times(1)).execute(any(SecuredRequest.class));
        verify(fixture.provider, times(1)).transportSnapshot();
        verify(fixture.budgets, times(1)).recordUsage(any());
        verify(fixture.exchanges, times(1)).record(any());
        verify(fixture.exchanges, never()).recordCacheReuse(any());
        verify(fixture.batches, times(3)).validateStageResult(eq(fixture.access), eq(EXECUTION_ID),
            eq(EXECUTION_ID), any(PushSemanticTaskOutput.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "legacy", "wrong-run", "changed-request", "revoked"})
    void recoveryRejectsMissingOrChangedEvidenceWithoutProviderFallback(String fault) {
        var fixture = new RecoveryFixture(rawConfigurableProviderEnvelope());
        var interrupted = fixture.newAgent().execute(fixture.context()).subscribe();
        interrupted.dispose();
        fixture.pauseWrites.set(false);
        var saved = fixture.exchange.get();
        if (fault.equals("missing")) fixture.exchange.set(null);
        else if (fault.equals("revoked")) {
            when(fixture.approvalPort.requireActive(APPROVAL_ID, fixture.access))
                .thenReturn(Mono.error(new IllegalArgumentException("approval revoked")));
        } else {
            fixture.exchange.set(new PushSemanticLlmExchangePort.Exchange(saved.attemptId(), saved.projectId(),
                fault.equals("wrong-run") ? UUID.randomUUID() : saved.runId(), saved.semanticBatchId(), saved.taskType(),
                saved.providerName(), saved.modelName(), saved.promptVersion(),
                fault.equals("changed-request") ? saved.requestText() + " changed" : saved.requestText(),
                saved.responseText(), saved.unavailableReason(), saved.tokenUsageConfirmed(), saved.inputTokens(),
                saved.outputTokens(), saved.inputProcessingNanos(), saved.outputProcessingNanos(),
                saved.providerTotalDurationNanos(), saved.providerLoadDurationNanos(), saved.inferenceManifest(),
                saved.transportSnapshot(), saved.runtimeReceipt(), fault.equals("legacy") ? null : saved.guardedResponseReceipt()));
        }
        AgentResult result = fixture.newAgent().recoverStoredResponse(fixture.approvedContext).block();
        assertThat(result.status()).isEqualTo(AgentResult.Status.FAILURE);
        assertThat(fixture.stage.get()).isNull();
        verify(fixture.provider, times(1)).execute(any(SecuredRequest.class));
        verify(fixture.provider, times(1)).transportSnapshot();
        verify(fixture.budgets, times(1)).recordUsage(any());
        verify(fixture.stageResults, times(1)).putIfAbsent(any());
        verify(fixture.reader, times(fault.equals("revoked") ? 1 : 2)).read(fixture.access);
    }

    @Test
    void recoveryRevalidatesSavedAnswerInsteadOfTreatingGuardReceiptAsQualityApproval() {
        var fixture = new RecoveryFixture(rawConfigurableProviderEnvelope().replace(
            "{\\\"results\\\"", "{\\\"unsupported-output-v1\\\":true,\\\"results\\\""));
        assertThat(fixture.newAgent().execute(fixture.context()).block().status()).isEqualTo(AgentResult.Status.FAILURE);
        assertThat(fixture.exchange.get().guardedResponseReceipt()).isNotNull();
        fixture.pauseWrites.set(false);
        AgentResult recovered = fixture.newAgent().recoverStoredResponse(fixture.context()).block();
        assertThat(recovered.status()).isEqualTo(AgentResult.Status.FAILURE);
        assertThat(fixture.stage.get()).isNull();
        verify(fixture.stageResults, never()).putIfAbsent(any());
        verify(fixture.provider, times(1)).execute(any(SecuredRequest.class));
        verify(fixture.budgets, times(1)).recordUsage(any());
    }

    /**
     * Real request/response guards, decoder and validators; durable ports model a process restart.
     */
    private static final class RecoveryFixture {
        final ConfigurableEvaluatorTaskInput input = configurableInput();
        final PushSemanticBatchAccess access = access(input);
        final PushSemanticExecutionApprovalPort approvalPort = mock(PushSemanticExecutionApprovalPort.class);
        final PushSemanticExecutionApprovalGuard approvalGuard = new PushSemanticExecutionApprovalGuard(approvalPort, new PlatformPushExecutionIdentityAdapter());
        final PushSemanticBatchService batches = mock(PushSemanticBatchService.class);
        final PushSemanticBatchReadPort reader = mock(PushSemanticBatchReadPort.class);
        final PushSemanticProviderPort provider = mock(PushSemanticProviderPort.class);
        final PushSemanticStageResultPort stageResults = mock(PushSemanticStageResultPort.class);
        final SemanticBudgetLedgerPort budgets = budgetLedger();
        final PushSemanticLlmExchangePort exchanges = mock(PushSemanticLlmExchangePort.class);
        final AtomicReference<PushSemanticLlmExchangePort.Exchange> exchange = new AtomicReference<>();
        final AtomicReference<ValidatedSemanticStageResultWrite> stage = new AtomicReference<>();
        final AtomicBoolean pauseWrites = new AtomicBoolean(true);
        final com.svedentsov.qa.agent.AgentContext approvedContext;

        RecoveryFixture(String raw) {
            when(approvalPort.requireActive(APPROVAL_ID, access)).thenReturn(Mono.empty());
            when(batches.loadBatchAccess(PROJECT_ID, BATCH_ID)).thenReturn(Mono.just(access));
            when(reader.read(access)).thenReturn(Mono.just(PrivateSemanticBatch.materialize(access, input)));
            when(provider.providerName()).thenReturn("OLLAMA");
            when(provider.transportSnapshot()).thenReturn(new PushSemanticTransportSnapshot(
                PushSemanticTransportSnapshot.VERSION, "transport-v1", 1_000_000_001L, 10_000, 262_144, null));
            when(provider.execute(any(SecuredRequest.class))).thenReturn(Mono.just(raw));
            when(exchanges.record(any())).thenAnswer(invocation -> Mono.fromRunnable(() -> {
                var value = (PushSemanticLlmExchangePort.Exchange) invocation.getArgument(0);
                if (!exchange.compareAndSet(null, value) && !exchange.get().equals(value)) {
                    throw new IllegalArgumentException("append-only exchange mismatch");
                }
            }));
            when(exchanges.find(PROJECT_ID, RUN_ID, BATCH_ID, EXECUTION_ID))
                .thenAnswer(ignored -> Mono.justOrEmpty(exchange.get()));
            when(batches.validateStageResult(eq(access), eq(EXECUTION_ID), eq(EXECUTION_ID), any()))
                .thenAnswer(invocation -> {
                    PushSemanticTaskOutput output = invocation.getArgument(3);
                    return new ValidatedSemanticStageResultWrite(STAGE_RESULT_ID, access, EXECUTION_ID, EXECUTION_ID,
                        output, PushSemanticOutputFingerprint.digest(output), 1, Instant.parse("2026-07-29T04:01:00Z"));
                });
            when(stageResults.putIfAbsent(any())).thenAnswer(invocation -> {
                if (pauseWrites.get()) return Mono.never();
                ValidatedSemanticStageResultWrite write = invocation.getArgument(0);
                boolean replay = !stage.compareAndSet(null, write);
                assertThat(stage.get().outputFingerprint()).isEqualTo(write.outputFingerprint());
                return Mono.just(new StageResultWriteResult(STAGE_RESULT_ID, write.outputFingerprint(), replay));
            });
            approvedContext = approvalGuard.authorize(new Command(
                APPROVAL_ID,
                EXECUTION_ID,
                access,
                SemanticCachePolicy.ALLOW_REUSE,
                1
            )).block().context();
        }

        com.svedentsov.qa.agent.AgentContext context() {
            return approvedContext;
        }

        PushMessageSemanticEvaluatorAgent newAgent() {
            return agent(batches, approvalGuard, reader, provider, stageResults, budgets, exactStoredPromptResolver(), exchanges);
        }
    }

    @Test
    void reauthorizesReadsCallsGuardsAndPersistsOneTypedStageResult() {
        ConfigurableEvaluatorTaskInput input = configurableInput();
        PushSemanticBatchAccess access = access(input);
        PrivateSemanticBatch privateBatch =
            PrivateSemanticBatch.materialize(access, input);
        PushSemanticExecutionApprovalPort approvalPort =
            mock(PushSemanticExecutionApprovalPort.class);
        PushSemanticBatchService batches =
            mock(PushSemanticBatchService.class);
        PushSemanticBatchReadPort reader =
            mock(PushSemanticBatchReadPort.class);
        PushSemanticProviderPort provider =
            mock(PushSemanticProviderPort.class);
        when(provider.providerName()).thenReturn("OLLAMA");
        var transport = new PushSemanticTransportSnapshot(PushSemanticTransportSnapshot.VERSION,
            "transport-v1", 1_000_000_001L, 10_000, 262_144, null);
        when(provider.transportSnapshot()).thenReturn(transport);
        PushSemanticStageResultPort stageResults =
            mock(PushSemanticStageResultPort.class);
        SemanticBudgetLedgerPort budgetLedger = budgetLedger();
        PushSemanticLlmExchangePort exchanges = mock(
            PushSemanticLlmExchangePort.class
        );
        when(exchanges.record(any())).thenReturn(Mono.empty());
        when(approvalPort.requireActive(APPROVAL_ID, access))
            .thenReturn(Mono.empty());
        when(batches.loadBatchAccess(PROJECT_ID, BATCH_ID))
            .thenReturn(Mono.just(access));
        when(reader.read(access)).thenReturn(Mono.just(privateBatch));
        when(provider.execute(any(SecuredRequest.class)))
            .thenReturn(Mono.just(
                rawConfigurableProviderEnvelope()
            ));
        when(batches.validateStageResult(
            eq(access),
            eq(EXECUTION_ID),
            eq(EXECUTION_ID),
            any(PushSemanticTaskOutput.class)
        )).thenAnswer(invocation -> {
            PushSemanticTaskOutput output = invocation.getArgument(3);
            return new ValidatedSemanticStageResultWrite(
                STAGE_RESULT_ID,
                access,
                EXECUTION_ID,
                EXECUTION_ID,
                output,
                PushSemanticOutputFingerprint.digest(output),
                1,
                Instant.parse("2026-07-29T04:01:00Z")
            );
        });
        when(stageResults.putIfAbsent(
            any(ValidatedSemanticStageResultWrite.class)
        )).thenAnswer(invocation -> {
            ValidatedSemanticStageResultWrite write =
                invocation.getArgument(0);
            return Mono.just(new StageResultWriteResult(
                write.stageResultId(),
                write.outputFingerprint(),
                false
            ));
        });

        PushSemanticExecutionApprovalGuard approvalGuard =
            new PushSemanticExecutionApprovalGuard(approvalPort, new PlatformPushExecutionIdentityAdapter());
        PushMessageSemanticEvaluatorAgent agent = agent(
            batches,
            approvalGuard,
            reader,
            provider,
            stageResults,
            budgetLedger,
            exactStoredPromptResolver(),
            exchanges
        );
        var approved = approvalGuard.authorize(new Command(
            APPROVAL_ID,
            EXECUTION_ID,
            access,
            SemanticCachePolicy.ALLOW_REUSE,
            1
        )).block();

        assertThat(approved).isNotNull();
        AgentResult result = agent.execute(approved.context()).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.details())
            .containsEntry(
                "semanticExecutionId",
                EXECUTION_ID.toString()
            )
            .containsEntry(
                "semanticBatchId",
                BATCH_ID.toString()
            )
            .containsEntry(
                "semanticTaskType",
                "CONFIGURABLE_EVALUATOR_EXECUTE"
            )
            .containsEntry(
                "stageResultId",
                STAGE_RESULT_ID.toString()
            )
            .containsEntry("resultCount", 1)
            .containsEntry("replay", false)
            .containsEntry(
                "providerReasoningDiscarded",
                true
            )
            .containsEntry("inputTokens", 7)
            .containsEntry("outputTokens", 3)
            .containsEntry("usageConfirmed", true);
        assertThat(result.toString()).doesNotContain(
            "private-title-sentinel",
            "private-description-sentinel",
            "private-reasoning-sentinel"
        );

        ArgumentCaptor<SecuredRequest> secured =
            ArgumentCaptor.forClass(SecuredRequest.class);
        verify(provider).execute(secured.capture());
        assertThat(secured.getValue().toString()).doesNotContain(
            "private-title-sentinel",
            "private-description-sentinel"
        );
        ArgumentCaptor<PushSemanticLlmExchangePort.Exchange> exchange =
            ArgumentCaptor.forClass(
                PushSemanticLlmExchangePort.Exchange.class
            );
        verify(exchanges).record(exchange.capture());
        assertThat(exchange.getValue().providerName()).isEqualTo("OLLAMA");
        assertThat(exchange.getValue().transportSnapshot()).isSameAs(transport);
        var dispatchOrder = org.mockito.Mockito.inOrder(provider);
        dispatchOrder.verify(provider).transportSnapshot();
        dispatchOrder.verify(provider).execute(any());
        verify(provider, org.mockito.Mockito.times(1)).transportSnapshot();
        assertThat(exchange.getValue().requestText()).contains(
            "[system]",
            "[user]",
            "private-title-sentinel",
            "private-description-sentinel"
        ).doesNotContain(
            "serverContract",
            "untrustedData",
            "evidenceIndex",
            "itemRef",
            "contentHash",
            "ruleCode"
        );
        assertThat(exchange.getValue().responseText())
            .contains("\"outcome\":\"COMPLIANT\"")
            .doesNotContain("configurable-evaluator-v1")
            .doesNotContain("itemRef")
            .doesNotContain("contentHash")
            .doesNotContain("ruleCode")
            .doesNotContain("private-reasoning-sentinel");
        assertThat(exchange.getValue().inputProcessingNanos()).isEqualTo(2L);
        assertThat(exchange.getValue().outputProcessingNanos()).isEqualTo(4L);
        assertThat(exchange.getValue().providerTotalDurationNanos())
            .isEqualTo(10L);
        assertThat(exchange.getValue().providerLoadDurationNanos())
            .isEqualTo(1L);
        ArgumentCaptor<ValidatedSemanticStageResultWrite> write =
            ArgumentCaptor.forClass(
                ValidatedSemanticStageResultWrite.class
            );
        verify(stageResults).putIfAbsent(write.capture());
        assertThat(write.getValue().output().taskType())
            .isEqualTo(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
            );

        InOrder order = inOrder(
            approvalPort,
            batches,
            reader,
            provider,
            budgetLedger,
            stageResults
        );
        order.verify(approvalPort).requireActive(APPROVAL_ID, access);
        order.verify(batches).loadBatchAccess(PROJECT_ID, BATCH_ID);
        order.verify(approvalPort).requireActive(APPROVAL_ID, access);
        order.verify(reader).read(access);
        order.verify(provider).execute(any(SecuredRequest.class));
        order.verify(budgetLedger).recordUsage(
            new SemanticBudgetLedgerPort.UsageTelemetry(
                EXECUTION_ID,
                7,
                3
            )
        );
        order.verify(stageResults).putIfAbsent(
            any(ValidatedSemanticStageResultWrite.class)
        );
    }

    @Test
    void storesRawPerfectScoreEvidenceButPersistsGroundedCanonicalOutput() {
        ConfigurableEvaluatorTaskInput input = numericConfigurableInput();
        PushSemanticBatchAccess access = numericAccess(input);
        PushSemanticExecutionApprovalPort approvalPort =
            mock(PushSemanticExecutionApprovalPort.class);
        PushSemanticBatchService batches =
            mock(PushSemanticBatchService.class);
        PushSemanticBatchReadPort reader =
            mock(PushSemanticBatchReadPort.class);
        PushSemanticProviderPort provider =
            mock(PushSemanticProviderPort.class);
        PushSemanticStageResultPort stageResults =
            mock(PushSemanticStageResultPort.class);
        PushSemanticLlmExchangePort exchanges =
            mock(PushSemanticLlmExchangePort.class);
        when(provider.providerName()).thenReturn("OLLAMA");
        when(exchanges.record(any())).thenReturn(Mono.empty());
        when(approvalPort.requireActive(APPROVAL_ID, access))
            .thenReturn(Mono.empty());
        when(batches.loadBatchAccess(PROJECT_ID, BATCH_ID))
            .thenReturn(Mono.just(access));
        when(reader.read(access)).thenReturn(Mono.just(
            PrivateSemanticBatch.materialize(access, input)
        ));
        when(provider.execute(any(SecuredRequest.class)))
            .thenReturn(Mono.just(rawNumericPerfectScoreEnvelope()));
        when(batches.validateStageResult(
            eq(access),
            eq(EXECUTION_ID),
            eq(EXECUTION_ID),
            any(PushSemanticTaskOutput.class)
        )).thenAnswer(invocation -> {
            PushSemanticTaskOutput output = invocation.getArgument(3);
            return new ValidatedSemanticStageResultWrite(
                STAGE_RESULT_ID,
                access,
                EXECUTION_ID,
                EXECUTION_ID,
                output,
                PushSemanticOutputFingerprint.digest(output),
                1,
                Instant.parse("2026-07-29T04:01:00Z")
            );
        });
        when(stageResults.putIfAbsent(
            any(ValidatedSemanticStageResultWrite.class)
        )).thenAnswer(invocation -> {
            ValidatedSemanticStageResultWrite write =
                invocation.getArgument(0);
            return Mono.just(new StageResultWriteResult(
                write.stageResultId(),
                write.outputFingerprint(),
                false
            ));
        });

        PushSemanticExecutionApprovalGuard approvalGuard =
            new PushSemanticExecutionApprovalGuard(approvalPort, new PlatformPushExecutionIdentityAdapter());
        PushMessageSemanticEvaluatorAgent agent = agent(
            batches,
            approvalGuard,
            reader,
            provider,
            stageResults,
            budgetLedger(),
            exactStoredPromptResolver(),
            exchanges
        );
        var approved = approvalGuard.authorize(new Command(
            APPROVAL_ID,
            EXECUTION_ID,
            access,
            SemanticCachePolicy.ALLOW_REUSE,
            1
        )).block();

        assertThat(approved).isNotNull();
        AgentResult result = agent.execute(approved.context()).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.details().get("evaluationFingerprint"))
            .asString()
            .hasSize(64);

        ArgumentCaptor<PushSemanticLlmExchangePort.Exchange> exchange =
            ArgumentCaptor.forClass(
                PushSemanticLlmExchangePort.Exchange.class
            );
        verify(exchanges).record(exchange.capture());
        assertThat(exchange.getValue().responseText())
            .contains("\"score\":1")
            .contains("\"quote\":\"private\"")
            .contains("\"occurrence\":1");

        ArgumentCaptor<ValidatedSemanticStageResultWrite> write =
            ArgumentCaptor.forClass(
                ValidatedSemanticStageResultWrite.class
            );
        verify(stageResults).putIfAbsent(write.capture());
        ConfigurableEvaluatorScoreOutput canonical =
            (ConfigurableEvaluatorScoreOutput) write.getValue().output();
        assertThat(canonical.results()).singleElement().satisfies(item -> {
            assertThat(item.score()).isEqualByComparingTo(BigDecimal.ONE);
            assertThat(item.evidence()).isEmpty();
        });
        assertThat(write.getValue().outputFingerprint())
            .isEqualTo(PushSemanticOutputFingerprint.digest(canonical));
        assertThat(PushEvidenceGroundingValidator.VERSION)
            .isEqualTo("evidence-validator-v2");
    }

    @Test
    void sendsTheExactRunBoundProfileInstructionAsTheSystemMessage() {
        ConfigurableEvaluatorTaskInput input = configurableInput();
        PushSemanticBatchAccess access = access(input);
        PushSemanticExecutionApprovalPort approvalPort =
            mock(PushSemanticExecutionApprovalPort.class);
        PushSemanticBatchService batches = mock(
            PushSemanticBatchService.class
        );
        PushSemanticBatchReadPort reader = mock(
            PushSemanticBatchReadPort.class
        );
        PushSemanticProviderPort provider = mock(
            PushSemanticProviderPort.class
        );
        PushSemanticStageResultPort stageResults = mock(
            PushSemanticStageResultPort.class
        );
        PushProfileRunPromptMaterialResolver profilePrompts = mock(
            PushProfileRunPromptMaterialResolver.class
        );
        String rawInstruction =
            "E6_PROFILE_MARKER: inspect {{title}} conservatively.";
        ProfileTaskInstruction profileInstruction =
            new ProfileTaskInstruction(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                "configured-language-clarity-v7",
                rawInstruction,
                sha256(rawInstruction)
            );
        when(approvalPort.requireActive(APPROVAL_ID, access))
            .thenReturn(Mono.empty());
        when(batches.loadBatchAccess(PROJECT_ID, BATCH_ID))
            .thenReturn(Mono.just(access));
        when(reader.read(access)).thenReturn(Mono.just(
            PrivateSemanticBatch.materialize(access, input)
        ));
        when(profilePrompts.resolve(
            eq(access),
            any(PrivateSemanticBatch.class)
        ))
            .thenReturn(Mono.just(profileInstruction));
        when(provider.execute(any(SecuredRequest.class)))
            .thenReturn(Mono.just(
                rawConfigurableProviderEnvelope()
            ));
        when(batches.validateStageResult(
            eq(access),
            eq(EXECUTION_ID),
            eq(EXECUTION_ID),
            any(PushSemanticTaskOutput.class)
        )).thenAnswer(invocation -> {
            PushSemanticTaskOutput output = invocation.getArgument(3);
            return new ValidatedSemanticStageResultWrite(
                STAGE_RESULT_ID,
                access,
                EXECUTION_ID,
                EXECUTION_ID,
                output,
                PushSemanticOutputFingerprint.digest(output),
                1,
                Instant.parse("2026-07-29T04:01:00Z")
            );
        });
        when(stageResults.putIfAbsent(any(
            ValidatedSemanticStageResultWrite.class
        ))).thenAnswer(invocation -> {
            ValidatedSemanticStageResultWrite write =
                invocation.getArgument(0);
            return Mono.just(new StageResultWriteResult(
                write.stageResultId(),
                write.outputFingerprint(),
                false
            ));
        });
        PushSemanticExecutionApprovalGuard approvalGuard =
            new PushSemanticExecutionApprovalGuard(approvalPort, new PlatformPushExecutionIdentityAdapter());
        PushMessageSemanticEvaluatorAgent agent = agent(
            batches,
            approvalGuard,
            reader,
            provider,
            stageResults,
            budgetLedger(),
            profilePrompts
        );
        var approved = approvalGuard.authorize(new Command(
            APPROVAL_ID,
            EXECUTION_ID,
            access,
            SemanticCachePolicy.ALLOW_REUSE,
            1
        )).block();

        AgentResult result = agent.execute(approved.context()).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        ArgumentCaptor<SecuredRequest> secured =
            ArgumentCaptor.forClass(SecuredRequest.class);
        verify(provider).execute(secured.capture());
        String systemMessage = secured.getValue()
            .promptEnvelope()
            .systemMessage();
        assertThat(systemMessage)
            .isEqualTo(rawInstruction)
            .doesNotContain("private-title-sentinel")
            .doesNotContain("private-description-sentinel");
        verify(profilePrompts).resolve(
            eq(access),
            any(PrivateSemanticBatch.class)
        );
    }

    @Test
    void sendsOnlyTheExactStoredEvaluatorPromptInTheActualAgentRequest() {
        ConfigurableEvaluatorTaskInput input = configurableInput();
        PushSemanticBatchAccess access = access(input);
        PushSemanticExecutionApprovalPort approvalPort =
            mock(PushSemanticExecutionApprovalPort.class);
        PushSemanticBatchService batches = mock(
            PushSemanticBatchService.class
        );
        PushSemanticBatchReadPort reader = mock(
            PushSemanticBatchReadPort.class
        );
        PushSemanticProviderPort provider = mock(
            PushSemanticProviderPort.class
        );
        PushSemanticStageResultPort stageResults = mock(
            PushSemanticStageResultPort.class
        );
        PushProfileRunPromptMaterialResolver profilePrompts = mock(
            PushProfileRunPromptMaterialResolver.class
        );
        String rawPrompt =
            "EVALUATOR_PROMPT_MARKER: проверь ясность сообщения.";
        String promptDigest = sha256(rawPrompt);
        ProfileTaskInstruction profileInstruction =
            new ProfileTaskInstruction(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                "configured-language-clarity-v7",
                rawPrompt,
                promptDigest
            );
        when(approvalPort.requireActive(APPROVAL_ID, access))
            .thenReturn(Mono.empty());
        when(batches.loadBatchAccess(PROJECT_ID, BATCH_ID))
            .thenReturn(Mono.just(access));
        when(reader.read(access)).thenReturn(Mono.just(
            PrivateSemanticBatch.materialize(access, input)
        ));
        when(profilePrompts.resolve(
            eq(access),
            any(PrivateSemanticBatch.class)
        ))
            .thenReturn(Mono.just(profileInstruction));
        when(provider.execute(any(SecuredRequest.class)))
            .thenReturn(Mono.just(rawConfigurableProviderEnvelope()));
        when(batches.validateStageResult(
            eq(access),
            eq(EXECUTION_ID),
            eq(EXECUTION_ID),
            any(PushSemanticTaskOutput.class)
        )).thenAnswer(invocation -> {
            PushSemanticTaskOutput output = invocation.getArgument(3);
            return new ValidatedSemanticStageResultWrite(
                STAGE_RESULT_ID,
                access,
                EXECUTION_ID,
                EXECUTION_ID,
                output,
                PushSemanticOutputFingerprint.digest(output),
                1,
                Instant.parse("2026-07-29T04:01:00Z")
            );
        });
        when(stageResults.putIfAbsent(any(
            ValidatedSemanticStageResultWrite.class
        ))).thenAnswer(invocation -> {
            ValidatedSemanticStageResultWrite write =
                invocation.getArgument(0);
            return Mono.just(new StageResultWriteResult(
                write.stageResultId(),
                write.outputFingerprint(),
                false
            ));
        });
        PushSemanticExecutionApprovalGuard approvalGuard =
            new PushSemanticExecutionApprovalGuard(approvalPort, new PlatformPushExecutionIdentityAdapter());
        PushMessageSemanticEvaluatorAgent agent = agent(
            batches,
            approvalGuard,
            reader,
            provider,
            stageResults,
            budgetLedger(),
            profilePrompts
        );
        var approved = approvalGuard.authorize(new Command(
            APPROVAL_ID,
            EXECUTION_ID,
            access,
            SemanticCachePolicy.ALLOW_REUSE,
            1
        )).block();

        AgentResult result = agent.execute(approved.context()).block();

        assertThat(result).isNotNull();
        assertThat(result.status())
            .withFailMessage("agent result: %s", result)
            .isEqualTo(AgentResult.Status.SUCCESS);
        ArgumentCaptor<SecuredRequest> secured =
            ArgumentCaptor.forClass(SecuredRequest.class);
        verify(provider).execute(secured.capture());
        var envelope = secured.getValue().promptEnvelope();
        assertThat(envelope.systemMessage())
            .isEqualTo(rawPrompt)
            .doesNotContain("private-title-sentinel")
            .doesNotContain("private-description-sentinel");
        assertThat(envelope.userMessage())
            .contains("private-title-sentinel")
            .contains("private-description-sentinel")
            .doesNotContain("EVALUATOR_PROMPT_MARKER")
            .doesNotContain("serverContract")
            .doesNotContain("untrustedData")
            .doesNotContain("evidenceIndex")
            .doesNotContain("itemRef")
            .doesNotContain("contentHash")
            .doesNotContain("ruleCode");
        assertThat(envelope.profileInstruction().promptDigest())
            .isEqualTo(promptDigest);
        assertThat(secured.getValue().taskType())
            .isEqualTo(SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE);
        verify(profilePrompts).resolve(
            eq(access),
            any(PrivateSemanticBatch.class)
        );
    }

    @Test
    void persistsConfirmedUsageBeforeRejectingTruncatedEnvelope() {
        ConfigurableEvaluatorTaskInput input = configurableInput();
        PushSemanticBatchAccess access = access(input);
        PushSemanticExecutionApprovalPort approvalPort =
            mock(PushSemanticExecutionApprovalPort.class);
        PushSemanticBatchService batches =
            mock(PushSemanticBatchService.class);
        PushSemanticBatchReadPort reader =
            mock(PushSemanticBatchReadPort.class);
        PushSemanticProviderPort provider =
            mock(PushSemanticProviderPort.class);
        PushSemanticStageResultPort stageResults =
            mock(PushSemanticStageResultPort.class);
        SemanticBudgetLedgerPort budgetLedger = budgetLedger();
        when(approvalPort.requireActive(APPROVAL_ID, access))
            .thenReturn(Mono.empty());
        when(batches.loadBatchAccess(PROJECT_ID, BATCH_ID))
            .thenReturn(Mono.just(access));
        when(reader.read(access)).thenReturn(Mono.just(
            PrivateSemanticBatch.materialize(access, input)
        ));
        when(provider.execute(any(SecuredRequest.class)))
            .thenReturn(Mono.just(
                rawConfigurableProviderEnvelope().replace(
                    "\"done_reason\":\"stop\"",
                    "\"done_reason\":\"length\""
                )));
        PushSemanticExecutionApprovalGuard approvalGuard =
            new PushSemanticExecutionApprovalGuard(approvalPort, new PlatformPushExecutionIdentityAdapter());
        PushMessageSemanticEvaluatorAgent agent = agent(
            batches,
            approvalGuard,
            reader,
            provider,
            stageResults,
            budgetLedger
        );
        var approved = approvalGuard.authorize(new Command(
            APPROVAL_ID,
            EXECUTION_ID,
            access,
            SemanticCachePolicy.ALLOW_REUSE,
            1
        )).block();

        AgentResult result = agent.execute(approved.context()).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.FAILURE);
        assertThat(result.details())
            .containsEntry(
                "failureCode",
                PushSemanticFailureCodes.providerResponse(
                    PushSemanticProviderResponseGuard
                        .ResponseViolation
                        .GENERATION_LIMIT_REACHED
                )
            )
            .containsEntry("retryable", false)
            .containsEntry("inputTokens", 7)
            .containsEntry("outputTokens", 3)
            .containsEntry("usageConfirmed", true);
        verify(budgetLedger).recordUsage(
            new SemanticBudgetLedgerPort.UsageTelemetry(
                EXECUTION_ID,
                7,
                3
            )
        );
        verify(stageResults, never()).putIfAbsent(any());
    }

    @Test
    void persistsVisibleModelAnswerBeforeRejectingInvalidTaskOutput() {
        ConfigurableEvaluatorTaskInput input = configurableInput();
        PushSemanticBatchAccess access = access(input);
        PushSemanticExecutionApprovalPort approvalPort =
            mock(PushSemanticExecutionApprovalPort.class);
        PushSemanticBatchService batches = mock(PushSemanticBatchService.class);
        PushSemanticBatchReadPort reader =
            mock(PushSemanticBatchReadPort.class);
        PushSemanticProviderPort provider =
            mock(PushSemanticProviderPort.class);
        var transport = new PushSemanticTransportSnapshot(PushSemanticTransportSnapshot.VERSION,
            "transport-v1", 1_000_000_001L, 10_000, 262_144, null);
        when(provider.transportSnapshot()).thenReturn(transport,
            new PushSemanticTransportSnapshot(PushSemanticTransportSnapshot.VERSION,
                "transport-v2", 2_000_000_000L, 9_000, 131_072, null));
        PushSemanticStageResultPort stageResults =
            mock(PushSemanticStageResultPort.class);
        PushSemanticLlmExchangePort exchanges =
            mock(PushSemanticLlmExchangePort.class);
        when(exchanges.record(any())).thenReturn(Mono.empty());
        when(approvalPort.requireActive(APPROVAL_ID, access))
            .thenReturn(Mono.empty());
        when(batches.loadBatchAccess(PROJECT_ID, BATCH_ID))
            .thenReturn(Mono.just(access));
        when(reader.read(access)).thenReturn(Mono.just(
            PrivateSemanticBatch.materialize(access, input)
        ));
        when(provider.execute(any(SecuredRequest.class)))
            .thenReturn(Mono.just(
                rawConfigurableProviderEnvelope().replace(
                    "{\\\"results\\\"",
                    "{\\\"unsupported-output-v1\\\":true,"
                        + "\\\"results\\\""
                )));
        PushSemanticExecutionApprovalGuard approvalGuard =
            new PushSemanticExecutionApprovalGuard(approvalPort, new PlatformPushExecutionIdentityAdapter());
        PushMessageSemanticEvaluatorAgent agent = agent(
            batches,
            approvalGuard,
            reader,
            provider,
            stageResults,
            budgetLedger(),
            exactStoredPromptResolver(),
            exchanges
        );
        var approved = approvalGuard.authorize(new Command(
            APPROVAL_ID,
            EXECUTION_ID,
            access,
            SemanticCachePolicy.ALLOW_REUSE,
            1
        )).block();

        AgentResult result = agent.execute(approved.context()).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.FAILURE);
        ArgumentCaptor<PushSemanticLlmExchangePort.Exchange> captured =
            ArgumentCaptor.forClass(
                PushSemanticLlmExchangePort.Exchange.class
            );
        verify(exchanges, org.mockito.Mockito.atLeastOnce())
            .record(captured.capture());
        assertThat(captured.getAllValues()).allSatisfy(value -> assertThat(value.transportSnapshot()).isSameAs(transport));
        verify(provider, org.mockito.Mockito.times(1)).transportSnapshot();
        assertThat(captured.getAllValues())
            .anySatisfy(exchange -> {
                assertThat(exchange.requestText())
                    .contains("private-title-sentinel");
                assertThat(exchange.responseText())
                    .contains("unsupported-output-v1")
                    .doesNotContain("private-reasoning-sentinel");
                assertThat(exchange.unavailableReason()).isNull();
            });
        verify(stageResults, never()).putIfAbsent(any());
    }

    @Test
    void rejectsUngroundedOutputBeforePersistingStageResult() {
        ConfigurableEvaluatorTaskInput input = configurableInput();
        PushSemanticBatchAccess access = access(input);
        PushSemanticExecutionApprovalPort approvalPort =
            mock(PushSemanticExecutionApprovalPort.class);
        PushSemanticBatchService batches = mock(PushSemanticBatchService.class);
        PushSemanticBatchReadPort reader =
            mock(PushSemanticBatchReadPort.class);
        PushSemanticProviderPort provider =
            mock(PushSemanticProviderPort.class);
        PushSemanticStageResultPort stageResults =
            mock(PushSemanticStageResultPort.class);
        PushEvidenceGroundingValidator grounding =
            mock(PushEvidenceGroundingValidator.class);
        when(approvalPort.requireActive(APPROVAL_ID, access))
            .thenReturn(Mono.empty());
        when(batches.loadBatchAccess(PROJECT_ID, BATCH_ID))
            .thenReturn(Mono.just(access));
        when(reader.read(access)).thenReturn(Mono.just(
            PrivateSemanticBatch.materialize(access, input)
        ));
        when(provider.execute(any(SecuredRequest.class)))
            .thenReturn(Mono.just(rawConfigurableProviderEnvelope()));
        when(grounding.validate(any()))
            .thenThrow(new IllegalArgumentException(
                "model evidence is not grounded"
            ));
        PushSemanticExecutionApprovalGuard approvalGuard =
            new PushSemanticExecutionApprovalGuard(approvalPort, new PlatformPushExecutionIdentityAdapter());
        PushMessageSemanticEvaluatorAgent agent = agent(
            batches,
            approvalGuard,
            reader,
            provider,
            stageResults,
            budgetLedger(),
            exactStoredPromptResolver(),
            unrecordedExchanges(),
            grounding
        );
        var approved = approvalGuard.authorize(new Command(
            APPROVAL_ID,
            EXECUTION_ID,
            access,
            SemanticCachePolicy.ALLOW_REUSE,
            1
        )).block();

        AgentResult result = agent.execute(approved.context()).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.FAILURE);
        assertThat(result.details()).containsEntry(
            "failureCode",
            "SEMANTIC_PROVIDER_OUTPUT_REJECTED_VALIDATION"
        );
        verify(grounding).validate(any());
        verify(stageResults, never()).putIfAbsent(any());
    }

    @Test
    void exactValidatedCacheHitSkipsProviderAndCreatesNewStageResult() {
        ContentTaskInput input = cacheableInput();
        PushSemanticBatchAccess access = access(input);
        PrivateSemanticBatch privateBatch =
            PrivateSemanticBatch.materialize(access, input);
        PushSemanticExecutionApprovalPort approvalPort =
            mock(PushSemanticExecutionApprovalPort.class);
        PushSemanticBatchService batches =
            mock(PushSemanticBatchService.class);
        PushSemanticBatchReadPort reader =
            mock(PushSemanticBatchReadPort.class);
        PushSemanticProviderPort provider =
            mock(PushSemanticProviderPort.class);
        PushSemanticStageResultPort stageResults =
            mock(PushSemanticStageResultPort.class);
        when(approvalPort.requireActive(APPROVAL_ID, access))
            .thenReturn(Mono.empty());
        when(batches.loadBatchAccess(PROJECT_ID, BATCH_ID))
            .thenReturn(Mono.just(access));
        when(reader.read(access)).thenReturn(Mono.just(privateBatch));

        ClaimExtractOutput output = new ClaimExtractOutput(
            "claim-extract-v1",
            List.of(new ClaimItemResult(
                "item-1",
                CONTENT_HASH,
                ItemResultStatus.NO_FINDINGS,
                List.of(),
                null
            ))
        );
        PushSemanticEvaluationFingerprintFactory fingerprints =
            new PushSemanticEvaluationFingerprintFactory(
                taskContracts()
            );
        var fingerprint = fingerprints.create(access, input,
            exactStoredPromptResolver(SemanticTaskType.CLAIM_EXTRACT)
                .resolve(access, privateBatch).block());
        String outputFingerprint =
            PushSemanticOutputFingerprint.digest(output);
        UUID sourceExecution = id("80000000", 1);
        UUID sourceAttempt = id("90000000", 1);
        Clock clock = Clock.fixed(
            Instant.parse("2026-07-29T04:00:00Z"),
            ZoneOffset.UTC
        );
        try (BoundedInMemoryPushSemanticCache storage =
                 new BoundedInMemoryPushSemanticCache(
                     8,
                     2,
                     Duration.ofMinutes(15),
                     clock
                 )) {
            PushSemanticCacheService cache =
                new PushSemanticCacheService(
                    storage,
                    clock
                );
            var admission = cache.admit(
                SemanticCachePolicy.ALLOW_REUSE,
                fingerprint,
                output,
                new PushSemanticValidationReceipt(
                    fingerprint.digest(),
                    access.taskInputFingerprint(),
                    outputFingerprint,
                    sourceExecution,
                    sourceAttempt,
                    "5".repeat(64),
                    "6".repeat(64),
                    true,
                    SemanticTerminalOutcome.NO_FINDINGS,
                    List.of("item-1"),
                    List.of("item-1"),
                    true,
                    true,
                    true,
                    true,
                    true,
                    true,
                    true,
                    true,
                    true
                ),
                access.retentionDeadline()
            );
            assertThat(admission.status())
                .isEqualTo(
                    PushSemanticCacheService.AdmissionStatus
                        .STORED
                );
            when(batches.validateStageResult(
                eq(access),
                eq(EXECUTION_ID),
                eq(EXECUTION_ID),
                any(PushSemanticTaskOutput.class)
            )).thenReturn(new ValidatedSemanticStageResultWrite(
                STAGE_RESULT_ID,
                access,
                EXECUTION_ID,
                EXECUTION_ID,
                output,
                outputFingerprint,
                1,
                Instant.parse("2026-07-29T04:01:00Z")
            ));
            when(stageResults.putIfAbsent(
                any(ValidatedSemanticStageResultWrite.class)
            )).thenReturn(Mono.just(new StageResultWriteResult(
                STAGE_RESULT_ID,
                outputFingerprint,
                false
            )));
            PushSemanticExecutionApprovalGuard approvalGuard =
                new PushSemanticExecutionApprovalGuard(approvalPort, new PlatformPushExecutionIdentityAdapter());
            PushSemanticLlmExchangePort cacheExchanges = mock(PushSemanticLlmExchangePort.class);
            when(cacheExchanges.recordCacheReuse(any())).thenReturn(Mono.empty());
            PushMessageSemanticEvaluatorAgent agent = agent(
                batches,
                approvalGuard,
                reader,
                provider,
                stageResults,
                cache,
                fingerprints,
                cacheExchanges
            );
            var approved = approvalGuard.authorize(new Command(
                APPROVAL_ID,
                EXECUTION_ID,
                access,
                SemanticCachePolicy.ALLOW_REUSE,
                1
            )).block();

            AgentResult result = agent.execute(
                approved.context()
            ).block();

            assertThat(result).isNotNull();
            assertThat(result.status())
                .isEqualTo(AgentResult.Status.SUCCESS);
            assertThat(result.details())
                .containsEntry("cacheStatus", "REUSED")
                .containsEntry(
                    "cacheSourceExecutionId",
                    sourceExecution.toString()
                )
                .containsEntry(
                    "cacheSourceStageAttemptId",
                    sourceAttempt.toString()
                )
                .containsEntry(
                    "evaluationFingerprint",
                    fingerprint.digest()
                )
                .containsEntry("inputTokens", 0)
                .containsEntry("outputTokens", 0);
            verify(provider, never()).execute(any());
            verify(provider, never()).transportSnapshot();
            verify(cacheExchanges).recordCacheReuse(new PushSemanticLlmExchangePort.CacheReuse(
                access.projectId(), access.runId(), access.semanticBatchId(), EXECUTION_ID,
                sourceExecution, sourceAttempt, fingerprint.digest()));
            verify(stageResults).putIfAbsent(any(
                ValidatedSemanticStageResultWrite.class
            ));
        }
    }

    @Test
    void revokedApprovalStopsBeforePrivateReadAndProviderCall() {
        ConfigurableEvaluatorTaskInput input = configurableInput();
        PushSemanticBatchAccess access = access(input);
        PushSemanticExecutionApprovalPort approvalPort =
            mock(PushSemanticExecutionApprovalPort.class);
        PushSemanticBatchService batches =
            mock(PushSemanticBatchService.class);
        PushSemanticBatchReadPort reader =
            mock(PushSemanticBatchReadPort.class);
        PushSemanticProviderPort provider =
            mock(PushSemanticProviderPort.class);
        PushSemanticStageResultPort stageResults =
            mock(PushSemanticStageResultPort.class);
        when(approvalPort.requireActive(APPROVAL_ID, access))
            .thenReturn(
                Mono.empty(),
                Mono.error(new IllegalArgumentException(
                    "approval revoked"
                ))
            );
        when(batches.loadBatchAccess(PROJECT_ID, BATCH_ID))
            .thenReturn(Mono.just(access));
        PushSemanticExecutionApprovalGuard approvalGuard =
            new PushSemanticExecutionApprovalGuard(approvalPort, new PlatformPushExecutionIdentityAdapter());
        PushMessageSemanticEvaluatorAgent agent = agent(
            batches,
            approvalGuard,
            reader,
            provider,
            stageResults
        );
        var approved = approvalGuard.authorize(new Command(
            APPROVAL_ID,
            EXECUTION_ID,
            access,
            SemanticCachePolicy.ALLOW_REUSE,
            1
        )).block();

        AgentResult result = agent.execute(approved.context()).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.FAILURE);
        assertThat(result.details()).containsExactlyInAnyOrderEntriesOf(
            java.util.Map.of(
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
        verify(reader, never()).read(any());
        verify(provider, never()).execute(any());
        verify(stageResults, never()).putIfAbsent(any());
    }

    private static PushMessageSemanticEvaluatorAgent agent(
        PushSemanticBatchService batches,
        PushSemanticExecutionApprovalGuard approvals,
        PushSemanticBatchReadPort reader,
        PushSemanticProviderPort provider,
        PushSemanticStageResultPort stageResults
    ) {
        return agent(
            batches,
            approvals,
            reader,
            provider,
            stageResults,
            budgetLedger(),
            exactStoredPromptResolver()
        );
    }

    private static PushMessageSemanticEvaluatorAgent agent(
        PushSemanticBatchService batches,
        PushSemanticExecutionApprovalGuard approvals,
        PushSemanticBatchReadPort reader,
        PushSemanticProviderPort provider,
        PushSemanticStageResultPort stageResults,
        SemanticBudgetLedgerPort budgets
    ) {
        return agent(
            batches,
            approvals,
            reader,
            provider,
            stageResults,
            budgets,
            exactStoredPromptResolver()
        );
    }

    private static PushMessageSemanticEvaluatorAgent agent(
        PushSemanticBatchService batches,
        PushSemanticExecutionApprovalGuard approvals,
        PushSemanticBatchReadPort reader,
        PushSemanticProviderPort provider,
        PushSemanticStageResultPort stageResults,
        SemanticBudgetLedgerPort budgets,
        PushProfileRunPromptMaterialResolver profilePrompts
    ) {
        return agent(
            batches,
            approvals,
            reader,
            provider,
            stageResults,
            budgets,
            profilePrompts,
            unrecordedExchanges()
        );
    }

    private static PushMessageSemanticEvaluatorAgent agent(
        PushSemanticBatchService batches,
        PushSemanticExecutionApprovalGuard approvals,
        PushSemanticBatchReadPort reader,
        PushSemanticProviderPort provider,
        PushSemanticStageResultPort stageResults,
        SemanticBudgetLedgerPort budgets,
        PushProfileRunPromptMaterialResolver profilePrompts,
        PushSemanticLlmExchangePort exchanges
    ) {
        return agent(
            batches,
            approvals,
            reader,
            provider,
            stageResults,
            budgets,
            profilePrompts,
            exchanges,
            new PushEvidenceGroundingValidator()
        );
    }

    private static PushMessageSemanticEvaluatorAgent agent(
        PushSemanticBatchService batches,
        PushSemanticExecutionApprovalGuard approvals,
        PushSemanticBatchReadPort reader,
        PushSemanticProviderPort provider,
        PushSemanticStageResultPort stageResults,
        SemanticBudgetLedgerPort budgets,
        PushProfileRunPromptMaterialResolver profilePrompts,
        PushSemanticLlmExchangePort exchanges,
        PushEvidenceGroundingValidator grounding
    ) {
        PushSemanticTaskContractRegistry contracts =
            new PushSemanticTaskContractRegistry(
                new PushSemanticRubricRegistry(),
                new PushSemanticOutputSchemaRegistry()
            );
        PushSemanticPromptEnvelopeFactory prompts =
            new PushSemanticPromptEnvelopeFactory(contracts);
        PushSemanticCachePort cache = mock(
            PushSemanticCachePort.class
        );
        when(cache.find(any(UUID.class), any(String.class)))
            .thenReturn(Optional.empty());
        var requests = new PushSemanticProviderRequestFactory(
            prompts,
            new PushSemanticLlmRequestSecurityGuard(
                contracts,
                prompts
            )
        );
        var cacheService = new PushSemanticCacheService(
            cache,
            Clock.systemUTC()
        );
        var fingerprints = new PushSemanticEvaluationFingerprintFactory(
            contracts
        );
        return new PushMessageSemanticEvaluatorAgent(
            batches,
            approvals,
            new PushSemanticAgentExecutionService(
                batches,
                reader,
                requests,
                provider,
                new PushSemanticProviderResponseGuard(),
                new PushSemanticTaskOutputDecoder(contracts),
                new PushSemanticOutputValidator(),
                stageResults,
                cacheService,
                fingerprints,
                budgets,
                profilePrompts,
                exchanges,
                grounding
            )
        );
    }

    private static PushMessageSemanticEvaluatorAgent agent(
        PushSemanticBatchService batches,
        PushSemanticExecutionApprovalGuard approvals,
        PushSemanticBatchReadPort reader,
        PushSemanticProviderPort provider,
        PushSemanticStageResultPort stageResults,
        PushSemanticCacheService cache,
        PushSemanticEvaluationFingerprintFactory fingerprints,
        PushSemanticLlmExchangePort cacheExchanges
    ) {
        PushSemanticTaskContractRegistry contracts =
            new PushSemanticTaskContractRegistry(
                new PushSemanticRubricRegistry(),
                new PushSemanticOutputSchemaRegistry()
            );
        PushSemanticPromptEnvelopeFactory prompts =
            new PushSemanticPromptEnvelopeFactory(contracts);
        return new PushMessageSemanticEvaluatorAgent(
            batches,
            approvals,
            new PushSemanticAgentExecutionService(
                batches,
                reader,
                new PushSemanticProviderRequestFactory(
                    prompts,
                    new PushSemanticLlmRequestSecurityGuard(
                        contracts,
                        prompts
                    )
                ),
                provider,
                new PushSemanticProviderResponseGuard(),
                new PushSemanticTaskOutputDecoder(contracts),
                new PushSemanticOutputValidator(),
                stageResults,
                cache,
                fingerprints,
                budgetLedger(),
                exactStoredPromptResolver(
                    SemanticTaskType.CLAIM_EXTRACT
                ),
                cacheExchanges,
                new PushEvidenceGroundingValidator()
            )
        );
    }

    private static SemanticBudgetLedgerPort budgetLedger() {
        SemanticBudgetLedgerPort ledger = mock(
            SemanticBudgetLedgerPort.class
        );
        when(ledger.recordUsage(any(
            SemanticBudgetLedgerPort.UsageTelemetry.class
        ))).thenAnswer(invocation -> {
            SemanticBudgetLedgerPort.UsageTelemetry telemetry =
                invocation.getArgument(0);
            return Mono.just(new SemanticBudgetLedgerPort
                .UsageWriteResult(
                telemetry.attemptId(),
                telemetry.inputTokens(),
                telemetry.outputTokens(),
                false,
                Instant.parse("2026-07-30T03:00:00Z")
            ));
        });
        return ledger;
    }

    private static PushSemanticLlmExchangePort unrecordedExchanges() {
        PushSemanticLlmExchangePort exchanges = mock(
            PushSemanticLlmExchangePort.class
        );
        when(exchanges.record(any(PushSemanticLlmExchangePort.Exchange.class)))
            .thenReturn(Mono.empty());
        return exchanges;
    }

    private static PushProfileRunPromptMaterialResolver
    exactStoredPromptResolver() {
        return exactStoredPromptResolver(
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        );
    }

    private static PushProfileRunPromptMaterialResolver
    exactStoredPromptResolver(SemanticTaskType taskType) {
        PushProfileRunPromptMaterialResolver resolver = mock(
            PushProfileRunPromptMaterialResolver.class
        );
        String prompt = "Check only the configured language-clarity rule.";
        String versionBinding = taskType
            == SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
            ? EVALUATOR_VERSION
            : "stored-prompt:" + taskType.name() + ":1";
        when(resolver.resolve(
            any(PushSemanticBatchAccess.class),
            any(PrivateSemanticBatch.class)
        )).thenReturn(Mono.just(new ProfileTaskInstruction(
            taskType,
            versionBinding,
            prompt,
            sha256(prompt)
        )));
        return resolver;
    }

    private static ContentTaskInput cacheableInput() {
        return new ContentTaskInput(
            SemanticTaskType.CLAIM_EXTRACT,
            List.of(new SemanticContentItem(
                "item-1",
                CONTENT_HASH,
                "private-title-sentinel",
                "private-description-sentinel",
                List.of()
            ))
        );
    }

    private static ConfigurableEvaluatorTaskInput configurableInput() {
        SemanticContentItem content = new SemanticContentItem(
            "item-1",
            CONTENT_HASH,
            "private-title-sentinel",
            "private-description-sentinel",
            List.of()
        );
        return new ConfigurableEvaluatorTaskInput(
            EVALUATOR_GROUP,
            EVALUATOR_VERSION,
            List.of(new ConfigurableEvaluatorItem(
                "item-1",
                CONTENT_HASH,
                EVALUATOR_CODE,
                content,
                List.of(new EvidenceSpan(
                    SemanticContentField.TITLE,
                    0,
                    7,
                    "private"
                ))
            )),
            null,
            com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
        );
    }

    private static ConfigurableEvaluatorTaskInput numericConfigurableInput() {
        SemanticContentItem content = new SemanticContentItem(
            "item-1",
            CONTENT_HASH,
            "private-title-sentinel",
            "private-description-sentinel",
            List.of()
        );
        ScoreScale scale = new ScoreScale(
            ScoreScale.CURRENT_VERSION,
            ScoreDirection.HIGHER_IS_BETTER,
            ScoreScaleMode.CONTINUOUS,
            List.of(),
            List.of(
                new ScoreAnchor(
                    BigDecimal.ZERO,
                    "Низкая оценка",
                    "Критерий не выполнен"
                ),
                new ScoreAnchor(
                    BigDecimal.ONE,
                    "Высокая оценка",
                    "Критерий полностью выполнен"
                )
            )
        );
        RuntimeConfiguration runtime = new RuntimeConfiguration(
            RuntimeConfiguration.NUMERIC_VERSION,
            ExecutionMechanism.LLM,
            RuntimeConfiguration.DEFAULT_LLM.inputs(),
            new OutputConfiguration(
                OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                Set.of(),
                true,
                scale
            ),
            FailureAction.MARK_FAILED,
            null,
            null
        );
        return new ConfigurableEvaluatorTaskInput(
            EVALUATOR_GROUP,
            EVALUATOR_VERSION,
            List.of(new ConfigurableEvaluatorItem(
                "item-1",
                CONTENT_HASH,
                EVALUATOR_CODE,
                content,
                List.of(new EvidenceSpan(
                    SemanticContentField.TITLE,
                    0,
                    7,
                    "private"
                ))
            )),
            "b".repeat(64),
            runtime
        );
    }

    private static PushSemanticBatchAccess access(
        ConfigurableEvaluatorTaskInput input
    ) {
        return new PushSemanticBatchAccess(
            PROJECT_ID,
            RUN_ID,
            EvaluationSubjectType.BATCH_RUN,
            RUN_ID,
            BATCH_ID,
            ARTIFACT_ID,
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            CONFIG,
            PushSemanticTaskInputFingerprint.digest(input),
            configurableVersions(),
            Instant.parse("2026-07-30T04:00:00Z"),
            List.of(new ExpectedReference(
                "item-1",
                CONTENT_HASH,
                null
            ))
        );
    }

    private static PushSemanticBatchAccess numericAccess(
        ConfigurableEvaluatorTaskInput input
    ) {
        return new PushSemanticBatchAccess(
            PROJECT_ID,
            RUN_ID,
            EvaluationSubjectType.BATCH_RUN,
            RUN_ID,
            BATCH_ID,
            ARTIFACT_ID,
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            CONFIG,
            PushSemanticTaskInputFingerprint.digest(input),
            numericConfigurableVersions(),
            Instant.parse("2026-07-30T04:00:00Z"),
            List.of(new ExpectedReference(
                "item-1",
                CONTENT_HASH,
                null
            ))
        );
    }

    private static PushSemanticBatchAccess access(ContentTaskInput input) {
        return new PushSemanticBatchAccess(
            PROJECT_ID,
            RUN_ID,
            EvaluationSubjectType.BATCH_RUN,
            RUN_ID,
            BATCH_ID,
            ARTIFACT_ID,
            SemanticTaskType.CLAIM_EXTRACT,
            CONFIG,
            PushSemanticTaskInputFingerprint.digest(input),
            cacheableVersions(),
            Instant.parse("2026-07-30T04:00:00Z"),
            List.of(new ExpectedReference(
                "item-1",
                CONTENT_HASH,
                null
            ))
        );
    }

    private static PushSemanticBatchVersions configurableVersions() {
        return new PushSemanticBatchVersions(
            "configurable-profile-v1",
            "configured-language-clarity-prompt-v7",
            "1".repeat(64),
            "configured-language-clarity-rubric-v2",
            "2".repeat(64),
            "configurable-evaluator-v1",
            "3".repeat(64),
            "gpt-oss-20b-local-v1",
            "4".repeat(64),
            PushSemanticBatchSanitizer.VERSION,
            "content-only-v1",
            PushSemanticResolvedInferenceManifest.resolve(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                ModelConfiguration.DEFAULT
            )
        );
    }

    private static PushSemanticBatchVersions numericConfigurableVersions() {
        return new PushSemanticBatchVersions(
            "configurable-profile-v1",
            "configured-language-clarity-prompt-v7",
            "1".repeat(64),
            "configured-language-clarity-rubric-v2",
            "2".repeat(64),
            OutputConfiguration.NUMERIC_SCHEMA_VERSION,
            "3".repeat(64),
            "gpt-oss-20b-local-v1",
            "4".repeat(64),
            PushSemanticBatchSanitizer.VERSION,
            "content-only-v1",
            PushSemanticResolvedInferenceManifest.resolve(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                ModelConfiguration.DEFAULT
            )
        );
    }

    private static PushSemanticBatchVersions cacheableVersions() {
        return new PushSemanticBatchVersions(
            "push-content-v1",
            "stored-prompt:CLAIM_EXTRACT:1",
            sha256("Check only the configured language-clarity rule."),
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

    private static String rawConfigurableProviderEnvelope() {
        return """
            {
              "model":"gpt-oss:20b",
              "created_at":"2026-07-29T04:00:30Z",
              "message":{
                "role":"assistant",
                "content":"{\\"results\\":[{\\"outcome\\":\\"COMPLIANT\\",\\"reasonCode\\":\\"RULE_COMPLIANT\\",\\"evidence\\":null,\\"rationaleCode\\":null,\\"abstainReason\\":null}]}",
                "thinking":"private-reasoning-sentinel"
              },
              "done_reason":"stop",
              "done":true,
              "total_duration":10,
              "load_duration":1,
              "prompt_eval_count":7,
              "prompt_eval_duration":2,
              "eval_count":3,
              "eval_duration":4
            }
            """;
    }

    private static String rawNumericPerfectScoreEnvelope() {
        return """
            {
              "model":"gpt-oss:20b",
              "created_at":"2026-07-29T04:00:30Z",
              "message":{
                "role":"assistant",
                "content":"{\\\"results\\\":[{\\\"score\\\":1,\\\"reason\\\":\\\"Критерий полностью соблюдён\\\",\\\"evidence\\\":[{\\\"field\\\":\\\"title\\\",\\\"quote\\\":\\\"private\\\",\\\"occurrence\\\":1}]}]}",
                "thinking":"private-reasoning-sentinel"
              },
              "done_reason":"stop",
              "done":true,
              "total_duration":10,
              "load_duration":1,
              "prompt_eval_count":7,
              "prompt_eval_duration":2,
              "eval_count":3,
              "eval_duration":4
            }
            """;
    }

    private static PushSemanticTaskContractRegistry taskContracts() {
        return new PushSemanticTaskContractRegistry(
            new PushSemanticRubricRegistry(),
            new PushSemanticOutputSchemaRegistry()
        );
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(
                    value.getBytes(StandardCharsets.UTF_8)
                )
            );
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private static UUID id(String prefix, int value) {
        return UUID.fromString(
            prefix + "-0000-0000-0000-"
                + "%012d".formatted(value)
        );
    }
}
