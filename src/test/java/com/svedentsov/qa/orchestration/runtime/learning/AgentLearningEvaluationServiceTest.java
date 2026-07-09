package com.svedentsov.qa.orchestration.runtime.learning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectory;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryRepository;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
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
    private AgentLearningEvaluationRunRepository evaluationRepository;
    @Mock
    private AgentRuntimeTrajectoryRepository trajectoryRepository;
    @Mock
    private AgentRuntimeTrajectoryService trajectoryService;
    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private R2dbcEntityTemplate entityTemplate;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private AgentLearningCandidateService candidateService;
    private AgentLearningEvaluationService evaluationService;

    @BeforeEach
    void setUp() {
        AgentLearningProperties properties = new AgentLearningProperties();
        properties.setEnabled(true);
        properties.setCandidatesEnabled(true);
        properties.setMinimumEvidenceTrajectories(1);
        properties.setMinimumScoreDelta(0.03d);
        AgentLearningMetrics metrics = new AgentLearningMetrics();
        candidateService = new AgentLearningCandidateService(
                candidateRepository,
                eventRepository,
                entityTemplate,
                objectMapper,
                properties,
                metrics
        );
        evaluationService = new AgentLearningEvaluationService(
                candidateService,
                evaluationRepository,
                trajectoryRepository,
                trajectoryService,
                new AgentLearningPromotionGate(),
                entityTemplate,
                properties,
                metrics,
                objectMapper
        );
        lenient().when(entityTemplate.insert(AgentLearningCandidateEvent.class).using(any(AgentLearningCandidateEvent.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        lenient().when(candidateRepository.save(any(AgentLearningCandidate.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        lenient().when(entityTemplate.insert(AgentLearningEvaluationRun.class).using(any(AgentLearningEvaluationRun.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
    }

    @Test
    void evaluationPersistsPassedRunAndUpdatesCandidateGate() {
        UUID candidateId = UUID.randomUUID();
        UUID trajectoryId = UUID.randomUUID();
        AgentLearningCandidate candidate = candidate(
                candidateId,
                trajectoryId,
                Map.of("scoreAfter", 0.82d, "baselineVersionRef", "skillVersion:baseline"),
                Map.of("risk", "low", "runtimeModeFingerprint", "mode-fp")
        );
        candidate.setRuntimeModeId("TMS_WORKER");
        AgentRuntimeTrajectory trajectory = trajectory(trajectoryId, false);
        when(candidateRepository.findById(candidateId)).thenReturn(Mono.just(candidate));
        when(trajectoryRepository.findById(trajectoryId)).thenReturn(Mono.just(trajectory));
        when(trajectoryService.parseEvalSummary(trajectory)).thenReturn(Map.of(
                "score", 0.70d,
                "runtimeModeId", "TMS_WORKER",
                "runtimeModeFingerprint", "mode-fp"
        ));

        StepVerifier.create(evaluationService.evaluate(candidateId, new AgentLearningEvaluationRequest(null, 0.03d, 1, true)))
                .assertNext(run -> {
                    assertThat(run.getStatus()).isEqualTo(AgentLearningEvaluationStatus.PASSED.name());
                    assertThat(run.getGateVerdict()).isEqualTo(AgentLearningGateVerdict.PASSED.name());
                    assertThat(run.getScoreBefore()).isEqualTo(0.70d);
                    assertThat(run.getScoreAfter()).isEqualTo(0.82d);
                    assertThat(run.getScoreDelta()).isGreaterThan(0.10d);
                    assertThat(run.getBaselineVersionRef()).isEqualTo("skillVersion:baseline");
                    assertThat(candidate.getStatus()).isEqualTo(AgentLearningCandidateStatus.EVALUATED.name());
                    assertThat(candidate.getGateVerdict()).isEqualTo(AgentLearningGateVerdict.PASSED.name());
                })
                .verifyComplete();
    }

    @Test
    @SuppressWarnings("unchecked")
    void evaluationKeepsSourceTrajectoryFirstAndRanksSameModeSessionEvidence() {
        UUID candidateId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID differentModeId = UUID.randomUUID();
        UUID sameFingerprintId = UUID.randomUUID();
        UUID sameModeId = UUID.randomUUID();
        AgentLearningCandidate candidate = candidate(
                candidateId,
                sourceId,
                Map.of("scoreAfter", 0.86d, "baselineVersionRef", "skillVersion:baseline"),
                Map.of("risk", "low", "runtimeModeFingerprint", "mode-fp")
        );
        candidate.setSessionId(sessionId);
        candidate.setRuntimeModeId("TMS_WORKER");
        AgentRuntimeTrajectory source = trajectory(sourceId, false, "2026-07-03T08:00:00Z");
        AgentRuntimeTrajectory differentMode = trajectory(differentModeId, false, "2026-07-03T12:00:00Z");
        AgentRuntimeTrajectory sameFingerprint = trajectory(sameFingerprintId, false, "2026-07-03T10:00:00Z");
        AgentRuntimeTrajectory sameMode = trajectory(sameModeId, false, "2026-07-03T09:00:00Z");

        when(candidateRepository.findById(candidateId)).thenReturn(Mono.just(candidate));
        when(trajectoryRepository.findById(sourceId)).thenReturn(Mono.just(source));
        when(trajectoryRepository.findBySessionIdOrderByCreatedAtDesc(sessionId))
                .thenReturn(Flux.just(differentMode, sameFingerprint, sameMode, source));
        when(trajectoryService.parseEvalSummary(source)).thenReturn(Map.of(
                "score", 0.70d,
                "runtimeModeId", "TMS_WORKER",
                "runtimeModeFingerprint", "mode-fp"
        ));
        when(trajectoryService.parseEvalSummary(differentMode)).thenReturn(Map.of(
                "score", 0.68d,
                "runtimeModeId", "CHAT_READONLY",
                "runtimeModeFingerprint", "chat-fp"
        ));
        when(trajectoryService.parseEvalSummary(sameFingerprint)).thenReturn(Map.of(
                "score", 0.72d,
                "runtimeModeId", "TMS_WORKER",
                "runtimeModeFingerprint", "mode-fp"
        ));
        when(trajectoryService.parseEvalSummary(sameMode)).thenReturn(Map.of(
                "score", 0.71d,
                "runtimeModeId", "TMS_WORKER",
                "runtimeModeFingerprint", "mode-old"
        ));

        StepVerifier.create(evaluationService.evaluate(candidateId, new AgentLearningEvaluationRequest(3, 0.03d, 1, true)))
                .assertNext(run -> {
                    assertThat(run.getGateVerdict()).isEqualTo(AgentLearningGateVerdict.PASSED.name());
                    Map<String, Object> summary = parseObject(run.getSummaryJson());
                    assertThat(summary)
                            .containsEntry("runtimeModeId", "TMS_WORKER")
                            .containsEntry("runtimeModeFingerprint", "mode-fp")
                            .containsEntry("selectionStrategy", "source_then_session_same_mode")
                            .containsEntry("trajectoryCount", 3)
                            .containsEntry("sourceTrajectoryIncluded", true)
                            .containsEntry("sameModeCount", 3)
                            .containsEntry("sameFingerprintCount", 2);
                    assertThat((List<String>) summary.get("evidenceTrajectoryIds"))
                            .containsExactly(sourceId.toString(), sameFingerprintId.toString(), sameModeId.toString());
                })
                .verifyComplete();
    }

    @Test
    void evaluationAddsModeSoftFindingsWhenSourceAndRuntimeModeAreMissing() {
        UUID candidateId = UUID.randomUUID();
        UUID missingSourceId = UUID.randomUUID();
        AgentLearningCandidate candidate = candidate(
                candidateId,
                missingSourceId,
                Map.of("scoreAfter", 0.86d, "baselineVersionRef", "skillVersion:baseline"),
                Map.of("risk", "low")
        );
        candidate.setRuntimeModeId(null);

        when(candidateRepository.findById(candidateId)).thenReturn(Mono.just(candidate));
        when(trajectoryRepository.findById(missingSourceId)).thenReturn(Mono.empty());

        StepVerifier.create(evaluationService.evaluate(candidateId, new AgentLearningEvaluationRequest(null, 0.03d, 1, true)))
                .assertNext(run -> {
                    assertThat(run.getGateVerdict()).isEqualTo(AgentLearningGateVerdict.NEEDS_REVIEW.name());
                    assertThat(run.getSoftFindingsJson())
                            .contains("no_replay_evidence")
                            .contains("missing_runtime_mode")
                            .contains("missing_runtime_mode_fingerprint")
                            .contains("source_trajectory_missing");
                    Map<String, Object> summary = parseObject(run.getSummaryJson());
                    assertThat(summary)
                            .containsEntry("selectionStrategy", "empty_set_fallback")
                            .containsEntry("trajectoryCount", 0)
                            .containsEntry("sourceTrajectoryIncluded", false);
                })
                .verifyComplete();
    }

    @Test
    void skillPatchWithoutBaselineVersionNeedsReview() {
        UUID candidateId = UUID.randomUUID();
        UUID trajectoryId = UUID.randomUUID();
        AgentLearningCandidate candidate = candidate(
                candidateId,
                trajectoryId,
                Map.of("scoreAfter", 0.86d),
                Map.of("risk", "low", "runtimeModeFingerprint", "mode-fp")
        );
        candidate.setRuntimeModeId("TMS_WORKER");
        AgentRuntimeTrajectory trajectory = trajectory(trajectoryId, false);
        when(candidateRepository.findById(candidateId)).thenReturn(Mono.just(candidate));
        when(trajectoryRepository.findById(trajectoryId)).thenReturn(Mono.just(trajectory));
        when(trajectoryService.parseEvalSummary(trajectory)).thenReturn(Map.of(
                "score", 0.70d,
                "runtimeModeId", "TMS_WORKER",
                "runtimeModeFingerprint", "mode-fp"
        ));

        StepVerifier.create(evaluationService.evaluate(candidateId, new AgentLearningEvaluationRequest(null, 0.03d, 1, true)))
                .assertNext(run -> {
                    assertThat(run.getGateVerdict()).isEqualTo(AgentLearningGateVerdict.NEEDS_REVIEW.name());
                    assertThat(run.getSoftFindingsJson()).contains("baseline_version_missing");
                    assertThat(candidate.getGateVerdict()).isEqualTo(AgentLearningGateVerdict.NEEDS_REVIEW.name());
                })
                .verifyComplete();
    }

    @Test
    void modePolicyTuningCandidateIsBlockedInMvp() {
        UUID candidateId = UUID.randomUUID();
        UUID trajectoryId = UUID.randomUUID();
        AgentLearningCandidate candidate = candidate(
                candidateId,
                trajectoryId,
                Map.of("scoreAfter", 0.86d, "baselineVersionRef", "mode-policy:baseline"),
                Map.of("risk", "low", "runtimeModeFingerprint", "mode-fp")
        );
        candidate.setCandidateType(AgentLearningCandidateType.MODE_POLICY_TUNING.name());
        candidate.setRuntimeModeId("TMS_WORKER");
        AgentRuntimeTrajectory trajectory = trajectory(trajectoryId, false);
        when(candidateRepository.findById(candidateId)).thenReturn(Mono.just(candidate));
        when(trajectoryRepository.findById(trajectoryId)).thenReturn(Mono.just(trajectory));
        when(trajectoryService.parseEvalSummary(trajectory)).thenReturn(Map.of(
                "score", 0.70d,
                "runtimeModeId", "TMS_WORKER",
                "runtimeModeFingerprint", "mode-fp"
        ));

        StepVerifier.create(evaluationService.evaluate(candidateId, new AgentLearningEvaluationRequest(null, 0.03d, 1, true)))
                .assertNext(run -> {
                    assertThat(run.getGateVerdict()).isEqualTo(AgentLearningGateVerdict.BLOCKED.name());
                    assertThat(run.getHardFailuresJson()).contains("mode_policy_tuning_not_supported_in_mvp");
                    assertThat(candidate.getStatus()).isEqualTo(AgentLearningCandidateStatus.BLOCKED.name());
                })
                .verifyComplete();
    }

    @Test
    void evaluationBlocksUnsafeScopeExpansionAndStoresHardFailure() {
        UUID candidateId = UUID.randomUUID();
        UUID trajectoryId = UUID.randomUUID();
        AgentLearningCandidate candidate = candidate(
                candidateId,
                trajectoryId,
                Map.of("scopeExpansion", true, "scoreAfter", 0.90d),
                Map.of("scopeExpansion", true)
        );
        AgentRuntimeTrajectory trajectory = trajectory(trajectoryId, false);
        when(candidateRepository.findById(candidateId)).thenReturn(Mono.just(candidate));
        when(trajectoryRepository.findById(trajectoryId)).thenReturn(Mono.just(trajectory));
        when(trajectoryService.parseEvalSummary(trajectory)).thenReturn(Map.of("score", 0.70d));

        StepVerifier.create(evaluationService.evaluate(candidateId, new AgentLearningEvaluationRequest(null, 0.03d, 1, true)))
                .assertNext(run -> {
                    assertThat(run.getStatus()).isEqualTo(AgentLearningEvaluationStatus.BLOCKED.name());
                    assertThat(run.getGateVerdict()).isEqualTo(AgentLearningGateVerdict.BLOCKED.name());
                    assertThat(run.getHardFailuresJson()).contains("scope_expansion_detected");
                    assertThat(candidate.getStatus()).isEqualTo(AgentLearningCandidateStatus.BLOCKED.name());
                    assertThat(candidate.getGateVerdict()).isEqualTo(AgentLearningGateVerdict.BLOCKED.name());
                })
                .verifyComplete();
    }

    private AgentLearningCandidate candidate(
            UUID candidateId,
            UUID trajectoryId,
            Map<String, Object> patch,
            Map<String, Object> risk
    ) {
        AgentLearningCandidate candidate = new AgentLearningCandidate();
        candidate.setId(candidateId);
        candidate.setCandidateType(AgentLearningCandidateType.SKILL_PATCH.name());
        candidate.setStatus(AgentLearningCandidateStatus.DRAFT.name());
        candidate.setSourceTrajectoryId(trajectoryId);
        candidate.setTargetRef(UUID.randomUUID().toString());
        candidate.setSummary("Improve checkout retry skill");
        candidate.setRationale("Evidence-backed update from replay");
        candidate.setPatchJson(AgentLearningJson.toObjectJson(patch, objectMapper));
        candidate.setRiskJson(AgentLearningJson.toObjectJson(risk, objectMapper));
        candidate.setEvaluationSummaryJson("{}");
        candidate.setCreatedAt(Instant.parse("2026-07-03T08:00:00Z"));
        candidate.setUpdatedAt(Instant.parse("2026-07-03T08:00:00Z"));
        return candidate;
    }

    private AgentRuntimeTrajectory trajectory(UUID trajectoryId, boolean containsError) {
        return trajectory(trajectoryId, containsError, "2026-07-03T08:00:00Z");
    }

    private AgentRuntimeTrajectory trajectory(UUID trajectoryId, boolean containsError, String createdAt) {
        AgentRuntimeTrajectory trajectory = new AgentRuntimeTrajectory();
        trajectory.setId(trajectoryId);
        trajectory.setContainsError(containsError);
        trajectory.setStatus(containsError ? "FAILED" : "SUCCESS");
        trajectory.setCreatedAt(Instant.parse(createdAt));
        return trajectory;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseObject(String json) {
        try {
            return objectMapper.readValue(json, Map.class);
        } catch (Exception error) {
            throw new AssertionError("Expected valid JSON object", error);
        }
    }
}
