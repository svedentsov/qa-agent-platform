package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.scoring.PushSoftScoringPort;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushScoreExplanationPort
    .ScoreAggregate;
import com.svedentsov.qa.pushquality.application.PushScoreExplanationPort
    .SemanticAttemptBinding;
import com.svedentsov.qa.pushquality.application
    .PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction;
import com.svedentsov.qa.pushquality.application.port.evaluation
    .PushRunRepositoryPort;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .BatchDecisionPolicySource;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .BatchDecisionProvenance;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
    .Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.*;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.*;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.*;

import com.svedentsov.qa.pushquality.domain.PushScoreExplanationContracts
    .DecisionPolicyOutcomeSummary;
import com.svedentsov.qa.pushquality.domain.PushScoreExplanationContracts
    .TraceContentState;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .ClaimExtractOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .ClaimItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
    .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
    .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
    .SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
    .SemanticTaskType;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;

import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.LLM_TRACE_READ;
import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.DECISION_POLICY_SNAPSHOT_VERSION;

import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.migratedCurrentBehaviorDecisionPolicy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class PushScoreExplanationServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "038c43ce-ce1a-4edd-9b4d-a035009f1a4f"
    );
    private static final UUID RUN_ID = UUID.fromString(
        "fe27011f-aaaf-4f61-9641-e084c32cd4cd"
    );
    private static final UUID SOURCE_RUN_ID = UUID.fromString(
        "e0505895-90c1-494f-b850-0d2afffc318f"
    );
    private static final UUID ROW_ID = UUID.fromString(
        "3af23d5c-f6e5-4b5c-9370-b157e8e39822"
    );
    private static final UUID ROW_EVALUATION_ID = UUID.fromString(
        "a3a2f728-eae9-4d47-89b6-f58ec836731b"
    );
    private static final UUID ATTEMPT_ID = UUID.fromString(
        "44d9c3b0-fc02-4e2e-ad17-f9a8fc2ea64a"
    );
    private static final Instant NOW = Instant.parse(
        "2026-08-03T12:00:00Z"
    );

    @Test
    void canonicalV1RetainsTheFullGenericEvaluatorAggregate() {
        Fixture fixture = fixture();
        when(fixture.explanations.aggregate(PROJECT_ID, RUN_ID))
            .thenReturn(Mono.just(evaluatorAggregate()));

        StepVerifier.create(fixture.service.explain(RUN_ID))
            .assertNext(result -> {
                assertThat(result.contractVersion())
                    .isEqualTo("push-score-explanation-v1");
                assertThat(result.totalScore())
                    .isEqualByComparingTo("62.500");
                assertThat(result.dimensions())
                    .extracting(dimension -> dimension.code())
                    .containsExactly(
                        "clarity",
                        "brevity",
                        "checkFriendlyLanguage"
                    );
                assertThat(result.semanticUsage().attemptCount())
                    .isEqualTo(4);
                assertThat(result.semanticUsage().completedAttemptCount())
                    .isEqualTo(3);
                assertThat(result.llmTraceAccess()).isTrue();
            })
            .verifyComplete();
    }

    @Test
    void scoreExplanationRedactsTraceCapabilityWithoutDedicatedPermission() {
        Fixture fixture = fixture();
        when(fixture.permissions.can(LLM_TRACE_READ))
            .thenReturn(Mono.just(false));

        StepVerifier.create(fixture.service.explain(RUN_ID))
            .assertNext(result ->
                assertThat(result.llmTraceAccess()).isFalse()
            )
            .verifyComplete();
    }

    @Test
    void semanticExchangeFailsBeforeReadingAttemptWithoutTracePermission() {
        Fixture fixture = fixture();
        when(fixture.permissions.require(LLM_TRACE_READ))
            .thenReturn(Mono.error(new AccessDeniedException(
                "LLM trace permission required"
            )));

        StepVerifier.create(fixture.service.exchange(
                RUN_ID, ROW_ID, ROW_EVALUATION_ID, ATTEMPT_ID
            ))
            .expectError(AccessDeniedException.class)
            .verify();
        verify(fixture.explanations, never()).findAttempt(
            PROJECT_ID, RUN_ID, ROW_ID, ROW_EVALUATION_ID, ATTEMPT_ID
        );
    }

    @Test
    void aggregateWithoutEvaluatorDimensionKeepsItsStoredDimensions() {
        Fixture fixture = fixture();
        StepVerifier.create(fixture.service.explain(RUN_ID))
            .assertNext(result -> {
                assertThat(result.contractVersion())
                    .isEqualTo("push-score-explanation-v1");
                assertThat(result.dimensions())
                    .extracting(dimension -> dimension.code())
                    .containsExactly("clarity", "brevity");
            })
            .verifyComplete();
    }

    @Test
    void numericExplanationUsesFrozenFormulaAndEvaluatorCellCoverage() {
        Fixture fixture = fixture();
        when(fixture.explanations.aggregate(PROJECT_ID, RUN_ID))
            .thenReturn(Mono.just(numericAggregate()));

        StepVerifier.create(fixture.service.explain(RUN_ID))
            .assertNext(result -> {
                assertThat(result.contractVersion())
                    .isEqualTo("push-score-explanation-v2");
                assertThat(result.totalScore())
                    .isEqualByComparingTo("70");
                assertThat(result.recomputedTotalScore())
                    .isEqualByComparingTo("70");
                assertThat(result.totalsMatch()).isTrue();
                assertThat(result.formulaCode())
                    .isEqualTo("push-weighted-group-score-v1");
                assertThat(result.numericScore()).isNotNull();
                assertThat(result.numericScore().scoreState())
                    .isEqualTo("INCOMPLETE");
                assertThat(result.numericScore().coverage())
                    .isEqualByComparingTo("0.5");
                assertThat(result.numericScore().failedWeight())
                    .isEqualByComparingTo("0.5");
                assertThat(result.numericScore().groups())
                    .singleElement()
                    .satisfies(group -> {
                        assertThat(group.groupId())
                            .isEqualTo("QUALITY");
                        assertThat(group.configuredWeightPercent())
                            .isEqualTo(100);
                        assertThat(group.weightedContribution())
                            .isEqualByComparingTo("0.7");
                    });
            })
            .verifyComplete();
    }

    @Test
    void policyExplanationExposesBoundedRowAndBatchProvenance() {
        Fixture fixture = fixture();
        when(fixture.explanations.aggregate(PROJECT_ID, RUN_ID))
            .thenReturn(Mono.just(policyAggregate()));

        StepVerifier.create(fixture.service.explain(RUN_ID))
            .assertNext(result -> {
                assertThat(result.versionsConsistent()).isTrue();
                assertThat(result.decisionPolicyVersion())
                    .isEqualTo("push-score-decision-policy-v1");
                assertThat(result.decisionPolicyDigest())
                    .isEqualTo("d".repeat(64));
                assertThat(result.decisionPolicyOutcomeSummary())
                    .isNotNull()
                    .satisfies(summary -> {
                        assertThat(summary.persistedRowOutcomeCount())
                            .isEqualTo(2);
                        assertThat(summary.decisionSourceCounts())
                            .containsEntry("SCORE_BAND", 2);
                    });
                assertThat(result.batchDecisionPolicyOutcome())
                    .isNotNull()
                    .satisfies(outcome -> {
                        assertThat(outcome.policySnapshotVersion())
                            .isEqualTo(
                                DECISION_POLICY_SNAPSHOT_VERSION
                            );
                        assertThat(outcome.policyVerdict())
                            .isEqualTo(Verdict.REVIEW);
                        assertThat(outcome.decisionSources())
                            .containsExactly(
                                BatchDecisionPolicySource
                                    .WORST_ROW_VERDICT
                            );
                    });
            })
            .verifyComplete();
    }

    @Test
    void resolvesAttemptForEveryProjectAuthorizedUser() {
        Fixture fixture = fixture();
        when(fixture.explanations.findAttempt(
            PROJECT_ID,
            RUN_ID,
            ROW_ID,
            ROW_EVALUATION_ID,
            ATTEMPT_ID
        )).thenReturn(Mono.empty());

        StepVerifier.create(fixture.service.exchange(
                RUN_ID,
                ROW_ID,
                ROW_EVALUATION_ID,
                ATTEMPT_ID
            ))
            .expectError(com.svedentsov.qa.shared.exception
                .NotFoundException.class)
            .verify();

        verify(fixture.explanations).findAttempt(
            PROJECT_ID,
            RUN_ID,
            ROW_ID,
            ROW_EVALUATION_ID,
            ATTEMPT_ID
        );
        verify(fixture.batchReader, never()).read(
            org.mockito.ArgumentMatchers.any()
        );
    }

    @Test
    void returnsStoredExchangeForHistoricalRouteAfterArtifactsExpire() {
        Fixture fixture = fixture();
        UUID batchId = UUID.fromString(
            "2acc76f8-a14f-485b-a776-c785add93290"
        );
        UUID executionId = UUID.fromString(
            "5026bfac-11a4-41ee-9991-96b5dcf69715"
        );
        when(fixture.explanations.findAttempt(
            PROJECT_ID,
            RUN_ID,
            ROW_ID,
            ROW_EVALUATION_ID,
            ATTEMPT_ID
        )).thenReturn(Mono.just(new SemanticAttemptBinding(
            PROJECT_ID,
            RUN_ID,
            ROW_ID,
            ROW_EVALUATION_ID,
            ATTEMPT_ID,
            batchId,
            SOURCE_RUN_ID,
            "QUALITY_TASK",
            1,
            "COMPLETED",
            null,
            executionId,
            UUID.randomUUID(),
            "a".repeat(64),
            "EXPIRED",
            NOW.minusSeconds(1),
            NOW.minusSeconds(30),
            NOW.minusSeconds(20)
        )));

        String storedRequest = "[system]\nold\n\n[user]\nrow";
        String storedResponse = "{\"verdict\":\"BLOCK\"}";
        when(fixture.llmExchanges.find(
            PROJECT_ID,
            SOURCE_RUN_ID,
            batchId,
            executionId
        )).thenReturn(Mono.just(new PushSemanticLlmExchangePort.Exchange(
            executionId,
            PROJECT_ID,
            SOURCE_RUN_ID,
            batchId,
            "QUALITY_TASK",
            null,
            "gpt-oss-20b",
            "prompt-v1",
            storedRequest,
            storedResponse,
            null,
            false,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null
        )));

        StepVerifier.create(fixture.service.exchange(
                RUN_ID,
                ROW_ID,
                ROW_EVALUATION_ID,
                ATTEMPT_ID
            ))
            .assertNext(exchange -> {
                assertThat(exchange.runId()).isEqualTo(RUN_ID);
                assertThat(exchange.requestState())
                    .isEqualTo(TraceContentState.EXPIRED);
                assertThat(exchange.responseState())
                    .isEqualTo(TraceContentState.EXPIRED);
                assertThat(exchange.request()).isNull();
                assertThat(exchange.response()).isNull();
                assertThat(exchange.llmRequestText())
                    .isEqualTo(storedRequest);
                assertThat(exchange.llmResponseText())
                    .isEqualTo(storedResponse);
                assertThat(exchange.rawProviderResponseStored()).isFalse();
                assertThat(exchange.reasoningStored()).isFalse();
            })
            .verifyComplete();

        verify(fixture.llmExchanges).find(
            PROJECT_ID,
            SOURCE_RUN_ID,
            batchId,
            executionId
        );
        verify(fixture.llmExchanges, never()).find(
            PROJECT_ID,
            RUN_ID,
            batchId,
            executionId
        );

        verify(fixture.batches, never()).loadBatchAccess(
            PROJECT_ID,
            batchId
        );
    }

    @Test
    void displaysARecordedExactRequestForCompositeEvaluatorLineage() {
        Fixture fixture = fixture();
        UUID batchId = UUID.fromString(
            "2acc76f8-a14f-485b-a776-c785add93290"
        );
        UUID executionId = UUID.fromString(
            "5026bfac-11a4-41ee-9991-96b5dcf69715"
        );
        var frozenInference = PushSemanticResolvedInferenceManifest.resolve(
            SemanticTaskType.CLAIM_EXTRACT,
            null
        );
        PushSemanticBatchVersions versions = new PushSemanticBatchVersions(
            "push-content-v1",
            "evaluator-set:" + "a".repeat(64),
            "b".repeat(64),
            "claim-extract-rubric-v16",
            "c".repeat(64),
            "claim-extract-v1",
            "d".repeat(64),
            "model-cap-v1",
            "e".repeat(64),
            "sanitizer-v1",
            "reference-v1",
            frozenInference
        );
        SemanticTaskInput input = new ContentTaskInput(
            SemanticTaskType.CLAIM_EXTRACT,
            List.of(new SemanticContentItem(
                "item-1",
                "f".repeat(64),
                "Заголовок",
                "Описание",
                List.of()
            ))
        );
        var contracts = new PushSemanticTaskContractRegistry(
            new PushSemanticRubricRegistry(),
            new PushSemanticOutputSchemaRegistry()
        );
        var prompts = new PushSemanticPromptEnvelopeFactory(contracts);
        String storedPrompt = "Точный сохранённый промпт проверки.";
        ProfileTaskInstruction instruction = new ProfileTaskInstruction(
            SemanticTaskType.CLAIM_EXTRACT,
            versions.promptVersion(),
            storedPrompt,
            versions.promptDigest()
        );
        var actualRequest = new PushSemanticProviderRequestFactory(
            prompts,
            new PushSemanticLlmRequestSecurityGuard(contracts, prompts)
        ).create(executionId, input, instruction, 1, frozenInference);
        PushSemanticBatchAccess access = mock(
            PushSemanticBatchAccess.class
        );
        PrivateSemanticBatch batch = mock(PrivateSemanticBatch.class);
        when(access.projectId()).thenReturn(PROJECT_ID);
        when(access.runId()).thenReturn(RUN_ID);
        when(access.semanticBatchId()).thenReturn(batchId);
        when(access.taskType()).thenReturn(
            SemanticTaskType.CLAIM_EXTRACT
        );
        when(access.versions()).thenReturn(versions);
        when(batch.taskInput()).thenReturn(input);
        when(fixture.explanations.findAttempt(
            PROJECT_ID,
            RUN_ID,
            ROW_ID,
            ROW_EVALUATION_ID,
            ATTEMPT_ID
        )).thenReturn(Mono.just(new SemanticAttemptBinding(
            PROJECT_ID,
            RUN_ID,
            ROW_ID,
            ROW_EVALUATION_ID,
            ATTEMPT_ID,
            batchId,
            RUN_ID,
            "CLAIM_EXTRACT",
            1,
            "COMPLETED",
            null,
            executionId,
            null,
            null,
            "READY",
            NOW.plusSeconds(3_600),
            NOW.minusSeconds(30),
            NOW.minusSeconds(20)
        )));
        when(fixture.batches.loadBatchAccess(PROJECT_ID, batchId))
            .thenReturn(Mono.just(access));
        when(fixture.batchReader.read(access)).thenReturn(Mono.just(batch));
        when(fixture.promptMaterials.resolveOptional(access, batch))
            .thenReturn(Mono.just(Optional.of(instruction)));
        when(fixture.requestFactory.canReconstructExactRequest(
            versions,
            SemanticTaskType.CLAIM_EXTRACT,
            instruction
        )).thenReturn(true);
        when(fixture.requestFactory.create(
            executionId,
            input,
            instruction,
            1,
            frozenInference
        ))
            .thenReturn(actualRequest);
        when(fixture.llmExchanges.find(
            PROJECT_ID,
            RUN_ID,
            batchId,
            executionId
        )).thenReturn(Mono.just(new PushSemanticLlmExchangePort.Exchange(
            executionId,
            PROJECT_ID,
            RUN_ID,
            batchId,
            "CLAIM_EXTRACT",
            actualRequest.requestOptions().provider().name(),
            actualRequest.requestOptions().modelName(),
            versions.promptVersion(),
            PushSemanticLlmExchangePort.visibleRequest(actualRequest),
            "{}",
            null, false, null, null, null, null, null, null,
            actualRequest.inferenceManifest(), null, null, null
        )));

        StepVerifier.create(fixture.service.exchange(
                RUN_ID,
                ROW_ID,
                ROW_EVALUATION_ID,
                ATTEMPT_ID
            ))
            .assertNext(exchange -> {
                assertThat(exchange.requestState())
                    .isEqualTo(TraceContentState.AVAILABLE);
                assertThat(exchange.request().messages())
                    .extracting(message -> message.role())
                    .containsExactly("system", "user");
                assertThat(exchange.request().body().path("model").asText())
                    .isEqualTo(actualRequest.requestOptions()
                        .modelName());
                assertThat(exchange.request().body().path("messages"))
                    .hasSize(2);
                assertThat(exchange.request().body().path("stream").asBoolean())
                    .isFalse();
                assertThat(exchange.responseState())
                    .isEqualTo(TraceContentState.NOT_PRODUCED);
                assertThat(exchange.response()).isNull();
                assertThat(exchange.llmRequestText()).isEqualTo(
                    PushSemanticLlmExchangePort.visibleRequest(
                        actualRequest
                    )
                );
                assertThat(exchange.llmResponseText()).isEqualTo("{}");
            })
            .verifyComplete();

        // Identical visible messages do not prove historical generation options.
        for (var historicalManifest : java.util.Arrays.asList(null,
            PushSemanticResolvedInferenceManifest.resolve(SemanticTaskType.CLAIM_EXTRACT,
                new com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration(
                    new java.math.BigDecimal("0.35"), 1280)))) {
            when(fixture.llmExchanges.find(PROJECT_ID, RUN_ID, batchId, executionId))
                .thenReturn(Mono.just(new PushSemanticLlmExchangePort.Exchange(
                    executionId, PROJECT_ID, RUN_ID, batchId, "CLAIM_EXTRACT",
                    actualRequest.requestOptions().provider().name(), actualRequest.requestOptions().modelName(),
                    versions.promptVersion(), PushSemanticLlmExchangePort.visibleRequest(actualRequest),
                    "{}", null, false, null, null, null, null, null, null, historicalManifest,
                    null, null, null)));
            StepVerifier.create(fixture.service.exchange(RUN_ID, ROW_ID, ROW_EVALUATION_ID, ATTEMPT_ID))
                .assertNext(exchange -> {
                    assertThat(exchange.requestState()).isNotEqualTo(TraceContentState.AVAILABLE);
                    assertThat(exchange.request()).isNull();
                    assertThat(exchange.llmRequestText()).isEqualTo(PushSemanticLlmExchangePort.visibleRequest(actualRequest));
                }).verifyComplete();
        }
    }

    @Test
    void keepsRecordedMessagesButDoesNotInventAnInexactRequestBody() {
        Fixture fixture = fixture();
        UUID batchId = UUID.fromString(
            "2acc76f8-a14f-485b-a776-c785add93290"
        );
        UUID executionId = UUID.fromString(
            "5026bfac-11a4-41ee-9991-96b5dcf69715"
        );
        PushSemanticBatchVersions versions = new PushSemanticBatchVersions(
            "push-content-v1",
            "evaluator-set:" + "a".repeat(64),
            "b".repeat(64),
            "claim-extract-rubric-v16",
            "c".repeat(64),
            "claim-extract-v1",
            "d".repeat(64),
            "model-cap-v1",
            "e".repeat(64),
            "sanitizer-v1",
            "reference-v1",
            null
        );
        SemanticTaskInput input = new ContentTaskInput(
            SemanticTaskType.CLAIM_EXTRACT,
            List.of(new SemanticContentItem(
                "item-1",
                "f".repeat(64),
                "Заголовок",
                "Описание",
                List.of()
            ))
        );
        ProfileTaskInstruction instruction = new ProfileTaskInstruction(
            SemanticTaskType.CLAIM_EXTRACT,
            versions.promptVersion(),
            "Сохранённая инструкция",
            versions.promptDigest()
        );
        PushSemanticBatchAccess access = mock(
            PushSemanticBatchAccess.class
        );
        PrivateSemanticBatch batch = mock(PrivateSemanticBatch.class);
        when(access.versions()).thenReturn(versions);
        when(batch.taskInput()).thenReturn(input);
        when(fixture.explanations.findAttempt(
            PROJECT_ID,
            RUN_ID,
            ROW_ID,
            ROW_EVALUATION_ID,
            ATTEMPT_ID
        )).thenReturn(Mono.just(new SemanticAttemptBinding(
            PROJECT_ID,
            RUN_ID,
            ROW_ID,
            ROW_EVALUATION_ID,
            ATTEMPT_ID,
            batchId,
            RUN_ID,
            "CLAIM_EXTRACT",
            1,
            "COMPLETED",
            null,
            executionId,
            null,
            null,
            "READY",
            NOW.plusSeconds(3_600),
            NOW.minusSeconds(30),
            NOW.minusSeconds(20)
        )));
        when(fixture.batches.loadBatchAccess(PROJECT_ID, batchId))
            .thenReturn(Mono.just(access));
        when(fixture.batchReader.read(access)).thenReturn(Mono.just(batch));
        when(fixture.promptMaterials.resolveOptional(access, batch))
            .thenReturn(Mono.just(Optional.of(instruction)));
        when(fixture.requestFactory.canReconstructExactRequest(
            versions,
            SemanticTaskType.CLAIM_EXTRACT,
            instruction
        )).thenReturn(false);
        String storedRequest = "[system]\nold\n\n[user]\nrow";
        when(fixture.llmExchanges.find(
            PROJECT_ID,
            RUN_ID,
            batchId,
            executionId
        )).thenReturn(Mono.just(new PushSemanticLlmExchangePort.Exchange(
            executionId,
            PROJECT_ID,
            RUN_ID,
            batchId,
            "CLAIM_EXTRACT",
            null,
            "gpt-oss-20b",
            versions.promptVersion(),
            storedRequest,
            "{}",
            null,
            false,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null
        )));

        StepVerifier.create(fixture.service.exchange(
                RUN_ID,
                ROW_ID,
                ROW_EVALUATION_ID,
                ATTEMPT_ID
            ))
            .assertNext(exchange -> {
                assertThat(exchange.requestState())
                    .isEqualTo(TraceContentState.UNAVAILABLE);
                assertThat(exchange.requestReasonCode()).isEqualTo(
                    "HISTORICAL_PROMPT_VERSION_UNAVAILABLE"
                );
                assertThat(exchange.request()).isNull();
                assertThat(exchange.llmRequestText())
                    .isEqualTo(storedRequest);
                assertThat(exchange.responseState())
                    .isEqualTo(TraceContentState.NOT_PRODUCED);
                assertThat(exchange.response()).isNull();
                assertThat(exchange.llmResponseText()).isEqualTo("{}");
            })
            .verifyComplete();

        verify(fixture.requestFactory, never()).create(
            executionId,
            input,
            instruction,
            1,
            null
        );
    }

    @Test
    void doesNotReconstructRequestWhenExactExchangeWasNotRecorded() {
        Fixture fixture = fixture();
        UUID batchId = UUID.fromString(
            "2acc76f8-a14f-485b-a776-c785add93290"
        );
        UUID executionId = UUID.fromString(
            "5026bfac-11a4-41ee-9991-96b5dcf69715"
        );
        PushSemanticBatchVersions versions = new PushSemanticBatchVersions(
            "push-content-v1",
            "claim-extract-prompt-v16",
            "a".repeat(64),
            "claim-extract-rubric-v16",
            "b".repeat(64),
            "claim-extract-v1",
            "c".repeat(64),
            "model-cap-v1",
            "d".repeat(64),
            "sanitizer-v1",
            "reference-v1",
            null
        );
        PushSemanticBatchAccess access = mock(
            PushSemanticBatchAccess.class
        );
        PrivateSemanticBatch batch = mock(PrivateSemanticBatch.class);
        SemanticTaskInput input = new ContentTaskInput(
            SemanticTaskType.CLAIM_EXTRACT,
            List.of(new SemanticContentItem(
                "item-1",
                "e".repeat(64),
                "Заголовок",
                "Описание",
                List.of()
            ))
        );
        when(batch.taskInput()).thenReturn(input);
        when(access.versions()).thenReturn(versions);
        when(fixture.explanations.findAttempt(
            PROJECT_ID,
            RUN_ID,
            ROW_ID,
            ROW_EVALUATION_ID,
            ATTEMPT_ID
        )).thenReturn(Mono.just(new SemanticAttemptBinding(
            PROJECT_ID,
            RUN_ID,
            ROW_ID,
            ROW_EVALUATION_ID,
            ATTEMPT_ID,
            batchId,
            RUN_ID,
            "CLAIM_EXTRACT",
            1,
            "COMPLETED",
            null,
            executionId,
            null,
            null,
            "READY",
            NOW.plusSeconds(3_600),
            NOW.minusSeconds(30),
            NOW.minusSeconds(20)
        )));
        when(fixture.batches.loadBatchAccess(PROJECT_ID, batchId))
            .thenReturn(Mono.just(access));
        when(fixture.batchReader.read(access)).thenReturn(Mono.just(batch));
        when(fixture.promptMaterials.resolveOptional(access, batch))
            .thenReturn(Mono.just(Optional.empty()));
        when(fixture.requestFactory.canReconstructExactRequest(
            versions,
            SemanticTaskType.CLAIM_EXTRACT,
            null
        )).thenReturn(false);

        StepVerifier.create(fixture.service.exchange(
                RUN_ID,
                ROW_ID,
                ROW_EVALUATION_ID,
                ATTEMPT_ID
            ))
            .assertNext(exchange -> {
                assertThat(exchange.requestState())
                    .isEqualTo(TraceContentState.UNAVAILABLE);
                assertThat(exchange.requestReasonCode()).isEqualTo(
                    "EXACT_LLM_REQUEST_NOT_RECORDED"
                );
                assertThat(exchange.request()).isNull();
                assertThat(exchange.responseState())
                    .isEqualTo(TraceContentState.NOT_PRODUCED);
            })
            .verifyComplete();

        verify(fixture.requestFactory, never()).create(
            executionId,
            input,
            null,
            1,
            null
        );
        verify(fixture.batchReader, never()).read(access);
    }

    @Test
    void propagatesStoredExchangeRepositoryFailure() {
        Fixture fixture = fixture();
        UUID batchId = UUID.fromString(
            "2acc76f8-a14f-485b-a776-c785add93290"
        );
        UUID executionId = UUID.fromString(
            "5026bfac-11a4-41ee-9991-96b5dcf69715"
        );
        when(fixture.explanations.findAttempt(
            PROJECT_ID,
            RUN_ID,
            ROW_ID,
            ROW_EVALUATION_ID,
            ATTEMPT_ID
        )).thenReturn(Mono.just(new SemanticAttemptBinding(
            PROJECT_ID,
            RUN_ID,
            ROW_ID,
            ROW_EVALUATION_ID,
            ATTEMPT_ID,
            batchId,
            RUN_ID,
            "CLAIM_EXTRACT",
            1,
            "COMPLETED",
            null,
            executionId,
            null,
            null,
            "READY",
            NOW.plusSeconds(3_600),
            NOW.minusSeconds(30),
            NOW.minusSeconds(20)
        )));
        when(fixture.llmExchanges.find(
            PROJECT_ID,
            RUN_ID,
            batchId,
            executionId
        )).thenReturn(Mono.error(new IllegalStateException("db down")));

        StepVerifier.create(fixture.service.exchange(
                RUN_ID,
                ROW_ID,
                ROW_EVALUATION_ID,
                ATTEMPT_ID
            ))
            .expectErrorMatches(error -> error instanceof IllegalStateException
                && "db down".equals(error.getMessage()))
            .verify();

        verify(fixture.batches, never()).loadBatchAccess(
            PROJECT_ID,
            batchId
        );
    }

    @Test
    void marksExactResponseMissingWhenOnlyNormalizedResponseExists() {
        Fixture fixture = fixture();
        UUID batchId = UUID.fromString(
            "2acc76f8-a14f-485b-a776-c785add93290"
        );
        UUID executionId = UUID.fromString(
            "5026bfac-11a4-41ee-9991-96b5dcf69715"
        );
        UUID resultId = UUID.fromString(
            "ef833a5f-625b-4f04-8859-78bcba82d420"
        );
        String outputFingerprint = "a".repeat(64);
        PushSemanticBatchAccess access = mock(
            PushSemanticBatchAccess.class
        );
        ClaimExtractOutput output = new ClaimExtractOutput(
            "claim-extract-v1",
            List.of(new ClaimItemResult(
                "item-1",
                "b".repeat(64),
                ItemResultStatus.NO_FINDINGS,
                List.of(),
                null
            ))
        );
        when(fixture.explanations.findAttempt(
            PROJECT_ID,
            RUN_ID,
            ROW_ID,
            ROW_EVALUATION_ID,
            ATTEMPT_ID
        )).thenReturn(Mono.just(new SemanticAttemptBinding(
            PROJECT_ID,
            RUN_ID,
            ROW_ID,
            ROW_EVALUATION_ID,
            ATTEMPT_ID,
            batchId,
            RUN_ID,
            "CLAIM_EXTRACT",
            1,
            "COMPLETED",
            null,
            executionId,
            resultId,
            outputFingerprint,
            "READY",
            NOW.plusSeconds(3_600),
            NOW.minusSeconds(30),
            NOW.minusSeconds(20)
        )));
        when(fixture.batches.loadBatchAccess(PROJECT_ID, batchId))
            .thenReturn(Mono.just(access));
        when(fixture.resultReader.read(
            access,
            resultId,
            executionId,
            ATTEMPT_ID,
            outputFingerprint
        )).thenReturn(Mono.just(output));

        StepVerifier.create(fixture.service.exchange(
                RUN_ID,
                ROW_ID,
                ROW_EVALUATION_ID,
                ATTEMPT_ID
            ))
            .assertNext(exchange -> {
                assertThat(exchange.requestState())
                    .isEqualTo(TraceContentState.UNAVAILABLE);
                assertThat(exchange.request()).isNull();
                assertThat(exchange.responseState())
                    .isEqualTo(TraceContentState.AVAILABLE);
                assertThat(exchange.response()).isNotNull();
                assertThat(exchange.llmResponseText()).isNull();
                assertThat(exchange.llmResponseUnavailableReason())
                    .isEqualTo("EXACT_LLM_RESPONSE_NOT_RECORDED");
            })
            .verifyComplete();
    }

    private static Fixture fixture() {
        PushProjectScopeAuthorizer authorizer = mock(
            PushProjectScopeAuthorizer.class
        );
        PushPermissionPort permissions = mock(
            PushPermissionPort.class
        );
        PushRunRepositoryPort runs = mock(PushRunRepositoryPort.class);
        PushScoreExplanationPort explanations = mock(
            PushScoreExplanationPort.class
        );
        PushSoftScoringPort scoring = mock(PushSoftScoringPort.class);
        PushSemanticBatchService batches = mock(
            PushSemanticBatchService.class
        );
        PushSemanticBatchReadPort batchReader = mock(
            PushSemanticBatchReadPort.class
        );
        PushSemanticStageResultReadPort resultReader = mock(
            PushSemanticStageResultReadPort.class
        );
        PushProfileRunPromptMaterialResolver promptMaterials = mock(
            PushProfileRunPromptMaterialResolver.class
        );
        PushSemanticProviderRequestFactory requestFactory = mock(
            PushSemanticProviderRequestFactory.class
        );
        PushSemanticLlmExchangePort llmExchanges = mock(
            PushSemanticLlmExchangePort.class
        );
        Run run = mock(Run.class);
        when(run.id()).thenReturn(RUN_ID);
        when(run.projectId()).thenReturn(PROJECT_ID);
        when(runs.findById(RUN_ID)).thenReturn(Mono.just(run));
        when(authorizer.requireProjectAccess(PROJECT_ID)).thenReturn(
            Mono.just(mock(PushActor.class))
        );
        when(permissions.can(LLM_TRACE_READ)).thenReturn(
            Mono.just(true)
        );
        when(permissions.require(LLM_TRACE_READ)).thenReturn(
            Mono.empty()
        );
        when(explanations.aggregate(PROJECT_ID, RUN_ID)).thenReturn(
            Mono.just(baseAggregate())
        );
        when(llmExchanges.find(
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any()
        )).thenReturn(Mono.empty());
        PushScoreExplanationService service = new PushScoreExplanationService(
            authorizer,
            permissions,
            runs,
            explanations,
            scoring,
            batches,
            batchReader,
            resultReader,
            promptMaterials,
            requestFactory,
            llmExchanges,
            new ObjectMapper(),
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
        return new Fixture(
            service,
            authorizer,
            permissions,
            explanations,
            scoring,
            batches,
            batchReader,
            resultReader,
            promptMaterials,
            requestFactory,
            llmExchanges
        );
    }

    private static Map<String, BigDecimal> weights() {
        Map<String, BigDecimal> result = new LinkedHashMap<>();
        result.put("clarity", BigDecimal.valueOf(25));
        result.put("brevity", BigDecimal.valueOf(20));
        result.put("checkFriendlyLanguage", BigDecimal.valueOf(20));
        return result;
    }

    private static ScoreAggregate baseAggregate() {
        Map<String, BigDecimal> baseWeights = new LinkedHashMap<>();
        baseWeights.put("clarity", BigDecimal.valueOf(25));
        baseWeights.put("brevity", BigDecimal.valueOf(20));
        return new ScoreAggregate(
            RUN_ID,
            PROJECT_ID,
            "COMPLETED",
            new BigDecimal("62.500"),
            "REVIEW",
            3,
            1,
            2,
            new BigDecimal("125.000"),
            new BigDecimal("50.000"),
            new BigDecimal("75.000"),
            Map.of("PASS", 0, "WARN", 1, "REVIEW", 1, "BLOCK", 0),
            Map.of(
                "clarity", new BigDecimal("80.000"),
                "brevity", new BigDecimal("50.000")
            ),
            baseWeights,
            Map.of(
                "clarity", new BigDecimal("19.750"),
                "brevity", new BigDecimal("10.000")
            ),
            "push-soft-score-v2",
            "push-verdict-thresholds-v1",
            "push-hard-gate-policy-v1",
            true,
            4,
            3,
            120,
            40,
            900
        );
    }

    private static ScoreAggregate evaluatorAggregate() {
        ScoreAggregate base = baseAggregate();
        return new ScoreAggregate(
            base.runId(),
            base.projectId(),
            base.runStatus(),
            base.storedTotalScore(),
            base.verdict(),
            base.totalRowCount(),
            base.partialFailureCount(),
            base.includedRowCount(),
            base.scoreSum(),
            base.minimumRowScore(),
            base.maximumRowScore(),
            base.verdictCounts(),
            Map.of(
                "clarity", new BigDecimal("80.000"),
                "brevity", new BigDecimal("50.000"),
                "checkFriendlyLanguage", new BigDecimal("88.889")
            ),
            weights(),
            Map.of(
                "clarity", new BigDecimal("19.750"),
                "brevity", new BigDecimal("10.000"),
                "checkFriendlyLanguage", new BigDecimal("17.778")
            ),
            base.scoreDefinitionVersion(),
            base.thresholdVersion(),
            base.hardGatePolicyVersion(),
            base.versionsConsistent(),
            base.semanticAttemptCount(),
            base.completedSemanticAttemptCount(),
            base.inputTokens(),
            base.outputTokens(),
            base.latencyMillis()
        );
    }

    private static ScoreAggregate numericAggregate() {
        String digest = "f".repeat(64);
        ScoreFormulaSnapshot formula = new ScoreFormulaSnapshot(
            "push-profile-score-formula-snapshot-v1",
            "push-weighted-group-score-v1",
            new ScoreFormulaDefinition(
                "push-profile-score-formula-v2",
                Reducer.WEIGHTED_MEAN,
                List.of(new ScoreGroup(
                    "QUALITY", "Quality", 100, 0, GroupAggregation.AVERAGE,
                    true,
                    null
                )),
                List.of(new EvaluatorWeight(
                    "CHECK_QUALITY",
                    UUID.fromString(
                        "00000000-0000-0000-0000-000000000011"
                    ),
                    "QUALITY",
                    100,
                    EvaluatorAggregation.AVERAGE,
                    true,
                    null
                )),
                MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
                new BigDecimal("0.75"),
                List.of(new DisplayBand(
                    "GOOD",
                    "Good",
                    BigDecimal.ZERO,
                    BigDecimal.ONE,
                    "quality-good"
                )),
                new RoundingPolicy(
                    DisplayRoundingMode.HALF_UP,
                    1
                ),
                List.of()
            ),
            digest
        );
        AuditScoreSnapshot audit = new AuditScoreSnapshot(
            "push-audit-score-formula-result-v1",
            "push-weighted-group-score-v1",
            digest,
            ScoreState.INCOMPLETE,
            new BigDecimal("0.7"),
            new BigDecimal("0.5"),
            BigDecimal.ONE,
            BigDecimal.ONE,
            new BigDecimal("0.5"),
            new BigDecimal("0.5"),
            BigDecimal.ZERO,
            new BigDecimal("70"),
            null,
            2,
            2,
            1,
            0,
            List.of(new AuditGroupScore(
                "QUALITY",
                100,
                new BigDecimal("0.7"),
                new BigDecimal("0.5"),
                BigDecimal.ONE,
                new BigDecimal("0.5"),
                new BigDecimal("0.5"),
                BigDecimal.ZERO,
                2
            )),
            Map.of()
        );
        ScoreAggregate base = baseAggregate();
        return new ScoreAggregate(
            base.runId(),
            base.projectId(),
            base.runStatus(),
            new BigDecimal("70"),
            "REVIEW",
            2,
            1,
            2,
            new BigDecimal("140"),
            new BigDecimal("60"),
            new BigDecimal("80"),
            base.verdictCounts(),
            Map.of(),
            Map.of(),
            Map.of(),
            formula.definition().schemaVersion(),
            base.thresholdVersion(),
            base.hardGatePolicyVersion(),
            true,
            base.semanticAttemptCount(),
            base.completedSemanticAttemptCount(),
            base.inputTokens(),
            base.outputTokens(),
            base.latencyMillis(),
            formula,
            audit
        );
    }

    private static ScoreAggregate policyAggregate() {
        ScoreAggregate numeric = numericAggregate();
        String policyDigest = "d".repeat(64);
        ScoreDecisionPolicySnapshot policy =
            new ScoreDecisionPolicySnapshot(
                DECISION_POLICY_SNAPSHOT_VERSION,
                migratedCurrentBehaviorDecisionPolicy(),
                policyDigest
            );
        DecisionPolicyOutcomeSummary rowSummary =
            new DecisionPolicyOutcomeSummary(
                2,
                0,
                Map.of("SCORE_BAND", 2),
                List.of()
            );
        BatchDecisionProvenance batch = new BatchDecisionProvenance(
            DECISION_POLICY_SNAPSHOT_VERSION,
            policyDigest,
            new BigDecimal("0.70"),
            BigDecimal.ZERO,
            Verdict.REVIEW,
            false,
            false,
            false,
            Verdict.REVIEW
        );
        return new ScoreAggregate(
            numeric.runId(),
            numeric.projectId(),
            numeric.runStatus(),
            numeric.storedTotalScore(),
            numeric.verdict(),
            numeric.totalRowCount(),
            numeric.partialFailureCount(),
            numeric.includedRowCount(),
            numeric.scoreSum(),
            numeric.minimumRowScore(),
            numeric.maximumRowScore(),
            numeric.verdictCounts(),
            numeric.dimensionAverages(),
            numeric.dimensionWeights(),
            numeric.dimensionContributions(),
            numeric.scoreDefinitionVersion(),
            DECISION_POLICY_SNAPSHOT_VERSION,
            "push-hard-gates-v1",
            true,
            numeric.semanticAttemptCount(),
            numeric.completedSemanticAttemptCount(),
            numeric.inputTokens(),
            numeric.outputTokens(),
            numeric.latencyMillis(),
            numeric.scoreFormula(),
            numeric.numericScoreSnapshot(),
            policy,
            rowSummary,
            batch
        );
    }

    private record Fixture(
        PushScoreExplanationService service,
        PushProjectScopeAuthorizer authorizer,
        PushPermissionPort permissions,
        PushScoreExplanationPort explanations,
        PushSoftScoringPort scoring,
        PushSemanticBatchService batches,
        PushSemanticBatchReadPort batchReader,
        PushSemanticStageResultReadPort resultReader,
        PushProfileRunPromptMaterialResolver promptMaterials,
        PushSemanticProviderRequestFactory requestFactory,
        PushSemanticLlmExchangePort llmExchanges
    ) {
    }
}
