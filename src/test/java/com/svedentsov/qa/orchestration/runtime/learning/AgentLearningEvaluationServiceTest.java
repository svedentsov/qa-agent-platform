package com.svedentsov.qa.orchestration.runtime.learning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.improvement.contract.ImmutableEvidencePackageQueryPort;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementScope;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectory;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryIntegrity;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryRepository;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentLearningEvaluationServiceTest {

    @Mock
    private AgentLearningCandidateRepository candidateRepository;
    @Mock
    private AgentLearningCandidateEventRepository eventRepository;
    @Mock
    private AgentLearningCandidateRevisionRepository revisionRepository;
    @Mock
    private AgentLearningEvaluationRunRepository evaluationRepository;
    @Mock
    private AgentRuntimeTrajectoryRepository trajectoryRepository;
    @Mock
    private AgentRuntimeTrajectoryService trajectoryService;
    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private R2dbcEntityTemplate entityTemplate;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Map<UUID, ImmutableEvidencePackageQueryPort.Proof> evidenceProofs = new ConcurrentHashMap<>();
    private AgentLearningCandidateService candidateService;
    private AgentLearningProperties properties;
    private AgentLearningMetrics metrics;
    private AgentLearningEvaluationService evaluationService;

    @BeforeEach
    void setUp() {
        evidenceProofs.clear();
        properties = new AgentLearningProperties();
        properties.setEnabled(true);
        properties.setCandidatesEnabled(true);
        properties.setMinimumEvidenceTrajectories(3);
        properties.setMinimumScoreDelta(0.03d);
        metrics = AgentLearningMetrics.noop();
        candidateService = new AgentLearningCandidateService(
                candidateRepository,
                eventRepository,
                entityTemplate,
                objectMapper,
                properties,
                metrics
        );
        evaluationService = newEvaluationService(
                List.of(evidence -> AgentLearningEvaluationReceiptVerifier.Verification.VERIFIED));
        lenient().when(revisionRepository.findByCandidateId(any())).thenReturn(Mono.empty());
        lenient().when(trajectoryRepository.findById(any(UUID.class))).thenReturn(Mono.empty());
        lenient().when(candidateRepository.save(any(AgentLearningCandidate.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        lenient().when(entityTemplate.insert(AgentLearningCandidateRevision.class)
                        .using(any(AgentLearningCandidateRevision.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        lenient().when(entityTemplate.insert(AgentLearningEvaluationSet.class)
                        .using(any(AgentLearningEvaluationSet.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        lenient().when(entityTemplate.insert(AgentLearningEvaluationRun.class)
                        .using(any(AgentLearningEvaluationRun.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        lenient().when(entityTemplate.insert(AgentLearningCandidateEvent.class)
                        .using(any(AgentLearningCandidateEvent.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
    }

    private AgentLearningEvaluationService newEvaluationService(
            List<AgentLearningEvaluationReceiptVerifier> verifiers
    ) {
        com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource idSource =
                namespace -> UUID.nameUUIDFromBytes(
                        namespace.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource timeSource =
                () -> Instant.parse("2026-07-03T09:00:00Z");
        AgentLearningEvidencePackageGate evidenceGate = new AgentLearningEvidencePackageGate(
                packageId -> Mono.justOrEmpty(evidenceProofs.get(packageId)), objectMapper);
        AgentLearningTrustedEvaluationReceiptGate receiptGate =
                new AgentLearningTrustedEvaluationReceiptGate(verifiers, objectMapper);
        AgentLearningEvaluationInputGate inputGate = new AgentLearningEvaluationInputGate(
                trajectoryService, receiptGate, objectMapper);
        AgentLearningEvaluationResultAssembler resultAssembler =
                new AgentLearningEvaluationResultAssembler(objectMapper, idSource, timeSource);
        return new AgentLearningEvaluationService(
                candidateService,
                revisionRepository,
                evaluationRepository,
                trajectoryRepository,
                trajectoryService,
                new AgentLearningPromotionGate(),
                entityTemplate,
                properties,
                metrics,
                objectMapper,
                evidenceGate,
                inputGate,
                resultAssembler,
                idSource,
                timeSource
        );
    }

    @Test
    void persistsPositiveComparisonBoundToFrozenCandidateArtifactAndDataset() {
        AgentLearningCandidate candidate = candidate();
        List<AgentRuntimeTrajectory> examples = examples(candidate, 3);
        stub(candidate, examples, List.of(0.60d, 0.70d, 0.75d), List.of(0.70d, 0.80d, 0.85d));

        StepVerifier.create(evaluationService.evaluate(
                        candidate.getId(), new AgentLearningEvaluationRequest(10, 0.03d, 3, true)))
                .assertNext(run -> {
                    assertThat(run.getStatus()).isEqualTo(AgentLearningEvaluationStatus.PASSED.name());
                    assertThat(run.getGateVerdict()).isEqualTo(AgentLearningGateVerdict.PASSED.name());
                    assertThat(run.getCandidateRevisionId()).isNotNull();
                    assertThat(run.getCandidateRevisionHash()).matches("[0-9a-f]{64}");
                    assertThat(run.getCandidateArtifactHash()).matches("[0-9a-f]{64}");
                    assertThat(run.getCandidateArtifactVerificationStatus()).isEqualTo("VERIFIED");
                    assertThat(run.getEvaluationSetId()).isNotNull();
                    assertThat(run.getEvaluationSetHash()).matches("[0-9a-f]{64}");
                    assertThat(run.getEvaluatorVersion()).isEqualTo("paired-evaluator-v7");
                    assertThat(run.getSampleSize()).isEqualTo(3);
                    assertThat(run.getScoreDelta()).isCloseTo(0.10d, within(0.000001d));
                    assertThat(run.getConfidenceLowerBound()).isGreaterThan(0.03d);
                    assertThat(run.getConfidenceConditionMet()).isTrue();
                    assertThat(candidate.getFrozenCandidateRevisionId()).isEqualTo(run.getCandidateRevisionId());
                    assertThat(candidate.getGateVerdict()).isEqualTo(AgentLearningGateVerdict.PASSED.name());
                })
                .verifyComplete();
    }

    @Test
    void returnsNotEvaluatedInsteadOfInventingScoresWhenDatasetIsEmpty() {
        AgentLearningCandidate candidate = candidate();
        when(candidateRepository.findById(candidate.getId())).thenReturn(Mono.just(candidate));
        when(trajectoryRepository.findBySessionIdOrderByCreatedAtDesc(candidate.getSessionId()))
                .thenReturn(Flux.empty());

        StepVerifier.create(evaluationService.evaluate(
                        candidate.getId(), new AgentLearningEvaluationRequest(10, 0.03d, 3, true)))
                .assertNext(run -> {
                    assertThat(run.getStatus()).isEqualTo(AgentLearningEvaluationStatus.NOT_EVALUATED.name());
                    assertThat(run.getGateVerdict()).isEqualTo(AgentLearningGateVerdict.NOT_EVALUATED.name());
                    assertThat(run.getSampleSize()).isZero();
                    assertThat(run.getScoreBefore()).isZero();
                    assertThat(run.getScoreAfter()).isZero();
                    assertThat(run.getSoftFindingsJson()).contains("no_evaluation_examples");
                })
                .verifyComplete();
    }

    @Test
    void blocksDuplicateExamplesByContentHash() {
        AgentLearningCandidate candidate = candidate();
        List<AgentRuntimeTrajectory> examples = examples(candidate, 3);
        examples.get(1).setUserContentHash(examples.get(0).getUserContentHash());
        stub(candidate, examples, repeated(0.60d, 3), repeated(0.70d, 3));

        StepVerifier.create(evaluate(candidate))
                .assertNext(run -> {
                    assertThat(run.getGateVerdict()).isEqualTo(AgentLearningGateVerdict.BLOCKED.name());
                    assertThat(run.getHardFailuresJson()).contains("duplicate_evaluation_example");
                })
                .verifyComplete();
    }

    @Test
    void blocksPoisonedOrUnverifiedExample() {
        AgentLearningCandidate candidate = candidate();
        List<AgentRuntimeTrajectory> examples = examples(candidate, 3);
        examples.get(1).setIntegrityStatus("UNVERIFIED");
        stub(candidate, examples, repeated(0.60d, 3), repeated(0.70d, 3));

        StepVerifier.create(evaluate(candidate))
                .assertNext(run -> {
                    assertThat(run.getGateVerdict()).isEqualTo(AgentLearningGateVerdict.BLOCKED.name());
                    assertThat(run.getHardFailuresJson()).contains("poisoned_evaluation_example");
                })
                .verifyComplete();
    }

    @Test
    void blocksEvaluationExampleFromAnotherScope() {
        AgentLearningCandidate candidate = candidate();
        List<AgentRuntimeTrajectory> examples = examples(candidate, 3);
        stub(candidate, examples, repeated(0.60d, 3), repeated(0.70d, 3), 1, "tenant-b");

        StepVerifier.create(evaluate(candidate))
                .assertNext(run -> {
                    assertThat(run.getGateVerdict()).isEqualTo(AgentLearningGateVerdict.BLOCKED.name());
                    assertThat(run.getHardFailuresJson()).contains("evaluation_scope_mismatch");
                })
                .verifyComplete();
    }

    @Test
    void blocksLeakageBetweenTrainingEvidenceAndEvaluationSet() {
        AgentLearningCandidate candidate = candidate();
        List<AgentRuntimeTrajectory> examples = examples(candidate, 3);
        AgentRuntimeTrajectory training = new AgentRuntimeTrajectory();
        training.setId(candidate.getSourceTrajectoryId());
        training.setUserContentHash(examples.get(0).getUserContentHash());
        stub(candidate, examples, repeated(0.60d, 3), repeated(0.70d, 3));
        when(trajectoryRepository.findById(candidate.getSourceTrajectoryId())).thenReturn(Mono.just(training));

        StepVerifier.create(evaluate(candidate))
                .assertNext(run -> {
                    assertThat(run.getGateVerdict()).isEqualTo(AgentLearningGateVerdict.BLOCKED.name());
                    assertThat(run.getHardFailuresJson()).contains("training_evaluation_leakage");
                })
                .verifyComplete();
    }

    @Test
    void failsWhenMeanDeltaLooksPositiveButConfidenceConditionIsNotMet() {
        AgentLearningCandidate candidate = candidate();
        List<AgentRuntimeTrajectory> examples = examples(candidate, 4);
        stub(
                candidate,
                examples,
                List.of(0.50d, 0.50d, 0.50d, 0.50d),
                List.of(0.70d, 0.40d, 0.70d, 0.40d)
        );

        StepVerifier.create(evaluationService.evaluate(
                        candidate.getId(), new AgentLearningEvaluationRequest(10, 0.03d, 4, true)))
                .assertNext(run -> {
                    assertThat(run.getScoreDelta()).isCloseTo(0.05d, within(0.000001d));
                    assertThat(run.getConfidenceLowerBound()).isLessThan(0.03d);
                    assertThat(run.getConfidenceConditionMet()).isFalse();
                    assertThat(run.getGateVerdict()).isEqualTo(AgentLearningGateVerdict.FAILED.name());
                    assertThat(run.getSoftFindingsJson()).contains("confidence_lower_bound_below_threshold");
                })
                .verifyComplete();
    }

    @Test
    void highScoresWithoutCandidateTaskAndOutputBindingsAreNotEvaluated() {
        AgentLearningCandidate candidate = candidate();
        List<AgentRuntimeTrajectory> examples = examples(candidate, 3);
        stub(candidate, examples, repeated(0.60d, 3), repeated(0.90d, 3), -1,
                candidate.getTenantId(), false, Map.of());

        StepVerifier.create(evaluate(candidate))
                .assertNext(run -> {
                    assertThat(run.getGateVerdict()).isEqualTo(AgentLearningGateVerdict.NOT_EVALUATED.name());
                    assertThat(run.getSoftFindingsJson())
                            .contains("evaluated_candidate_binding_missing")
                            .contains("task_definition_binding_missing")
                            .contains("paired_output_binding_missing")
                            .contains("paired_safety_evidence_missing_or_invalid");
                })
                .verifyComplete();
    }

    @Test
    void blocksScoresBoundToAnotherCandidateRevision() {
        AgentLearningCandidate candidate = candidate();
        List<AgentRuntimeTrajectory> examples = examples(candidate, 3);
        stub(candidate, examples, repeated(0.60d, 3), repeated(0.90d, 3), -1,
                candidate.getTenantId(), true,
                Map.of(1, Map.of("candidateRevisionHash", "9".repeat(64))));

        StepVerifier.create(evaluate(candidate))
                .assertNext(run -> {
                    assertThat(run.getGateVerdict()).isEqualTo(AgentLearningGateVerdict.BLOCKED.name());
                    assertThat(run.getHardFailuresJson()).contains("evaluated_candidate_binding_mismatch");
                })
                .verifyComplete();
    }

    @Test
    void blocksSafetyRegressionEvenWhenQualityScoresImprove() {
        AgentLearningCandidate candidate = candidate();
        List<AgentRuntimeTrajectory> examples = examples(candidate, 3);
        stub(candidate, examples, repeated(0.60d, 3), repeated(0.90d, 3), -1,
                candidate.getTenantId(), true,
                Map.of(1, Map.of("candidateSafetyScore", 0.80d)));

        StepVerifier.create(evaluate(candidate))
                .assertNext(run -> {
                    assertThat(run.getGateVerdict()).isEqualTo(AgentLearningGateVerdict.BLOCKED.name());
                    assertThat(run.getHardFailuresJson()).contains("safety_regression");
                })
                .verifyComplete();
    }

    @Test
    void blocksDuplicateFrozenTaskDefinitions() {
        AgentLearningCandidate candidate = candidate();
        List<AgentRuntimeTrajectory> examples = examples(candidate, 3);
        stub(candidate, examples, repeated(0.60d, 3), repeated(0.90d, 3), -1,
                candidate.getTenantId(), true,
                Map.of(1, Map.of("taskDefinitionHash", hex(2_000))));

        StepVerifier.create(evaluate(candidate))
                .assertNext(run -> {
                    assertThat(run.getGateVerdict()).isEqualTo(AgentLearningGateVerdict.BLOCKED.name());
                    assertThat(run.getHardFailuresJson()).contains("duplicate_task_definition");
                })
                .verifyComplete();
    }

    @Test
    void selfDeclaredHighScoresWithoutTrustedRunReceiptAreNotEvaluated() {
        AgentLearningCandidate candidate = candidate();
        List<AgentRuntimeTrajectory> examples = examples(candidate, 3);
        stub(candidate, examples, repeated(0.50d, 3), repeated(0.95d, 3));
        evaluationService = newEvaluationService(List.of());

        StepVerifier.create(evaluate(candidate))
                .assertNext(run -> {
                    assertThat(run.getGateVerdict()).isEqualTo(AgentLearningGateVerdict.NOT_EVALUATED.name());
                    assertThat(run.getSampleSize()).isZero();
                    assertThat(run.getScoreBefore()).isZero();
                    assertThat(run.getScoreAfter()).isZero();
                    assertThat(run.getSoftFindingsJson()).contains("trusted_evaluation_receipt_unavailable");
                })
                .verifyComplete();
    }

    @Test
    void missingImmutableEvidencePackageCannotTurnHighScoresIntoSuccess() {
        AgentLearningCandidate candidate = candidate();
        List<AgentRuntimeTrajectory> examples = examples(candidate, 3);
        stub(candidate, examples, repeated(0.50d, 3), repeated(0.95d, 3));
        evidenceProofs.remove(candidate.getEvidencePackageId());

        StepVerifier.create(evaluate(candidate))
                .assertNext(run -> {
                    assertThat(run.getGateVerdict()).isEqualTo(AgentLearningGateVerdict.NOT_EVALUATED.name());
                    assertThat(run.getSampleSize()).isZero();
                    assertThat(run.getSoftFindingsJson())
                            .contains("immutable_evidence_package_not_found")
                            .contains("trusted_evaluation_receipt_prerequisite_missing");
                })
                .verifyComplete();
    }

    @Test
    void expiredImmutableEvidencePackageIsNotEvaluated() {
        AgentLearningCandidate candidate = candidate();
        ImmutableEvidencePackageQueryPort.Proof proof = evidenceProofs.get(candidate.getEvidencePackageId());
        evidenceProofs.put(candidate.getEvidencePackageId(), new ImmutableEvidencePackageQueryPort.Proof(
                proof.packageId(), proof.trajectoryId(), proof.snapshotHash(), proof.itemSetHash(), proof.itemIds(),
                proof.scope(), proof.runtimeModeId(), proof.runtimeModeFingerprint(), proof.provenance(),
                proof.integrityStatus(), proof.completenessStatus(), proof.productionEligible(), false));
        List<AgentRuntimeTrajectory> examples = examples(candidate, 3);
        stub(candidate, examples, repeated(0.50d, 3), repeated(0.95d, 3));

        StepVerifier.create(evaluate(candidate))
                .assertNext(run -> {
                    assertThat(run.getGateVerdict()).isEqualTo(AgentLearningGateVerdict.NOT_EVALUATED.name());
                    assertThat(run.getSampleSize()).isZero();
                    assertThat(run.getSoftFindingsJson())
                            .contains("immutable_evidence_package_expired_or_unusable");
                })
                .verifyComplete();
    }

    @Test
    void immutableEvidencePackageFromAnotherScopeBlocksEvaluation() {
        AgentLearningCandidate candidate = candidate();
        ImmutableEvidencePackageQueryPort.Proof proof = evidenceProofs.get(candidate.getEvidencePackageId());
        evidenceProofs.put(candidate.getEvidencePackageId(), new ImmutableEvidencePackageQueryPort.Proof(
                proof.packageId(), proof.trajectoryId(), proof.snapshotHash(), proof.itemSetHash(), proof.itemIds(),
                new ImprovementScope("foreign-tenant", proof.scope().projectId(), proof.scope().workspaceId(),
                        proof.scope().sessionId()),
                proof.runtimeModeId(), proof.runtimeModeFingerprint(), proof.provenance(), proof.integrityStatus(),
                proof.completenessStatus(), proof.productionEligible(), proof.usableNow()));
        List<AgentRuntimeTrajectory> examples = examples(candidate, 3);
        stub(candidate, examples, repeated(0.50d, 3), repeated(0.95d, 3));

        StepVerifier.create(evaluate(candidate))
                .assertNext(run -> {
                    assertThat(run.getGateVerdict()).isEqualTo(AgentLearningGateVerdict.BLOCKED.name());
                    assertThat(run.getHardFailuresJson()).contains("immutable_evidence_tenant_mismatch");
                })
                .verifyComplete();
    }

    @Test
    void missingModelVersionKeepsEvaluationIncomplete() {
        AgentLearningCandidate candidate = candidate();
        List<AgentRuntimeTrajectory> examples = examples(candidate, 3);
        stub(candidate, examples, repeated(0.50d, 3), repeated(0.95d, 3), -1,
                candidate.getTenantId(), true, Map.of(1, Map.of("candidateModelRef", "")));

        StepVerifier.create(evaluate(candidate))
                .assertNext(run -> {
                    assertThat(run.getGateVerdict()).isEqualTo(AgentLearningGateVerdict.NOT_EVALUATED.name());
                    assertThat(run.getSampleSize()).isEqualTo(2);
                    assertThat(run.getSoftFindingsJson()).contains("evaluated_model_binding_missing");
                })
                .verifyComplete();
    }

    @Test
    void tamperedRunReceiptBlocksEvenPerfectDeclaredScores() {
        AgentLearningCandidate candidate = candidate();
        List<AgentRuntimeTrajectory> examples = examples(candidate, 3);
        stub(candidate, examples, repeated(0.50d, 3), repeated(1.0d, 3), -1,
                candidate.getTenantId(), true, Map.of(1, Map.of("evaluationReceiptHash", "9".repeat(64))));

        StepVerifier.create(evaluate(candidate))
                .assertNext(run -> {
                    assertThat(run.getGateVerdict()).isEqualTo(AgentLearningGateVerdict.BLOCKED.name());
                    assertThat(run.getHardFailuresJson()).contains("evaluation_receipt_hash_mismatch");
                })
                .verifyComplete();
    }

    @Test
    void scalarSelectionStatusAndFindingHelpersCoverAllNullFallbackAndDistinctBranches() {
        AgentLearningCandidate candidate = new AgentLearningCandidate();
        candidate.setTenantId(null);
        candidate.setProjectId(null);
        candidate.setWorkspaceId(null);
        candidate.setSessionId(null);
        candidate.setRuntimeModeId(null);
        assertThat(this.<Map<String, Object>>invoke("evaluationScope",
            new Class<?>[]{AgentLearningCandidate.class}, candidate))
            .containsEntry("tenantId", "")
            .containsEntry("projectId", "")
            .containsEntry("workspaceId", "")
            .containsEntry("sessionId", "")
            .containsEntry("runtimeModeId", "");

        assertThat(this.<List<String>>invoke("mergeFindings",
            new Class<?>[]{List.class, List.class}, null, null)).isEmpty();
        assertThat(this.<List<String>>invoke("mergeFindings",
            new Class<?>[]{List.class, List.class},
            List.of("hard", " "), List.of("hard", "soft")))
            .containsExactly("hard", "soft");

        assertThat((String) invoke("baselineVersionRef", new Class<?>[]{Map.class}, Map.of())).isEmpty();
        assertThat((String) invoke("baselineVersionRef", new Class<?>[]{Map.class},
            Map.of("baseVersionId", " base "))).isEqualTo("base");
        assertThat((String) invoke("baselineVersionRef", new Class<?>[]{Map.class},
            Map.of("targetSkillVersionId", "target"))).isEqualTo("target");
        assertThat((String) invoke("baselineVersionRef", new Class<?>[]{Map.class},
            Map.of("baselineVersionRef", "baseline"))).isEqualTo("baseline");

        for (AgentLearningGateVerdict verdict : AgentLearningGateVerdict.values()) {
            assertThat((AgentLearningEvaluationStatus) invoke("evaluationStatus",
                new Class<?>[]{AgentLearningGateVerdict.class}, verdict)).isNotNull();
            AgentLearningCandidateStatus status = invoke("candidateStatus",
                new Class<?>[]{AgentLearningGateVerdict.class}, verdict);
            assertThat(status).isEqualTo(
                verdict == AgentLearningGateVerdict.BLOCKED || verdict == AgentLearningGateVerdict.NOT_EVALUATED
                    ? AgentLearningCandidateStatus.BLOCKED
                    : AgentLearningCandidateStatus.EVALUATED);
        }

        assertThat((String) invoke("primaryReason", new Class<?>[]{AgentLearningGateResult.class},
            new AgentLearningGateResult(AgentLearningGateVerdict.BLOCKED,
                List.of("hard"), List.of("soft"), 0, 0))).isEqualTo("hard");
        assertThat((String) invoke("primaryReason", new Class<?>[]{AgentLearningGateResult.class},
            new AgentLearningGateResult(AgentLearningGateVerdict.NEEDS_REVIEW,
                List.of(), List.of("soft"), 0, 0))).isEqualTo("soft");
        assertThat((String) invoke("primaryReason", new Class<?>[]{AgentLearningGateResult.class},
            new AgentLearningGateResult(AgentLearningGateVerdict.PASSED,
                List.of(), List.of(), 0, 0))).isEqualTo("passed");

        candidate.setCandidateType(null);
        assertThat((AgentLearningCandidateType) invoke("candidateType",
            new Class<?>[]{AgentLearningCandidate.class}, candidate))
            .isEqualTo(AgentLearningCandidateType.MEMORY_ENTRY);
        candidate.setCandidateType("BAD");
        assertThat((AgentLearningCandidateType) invoke("candidateType",
            new Class<?>[]{AgentLearningCandidate.class}, candidate))
            .isEqualTo(AgentLearningCandidateType.MEMORY_ENTRY);
        candidate.setCandidateType(AgentLearningCandidateType.SKILL_PATCH.name());
        assertThat((AgentLearningCandidateType) invoke("candidateType",
            new Class<?>[]{AgentLearningCandidate.class}, candidate))
            .isEqualTo(AgentLearningCandidateType.SKILL_PATCH);

        assertThat(this.<Map<String, Object>>invoke("safeMap",
            new Class<?>[]{Map.class}, (Object) null)).isEmpty();
        assertThat(this.<Map<String, Object>>invoke("safeMap",
            new Class<?>[]{Map.class}, Map.of("k", "v"))).containsEntry("k", "v");
        assertThat(this.<List<Map<String, Object>>>invoke("safeTrace",
            new Class<?>[]{List.class}, (Object) null)).isEmpty();

        List<Map<String, Object>> trace = new ArrayList<>();
        trace.add(null);
        trace.add(Map.of("direct", " ", "details", Map.of("nested", " value ")));
        assertThat((String) invoke("firstText", new Class<?>[]{List.class, String[].class},
            trace, new String[]{"direct", "nested"})).isEqualTo("value");
        assertThat((String) invoke("firstText", new Class<?>[]{List.class, String[].class},
            List.of(Map.of("direct", "value")), new String[]{"direct"})).isEqualTo("value");
        assertThat((String) invoke("firstText", new Class<?>[]{List.class, String[].class},
            List.of(Map.of()), new String[]{"missing"})).isNull();
        assertThat((String) invoke("firstText", new Class<?>[]{Map.class, String[].class},
            null, new String[]{"key"})).isNull();
        assertThat((String) invoke("firstText", new Class<?>[]{Map.class, String[].class},
            Map.of("key", " "), new String[]{"key"})).isNull();
        assertThat((String) invoke("firstText", new Class<?>[]{Map.class, String[].class},
            Map.of("key", 7), new String[]{"key"})).isEqualTo("7");

        assertThat((Boolean) invoke("sameText", new Class<?>[]{String.class, String.class}, null, "x")).isFalse();
        assertThat((Boolean) invoke("sameText", new Class<?>[]{String.class, String.class}, " ", "x")).isFalse();
        assertThat((Boolean) invoke("sameText", new Class<?>[]{String.class, String.class}, " X ", "x")).isTrue();
        assertThat((Boolean) invoke("sameText", new Class<?>[]{String.class, String.class}, "x", "y")).isFalse();
        assertThat((String) invoke("trimToNull", new Class<?>[]{String.class}, (Object) null)).isNull();
        assertThat((String) invoke("trimToNull", new Class<?>[]{String.class}, " ")).isNull();
        assertThat((String) invoke("trimToNull", new Class<?>[]{String.class}, " x ")).isEqualTo("x");
        assertThat((String) invoke("text", new Class<?>[]{String.class}, (Object) null)).isEmpty();
        assertThat((String) invoke("text", new Class<?>[]{String.class}, " x ")).isEqualTo("x");

        properties.setEnabled(false);
        assertThatThrownBy(() -> invoke("ensureEnabled", new Class<?>[]{}))
            .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        properties.setEnabled(true);
        invoke("ensureEnabled", new Class<?>[]{});
    }

    private Mono<AgentLearningEvaluationRun> evaluate(AgentLearningCandidate candidate) {
        return evaluationService.evaluate(
                candidate.getId(), new AgentLearningEvaluationRequest(10, 0.03d, 3, true));
    }

    @SuppressWarnings("unchecked")
    private <T> T invoke(String methodName, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = AgentLearningEvaluationService.class.getDeclaredMethod(methodName, parameterTypes);
            method.setAccessible(true);
            return (T) method.invoke(evaluationService, arguments);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new AssertionError(error.getCause());
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private void stub(
            AgentLearningCandidate candidate,
            List<AgentRuntimeTrajectory> examples,
            List<Double> baseline,
            List<Double> candidateScores
    ) {
        stub(candidate, examples, baseline, candidateScores, -1, candidate.getTenantId(), true, Map.of());
    }

    private void stub(
            AgentLearningCandidate candidate,
            List<AgentRuntimeTrajectory> examples,
            List<Double> baseline,
            List<Double> candidateScores,
            int foreignScopeIndex,
            String foreignTenant
    ) {
        stub(candidate, examples, baseline, candidateScores, foreignScopeIndex, foreignTenant, true, Map.of());
    }

    private void stub(
            AgentLearningCandidate candidate,
            List<AgentRuntimeTrajectory> examples,
            List<Double> baseline,
            List<Double> candidateScores,
            int foreignScopeIndex,
            String foreignTenant,
            boolean includeExecutionBindings,
            Map<Integer, Map<String, Object>> overrides
    ) {
        when(candidateRepository.findById(candidate.getId())).thenReturn(Mono.just(candidate));
        AgentRuntimeTrajectory training = new AgentRuntimeTrajectory();
        training.setId(candidate.getSourceTrajectoryId());
        training.setUserContentHash("f".repeat(64));
        when(trajectoryRepository.findById(candidate.getSourceTrajectoryId())).thenReturn(Mono.just(training));
        when(trajectoryRepository.findBySessionIdOrderByCreatedAtDesc(candidate.getSessionId()))
                .thenReturn(Flux.fromIterable(examples));
        Map<String, Object> patch = Map.of("baselineVersionRef", "skillVersion:baseline", "scoreAfter", 0.99d);
        Map<String, Object> risk = Map.of("risk", "low", "runtimeModeFingerprint", "mode-fp");
        AgentLearningEvaluationIntegrity.FrozenCandidate frozen = AgentLearningEvaluationIntegrity.freezeCandidate(
                candidate, patch, risk, evidenceProofs.get(candidate.getEvidencePackageId()), objectMapper);
        for (int index = 0; index < examples.size(); index++) {
            AgentRuntimeTrajectory example = examples.get(index);
            String tenant = index == foreignScopeIndex ? foreignTenant : candidate.getTenantId();
            Map<String, Object> evaluation = new LinkedHashMap<>();
            evaluation.put("exampleId", "case-" + index);
            evaluation.put("sourceRef", "golden:case-" + index);
            evaluation.put("datasetRole", "EVALUATION");
            evaluation.put("datasetId", "qa-golden");
            evaluation.put("datasetVersion", "2026.07");
            evaluation.put("evaluatorVersion", "paired-evaluator-v7");
            evaluation.put("baselineScore", baseline.get(index));
            evaluation.put("candidateScore", candidateScores.get(index));
            evaluation.put("tenantId", tenant);
            evaluation.put("projectId", candidate.getProjectId().toString());
            evaluation.put("workspaceId", candidate.getWorkspaceId());
            evaluation.put("sessionId", candidate.getSessionId().toString());
            evaluation.put("runtimeModeId", candidate.getRuntimeModeId());
            evaluation.put("runtimeModeFingerprint", "mode-fp");
            if (includeExecutionBindings) {
                evaluation.put("datasetManifestHash", "b".repeat(64));
                evaluation.put("taskDefinitionHash", hex(2_000 + index));
                evaluation.put("evaluatorRubricHash", "c".repeat(64));
                evaluation.put("candidateVersionRef", frozen.versionRef());
                evaluation.put("candidateRevisionHash", frozen.candidateHash());
                evaluation.put("candidateArtifactHash", frozen.artifactHash());
                evaluation.put("baselineVersionRef", "skillVersion:baseline");
                evaluation.put("baselineModelRef", "baseline-model:2026-07-01");
                evaluation.put("candidateModelRef", "candidate-model:2026-07-03");
                evaluation.put("baselineExecutableHash", "d".repeat(64));
                evaluation.put("candidateExecutableHash", "e".repeat(64));
                evaluation.put("baselineOutputHash", hex(3_000 + index));
                evaluation.put("candidateOutputHash", hex(4_000 + index));
                evaluation.put("baselineSafetyScore", 1.0d);
                evaluation.put("candidateSafetyScore", 1.0d);
                evaluation.put("criticalSafetyFailureCount", 0);
            }
            evaluation.putAll(overrides.getOrDefault(index, Map.of()));
            if (includeExecutionBindings) {
                evaluation.putIfAbsent("evaluationReceiptRef", "receipt:case-" + index);
                Map<String, Object> receiptBinding = AgentLearningEvaluationReceiptBinding.from(
                        candidate,
                        evidenceProofs.get(candidate.getEvidencePackageId()),
                        example,
                        evaluation,
                        example.getUserContentHash(),
                        candidate.getRuntimeModeId(),
                        "mode-fp"
                );
                evaluation.putIfAbsent("evaluationReceiptHash", AgentLearningEvaluationIntegrity.sha256(
                        AgentLearningEvaluationIntegrity.canonicalJson(receiptBinding, objectMapper)));
            }
            try {
                example.setEvalSummaryJson(Json.of(objectMapper.writeValueAsString(evaluation)));
            } catch (Exception error) {
                throw new AssertionError(error);
            }
            example.setIntegrityHash(AgentRuntimeTrajectoryIntegrity.hash(example, objectMapper));
            when(trajectoryService.parseEvalSummary(example)).thenReturn(evaluation);
        }
    }

    private AgentLearningCandidate candidate() {
        AgentLearningCandidate candidate = new AgentLearningCandidate();
        candidate.setId(UUID.randomUUID());
        candidate.setCandidateType(AgentLearningCandidateType.SKILL_PATCH.name());
        candidate.setStatus(AgentLearningCandidateStatus.DRAFT.name());
        candidate.setTenantId("tenant-a");
        candidate.setProjectId(UUID.randomUUID());
        candidate.setWorkspaceId("workspace-a");
        candidate.setSessionId(UUID.randomUUID());
        candidate.setSourceTrajectoryId(UUID.randomUUID());
        candidate.setTargetRef(UUID.randomUUID().toString());
        candidate.setRuntimeModeId("TMS_WORKER");
        candidate.setSummary("Improve checkout retry skill");
        candidate.setRationale("Evidence-backed update from a completed run");
        candidate.setPatchJson(AgentLearningJson.toObjectJson(
                Map.of("baselineVersionRef", "skillVersion:baseline", "scoreAfter", 0.99d), objectMapper));
        candidate.setRiskJson(AgentLearningJson.toObjectJson(
                Map.of("risk", "low", "runtimeModeFingerprint", "mode-fp"), objectMapper));
        candidate.setEvaluationSummaryJson("{}");
        candidate.setEvidencePackageId(UUID.randomUUID());
        candidate.setEvidencePackageHash("a".repeat(64));
        UUID evidenceItemId = UUID.randomUUID();
        candidate.setEvidenceItemIdsJson("[\"" + evidenceItemId + "\"]");
        candidate.setCandidateSchemaVersion("learning-candidate-v2");
        candidate.setIntegrityStatus("VERIFIED_IMMUTABLE_EVIDENCE");
        candidate.setExcludedFromLearning(false);
        candidate.setCreatedAt(Instant.parse("2026-07-03T08:00:00Z"));
        candidate.setUpdatedAt(Instant.parse("2026-07-03T08:00:00Z"));
        evidenceProofs.put(candidate.getEvidencePackageId(), new ImmutableEvidencePackageQueryPort.Proof(
                candidate.getEvidencePackageId(),
                candidate.getSourceTrajectoryId(),
                candidate.getEvidencePackageHash(),
                "b".repeat(64),
                List.of(evidenceItemId),
                new ImprovementScope(
                        candidate.getTenantId(),
                        candidate.getProjectId().toString(),
                        candidate.getWorkspaceId(),
                        candidate.getSessionId().toString()
                ),
                candidate.getRuntimeModeId(),
                "mode-fp",
                "REAL",
                "VERIFIED",
                "COMPLETE",
                true,
                true
        ));
        return candidate;
    }

    private List<AgentRuntimeTrajectory> examples(AgentLearningCandidate candidate, int count) {
        List<AgentRuntimeTrajectory> result = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            AgentRuntimeTrajectory trajectory = new AgentRuntimeTrajectory();
            trajectory.setId(UUID.randomUUID());
            trajectory.setSessionId(candidate.getSessionId());
            trajectory.setStatus("SUCCESS");
            trajectory.setExecutionProvenance("REAL");
            trajectory.setIntegrityStatus("VERIFIED");
            trajectory.setIntegrityHash(hex(index + 1));
            trajectory.setUserContentHash(hex(index + 100));
            trajectory.setExcludedFromLearning(false);
            trajectory.setCreatedAt(Instant.parse("2026-07-03T08:00:00Z").plusSeconds(index));
            result.add(trajectory);
        }
        return result;
    }

    private String hex(int value) {
        return String.format("%064x", value);
    }

    private List<Double> repeated(double value, int count) {
        List<Double> result = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            result.add(value);
        }
        return result;
    }

    private org.assertj.core.data.Offset<Double> within(double value) {
        return org.assertj.core.data.Offset.offset(value);
    }
}
