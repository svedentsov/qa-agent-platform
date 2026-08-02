package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.pushquality.agent
        .PushMessageSemanticEvaluatorAgent;
import com.svedentsov.qa.pushquality.agent
        .PushSemanticExecutionApprovalGuard;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .EvaluationSubjectType;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .ExpectedReference;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentInvoker
        .Command;
import com.svedentsov.qa.pushquality.application
        .PushSemanticLlmRequestSecurityGuard.SecuredRequest;
import com.svedentsov.qa.pushquality.application
        .PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction;
import com.svedentsov.qa.pushquality.application
        .PushSemanticStageResultPort.StageResultWriteResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimExtractOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .PushSemanticTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushSemanticCacheContracts
        .SemanticTerminalOutcome;
import com.svedentsov.qa.pushquality.infrastructure
        .BoundedInMemoryPushSemanticCache;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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

    @Test
    void reauthorizesReadsCallsGuardsAndPersistsOneTypedStageResult() {
        ContentTaskInput input = input();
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
        SemanticBudgetLedgerPort budgetLedger = budgetLedger();
        when(approvalPort.requireActive(APPROVAL_ID, access))
                .thenReturn(Mono.empty());
        when(batches.loadBatchAccess(PROJECT_ID, BATCH_ID))
                .thenReturn(Mono.just(access));
        when(reader.read(access)).thenReturn(Mono.just(privateBatch));
        when(provider.execute(any(SecuredRequest.class)))
                .thenReturn(Mono.just(rawProviderEnvelope()));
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
                new PushSemanticExecutionApprovalGuard(approvalPort);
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
                access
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
                        "CLAIM_EXTRACT"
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
        ArgumentCaptor<ValidatedSemanticStageResultWrite> write =
                ArgumentCaptor.forClass(
                        ValidatedSemanticStageResultWrite.class
                );
        verify(stageResults).putIfAbsent(write.capture());
        assertThat(write.getValue().output().taskType())
                .isEqualTo(SemanticTaskType.CLAIM_EXTRACT);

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
    void sendsTheExactRunBoundProfileInstructionInsideTheServerEnvelope() {
        ContentTaskInput input = input();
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
                        SemanticTaskType.CLAIM_EXTRACT,
                        "profile-version:7",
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
        when(profilePrompts.resolve(access))
                .thenReturn(Mono.just(profileInstruction));
        when(provider.execute(any(SecuredRequest.class)))
                .thenReturn(Mono.just(rawProviderEnvelope()));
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
                new PushSemanticExecutionApprovalGuard(approvalPort);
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
                access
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
                .contains("E6_PROFILE_MARKER")
                .contains("<untrustedData.items[].title>")
                .contains("lower priority than the immutable server rubric")
                .doesNotContain("{{title}}")
                .doesNotContain("private-title-sentinel")
                .doesNotContain("private-description-sentinel");
        verify(profilePrompts).resolve(access);
    }

    @Test
    void persistsConfirmedUsageBeforeRejectingTruncatedEnvelope() {
        ContentTaskInput input = input();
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
                .thenReturn(Mono.just(rawProviderEnvelope().replace(
                        "\"done_reason\":\"stop\"",
                        "\"done_reason\":\"length\""
                )));
        PushSemanticExecutionApprovalGuard approvalGuard =
                new PushSemanticExecutionApprovalGuard(approvalPort);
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
                access
        )).block();

        AgentResult result = agent.execute(approved.context()).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.FAILURE);
        assertThat(result.details())
                .containsEntry(
                        "failureCode",
                        "SEMANTIC_PROVIDER_RESPONSE_REJECTED_"
                                + "GENERATION_LIMIT_REACHED"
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
    void exactValidatedCacheHitSkipsProviderAndCreatesNewStageResult() {
        ContentTaskInput input = input();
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
                new PushSemanticEvaluationFingerprintFactory();
        var fingerprint = fingerprints.create(access, input);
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
                    new PushSemanticExecutionApprovalGuard(approvalPort);
            PushMessageSemanticEvaluatorAgent agent = agent(
                    batches,
                    approvalGuard,
                    reader,
                    provider,
                    stageResults,
                    cache,
                    fingerprints
            );
            var approved = approvalGuard.authorize(new Command(
                    APPROVAL_ID,
                    EXECUTION_ID,
                    access,
                    SemanticCachePolicy.ALLOW_REUSE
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
            verify(stageResults).putIfAbsent(any(
                    ValidatedSemanticStageResultWrite.class
            ));
        }
    }

    @Test
    void revokedApprovalStopsBeforePrivateReadAndProviderCall() {
        ContentTaskInput input = input();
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
                new PushSemanticExecutionApprovalGuard(approvalPort);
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
                access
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
                null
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
                null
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
        return new PushMessageSemanticEvaluatorAgent(
                batches,
                approvals,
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
                new PushSemanticCacheService(
                        cache,
                        Clock.systemUTC()
                ),
                new PushSemanticEvaluationFingerprintFactory(),
                budgets,
                profilePrompts
        );
    }

    private static PushMessageSemanticEvaluatorAgent agent(
            PushSemanticBatchService batches,
            PushSemanticExecutionApprovalGuard approvals,
            PushSemanticBatchReadPort reader,
            PushSemanticProviderPort provider,
            PushSemanticStageResultPort stageResults,
            PushSemanticCacheService cache,
            PushSemanticEvaluationFingerprintFactory fingerprints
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
                budgetLedger()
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

    private static ContentTaskInput input() {
        return new ContentTaskInput(
                SemanticTaskType.CLAIM_EXTRACT,
                List.of(new SemanticContentItem(
                        "item-1",
                        CONTENT_HASH,
                        "ru-RU",
                        "PROMO",
                        "platform-v1",
                        "private-title-sentinel",
                        "private-description-sentinel",
                        List.of()
                ))
        );
    }

    private static PushSemanticBatchAccess access(
            ContentTaskInput input
    ) {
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
                versions(),
                Instant.parse("2026-07-30T04:00:00Z"),
                List.of(new ExpectedReference(
                        "item-1",
                        CONTENT_HASH,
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
                "gpt-oss-20b-ru-v1",
                "push-remediation-v1",
                PushSemanticBatchSanitizer.VERSION,
                "content-only-v1"
        );
    }

    private static String rawProviderEnvelope() {
        return """
                {
                  "model":"gpt-oss:20b",
                  "created_at":"2026-07-29T04:00:30Z",
                  "message":{
                    "role":"assistant",
                    "content":"{\\"schemaVersion\\":\\"claim-extract-v1\\",\\"results\\":[{\\"itemRef\\":\\"item-1\\",\\"contentHash\\":\\"%s\\",\\"status\\":\\"NO_FINDINGS\\",\\"claimCandidates\\":[],\\"abstainReason\\":null}]}",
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
                """.formatted(CONTENT_HASH);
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
