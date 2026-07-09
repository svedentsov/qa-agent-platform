package com.svedentsov.qa.orchestration.runtime.learning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.memory.AgentExperienceCreateRequest;
import com.svedentsov.qa.orchestration.memory.AgentExperienceMemoryService;
import com.svedentsov.qa.orchestration.memory.AgentExperienceRecord;
import com.svedentsov.qa.orchestration.memory.ExperienceStatus;
import com.svedentsov.qa.orchestration.runtime.AgentSessionMemoryVectorService;
import com.svedentsov.qa.orchestration.skillcurator.AgentSkillCuratorProperties;
import com.svedentsov.qa.orchestration.skillcurator.AgentSkillDuplicateDetector;
import com.svedentsov.qa.orchestration.skillcurator.AgentSkillQualityScorer;
import com.svedentsov.qa.orchestration.skillcurator.AgentSkillSafetyChecker;
import com.svedentsov.qa.orchestration.skillcurator.DuplicateRiskLevel;
import com.svedentsov.qa.orchestration.skillcurator.SkillDuplicateAssessment;
import com.svedentsov.qa.orchestration.skillcurator.SkillQualityScore;
import com.svedentsov.qa.orchestration.skillcurator.SkillSafetyAssessment;
import com.svedentsov.qa.skills.api.dto.SkillDtos;
import com.svedentsov.qa.skills.application.SkillService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Answers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentLearningPromotionServiceTest {

    @Mock
    private AgentLearningCandidateService candidateService;
    @Mock
    private AgentLearningEvaluationService evaluationService;
    @Mock
    private SkillService skillService;
    @Mock
    private AgentExperienceMemoryService experienceMemoryService;
    @Mock
    private AgentSessionMemoryVectorService sessionMemoryVectorService;
    @Mock
    private AgentSkillSafetyChecker skillSafetyChecker;
    @Mock
    private AgentSkillDuplicateDetector skillDuplicateDetector;
    @Mock
    private AgentSkillQualityScorer skillQualityScorer;
    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private DatabaseClient databaseClient;

    private AgentLearningProperties properties;
    private AgentSkillCuratorProperties skillCuratorProperties;
    private AgentLearningPromotionService service;

    @BeforeEach
    void setUp() {
        properties = new AgentLearningProperties();
        properties.setEnabled(true);
        properties.setEvaluationRequiredForPromotion(true);
        skillCuratorProperties = new AgentSkillCuratorProperties();
        service = new AgentLearningPromotionService(
                candidateService,
                evaluationService,
                skillService,
                experienceMemoryService,
                sessionMemoryVectorService,
                skillSafetyChecker,
                skillDuplicateDetector,
                skillQualityScorer,
                databaseClient,
                properties,
                skillCuratorProperties,
                AgentLearningMetrics.noop()
        );
    }

    @Test
    void promotionRequiresEvaluationBeforeActivatingMemoryCandidate() {
        UUID candidateId = UUID.randomUUID();
        AgentLearningCandidate candidate = candidate(candidateId, AgentLearningCandidateType.MEMORY_ENTRY, AgentLearningCandidateStatus.EVALUATED);
        when(candidateService.get(candidateId)).thenReturn(Mono.just(candidate));
        when(evaluationService.latest(candidateId)).thenReturn(Mono.empty());

        StepVerifier.create(service.promote(candidateId, request(AgentLearningPromotionMode.PROMOTE)))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(ResponseStatusException.class)
                        .hasMessageContaining("Evaluation is required before promotion"))
                .verify();

        verify(sessionMemoryVectorService, never()).indexCuratedMemory(any(), any(), any(), anyMap());
        verify(experienceMemoryService, never()).create(any());
    }

    @Test
    void dryRunRequiresGateButDoesNotApplySideEffects() {
        UUID candidateId = UUID.randomUUID();
        AgentLearningCandidate candidate = candidate(candidateId, AgentLearningCandidateType.MEMORY_ENTRY, AgentLearningCandidateStatus.EVALUATED);
        candidate.setRollbackRef("memory:none");
        when(candidateService.get(candidateId)).thenReturn(Mono.just(candidate));
        when(evaluationService.latest(candidateId)).thenReturn(Mono.just(passedRun(candidateId)));
        when(candidateService.audit(eq(candidateId), eq(null), eq("candidate_dry_run"), eq("qa-owner"), anyMap()))
                .thenReturn(Mono.just(event(candidateId)));

        StepVerifier.create(service.promote(candidateId, request(AgentLearningPromotionMode.DRY_RUN)))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentLearningCandidateStatus.EVALUATED);
                    assertThat(result.promotedRef()).startsWith("dry-run:");
                })
                .verifyComplete();

        verify(sessionMemoryVectorService, never()).indexCuratedMemory(any(), any(), any(), anyMap());
        verify(experienceMemoryService, never()).create(any());
        verify(candidateService, never()).save(any());
    }

    @Test
    void memoryPromotionCreatesExperienceRecordAsCanonicalStore() {
        UUID candidateId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID trajectoryId = UUID.randomUUID();
        UUID recordId = UUID.randomUUID();
        AgentLearningCandidate candidate = candidate(candidateId, AgentLearningCandidateType.MEMORY_ENTRY, AgentLearningCandidateStatus.EVALUATED);
        candidate.setSessionId(sessionId);
        candidate.setSourceTrajectoryId(trajectoryId);
        candidate.setRuntimeModeId("TMS_WORKER");
        candidate.setSourceAgent("post-run-reviewer");
        Map<String, Object> patch = Map.of(
                "title", "Успешный паттерн генерации тест-кейсов",
                "content", "Сначала проверь требования и связи проекта.",
                "evidenceRefs", List.of("trace:0")
        );
        Map<String, Object> risk = Map.of(
                "runtimeModeFingerprint", "mode-fp",
                "confidence", 0.82d
        );
        when(candidateService.get(candidateId)).thenReturn(Mono.just(candidate));
        when(candidateService.patch(candidate)).thenReturn(patch);
        when(candidateService.risk(candidate)).thenReturn(risk);
        when(evaluationService.latest(candidateId)).thenReturn(Mono.just(passedRun(candidateId)));
        when(experienceMemoryService.create(any(AgentExperienceCreateRequest.class))).thenReturn(Mono.just(experienceRecord(recordId)));
        when(sessionMemoryVectorService.indexCuratedMemory(eq(sessionId), eq(candidateId), any(), anyMap())).thenReturn(Mono.empty());
        when(candidateService.save(any(AgentLearningCandidate.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(candidateService.audit(eq(candidateId), eq(null), eq("candidate_promoted"), eq("qa-owner"), anyMap()))
                .thenReturn(Mono.just(event(candidateId)));

        StepVerifier.create(service.promote(candidateId, request(AgentLearningPromotionMode.PROMOTE)))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentLearningCandidateStatus.PROMOTED);
                    assertThat(result.promotedRef()).isEqualTo("experience:" + recordId);
                    assertThat(result.rollbackRef()).isEqualTo("experience:" + recordId);
                })
                .verifyComplete();

        ArgumentCaptor<AgentExperienceCreateRequest> requestCaptor = ArgumentCaptor.forClass(AgentExperienceCreateRequest.class);
        verify(experienceMemoryService).create(requestCaptor.capture());
        AgentExperienceCreateRequest memoryRequest = requestCaptor.getValue();
        assertThat(memoryRequest.status()).isEqualTo(ExperienceStatus.ACTIVE);
        assertThat(memoryRequest.runtimeModes()).containsExactly("TMS_WORKER");
        assertThat(memoryRequest.artifactRefs()).contains("trace:0", "trajectory:" + trajectoryId);
        assertThat(memoryRequest.metadata()).containsEntry("candidateId", candidateId.toString());
        assertThat(memoryRequest.metadata()).containsEntry("runtimeModeFingerprint", "mode-fp");
        verify(sessionMemoryVectorService).indexCuratedMemory(eq(sessionId), eq(candidateId), any(), anyMap());
    }

    @Test
    void skillProposalPromotionRequiresManualApprovalActorAndReason() {
        UUID candidateId = UUID.randomUUID();
        AgentLearningCandidate candidate = candidate(candidateId, AgentLearningCandidateType.SKILL_PATCH, AgentLearningCandidateStatus.EVALUATED);
        when(candidateService.get(candidateId)).thenReturn(Mono.just(candidate));
        when(evaluationService.latest(candidateId)).thenReturn(Mono.just(passedRun(candidateId)));

        StepVerifier.create(service.promote(candidateId, new AgentLearningPromotionRequest("", "", AgentLearningPromotionMode.PROMOTE)))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(ResponseStatusException.class)
                        .hasMessageContaining("Manual approval actor and reason are required"))
                .verify();

        verify(skillService, never()).createVersion(any(), any());
    }

    @Test
    void canaryPromotionRequiresCanaryFlag() {
        UUID candidateId = UUID.randomUUID();
        AgentLearningCandidate candidate = candidate(candidateId, AgentLearningCandidateType.TEST_MATRIX_UPDATE, AgentLearningCandidateStatus.EVALUATED);
        when(candidateService.get(candidateId)).thenReturn(Mono.just(candidate));
        when(evaluationService.latest(candidateId)).thenReturn(Mono.just(passedRun(candidateId)));

        StepVerifier.create(service.promote(candidateId, request(AgentLearningPromotionMode.CANARY)))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(ResponseStatusException.class)
                        .hasMessageContaining("canary rollout is disabled"))
                .verify();
    }

    @Test
    void rollbackPromotedMemoryCandidateRemovesCuratedMemory() {
        UUID candidateId = UUID.randomUUID();
        AgentLearningCandidate candidate = candidate(candidateId, AgentLearningCandidateType.MEMORY_ENTRY, AgentLearningCandidateStatus.PROMOTED);
        candidate.setPromotedRef("memory:" + candidateId);
        candidate.setRollbackRef("memory:" + candidateId);
        when(candidateService.get(candidateId)).thenReturn(Mono.just(candidate));
        when(sessionMemoryVectorService.removeCuratedMemory(candidateId)).thenReturn(Mono.empty());
        when(candidateService.save(any(AgentLearningCandidate.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(candidateService.audit(eq(candidateId), eq(null), eq("candidate_rolled_back"), eq("qa-owner"), anyMap()))
                .thenReturn(Mono.just(event(candidateId)));

        StepVerifier.create(service.rollback(candidateId, request(AgentLearningPromotionMode.PROMOTE)))
                .assertNext(result -> assertThat(result.status()).isEqualTo(AgentLearningCandidateStatus.ROLLED_BACK))
                .verifyComplete();

        verify(sessionMemoryVectorService).removeCuratedMemory(candidateId);
    }

    @Test
    void rollbackPromotedExperienceMemoryArchivesRecordAndRemovesSecondaryIndex() {
        UUID candidateId = UUID.randomUUID();
        UUID recordId = UUID.randomUUID();
        AgentLearningCandidate candidate = candidate(candidateId, AgentLearningCandidateType.MEMORY_ENTRY, AgentLearningCandidateStatus.PROMOTED);
        candidate.setPromotedRef("experience:" + recordId);
        candidate.setRollbackRef("experience:" + recordId);
        when(candidateService.get(candidateId)).thenReturn(Mono.just(candidate));
        when(experienceMemoryService.archive(eq(recordId), eq("qa-owner"), any())).thenReturn(Mono.just(experienceRecord(recordId)));
        when(sessionMemoryVectorService.removeCuratedMemory(candidateId)).thenReturn(Mono.empty());
        when(candidateService.save(any(AgentLearningCandidate.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(candidateService.audit(eq(candidateId), eq(null), eq("candidate_rolled_back"), eq("qa-owner"), anyMap()))
                .thenReturn(Mono.just(event(candidateId)));

        StepVerifier.create(service.rollback(candidateId, request(AgentLearningPromotionMode.PROMOTE)))
                .assertNext(result -> assertThat(result.status()).isEqualTo(AgentLearningCandidateStatus.ROLLED_BACK))
                .verifyComplete();

        verify(experienceMemoryService).archive(eq(recordId), eq("qa-owner"), any());
        verify(sessionMemoryVectorService).removeCuratedMemory(candidateId);
    }

    @Test
    void skillProposalSupportsApprovalDryRunApplyAndRollbackFlow() {
        UUID candidateId = UUID.randomUUID();
        UUID skillId = UUID.randomUUID();
        UUID oldVersionId = UUID.randomUUID();
        UUID promotedVersionId = UUID.randomUUID();
        AgentLearningCandidate candidate = candidate(candidateId, AgentLearningCandidateType.SKILL_PATCH, AgentLearningCandidateStatus.EVALUATED);
        candidate.setTargetRef(skillId.toString());
        candidate.setRuntimeModeId("TMS_WORKER");
        candidate.setSourceTrajectoryId(UUID.randomUUID());
        candidate.setRationale("Evidence-backed skill update with enough replay context for promotion quality checks.");
        Map<String, Object> skillPatch = goodSkillPatch(skillId, oldVersionId);
        candidate.setPatchJson(AgentLearningJson.toObjectJson(skillPatch, new ObjectMapper()));
        when(candidateService.get(candidateId)).thenReturn(Mono.just(candidate));
        when(candidateService.patch(candidate)).thenReturn(skillPatch);
        when(candidateService.risk(candidate)).thenReturn(Map.of());
        when(evaluationService.latest(candidateId)).thenReturn(Mono.just(passedRun(candidateId)));
        when(candidateService.audit(eq(candidateId), eq(null), any(), eq("qa-owner"), anyMap()))
                .thenReturn(Mono.just(event(candidateId)));
        when(candidateService.save(any(AgentLearningCandidate.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(skillService.getSkill(skillId)).thenReturn(Mono.just(skillDetail(skillId, oldVersionId)));
        when(skillService.createVersion(eq(skillId), any(SkillDtos.CreateSkillVersionRequest.class)))
                .thenReturn(Mono.just(skillDetail(skillId, promotedVersionId)));
        stubSkillHardeningPass(skillId);
        when(databaseClient.sql(anyString()).bind(eq("skillId"), eq(skillId)).bind(eq("versionId"), eq(oldVersionId)).fetch().rowsUpdated())
                .thenReturn(Mono.just(1L));

        StepVerifier.create(service.promote(candidateId, request(AgentLearningPromotionMode.DRY_RUN)))
                .assertNext(result -> assertThat(result.promotedRef()).startsWith("dry-run:"))
                .verifyComplete();
        verify(skillService, never()).createVersion(eq(skillId), any(SkillDtos.CreateSkillVersionRequest.class));

        StepVerifier.create(service.promote(candidateId, request(AgentLearningPromotionMode.PROMOTE)))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentLearningCandidateStatus.PROMOTED);
                    assertThat(result.promotedRef()).isEqualTo("skillVersion:" + promotedVersionId);
                })
                .verifyComplete();

        StepVerifier.create(service.rollback(candidateId, request(AgentLearningPromotionMode.PROMOTE)))
                .assertNext(result -> assertThat(result.status()).isEqualTo(AgentLearningCandidateStatus.ROLLED_BACK))
                .verifyComplete();
    }

    @Test
    void skillPromotionBlocksScopeExpansionBeforeCreatingVersion() {
        UUID candidateId = UUID.randomUUID();
        UUID skillId = UUID.randomUUID();
        UUID oldVersionId = UUID.randomUUID();
        AgentLearningCandidate candidate = skillCandidate(candidateId, skillId);
        Map<String, Object> skillPatch = Map.of(
                "skillId", skillId.toString(),
                "baseVersionId", oldVersionId.toString(),
                "proposedSkillMd", goodSkillMarkdown(),
                "allowedRuntimeModes", List.of("TMS_WORKER", "ADMIN"),
                "sourceScope", Map.of("runtimeModes", List.of("TMS_WORKER")),
                "evidenceRefs", List.of("trace:0", "trajectory:" + candidate.getSourceTrajectoryId())
        );
        when(candidateService.get(candidateId)).thenReturn(Mono.just(candidate));
        when(candidateService.patch(candidate)).thenReturn(skillPatch);
        when(candidateService.risk(candidate)).thenReturn(Map.of());
        when(evaluationService.latest(candidateId)).thenReturn(Mono.just(passedRun(candidateId)));
        when(skillService.getSkill(skillId)).thenReturn(Mono.just(skillDetail(skillId, oldVersionId)));

        StepVerifier.create(service.promote(candidateId, request(AgentLearningPromotionMode.PROMOTE)))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(ResponseStatusException.class)
                        .hasMessageContaining("scope expansion"))
                .verify();

        verify(skillService, never()).createVersion(any(), any());
    }

    @Test
    void skillPromotionBlocksUnsafePatchBeforeCreatingVersion() {
        UUID candidateId = UUID.randomUUID();
        UUID skillId = UUID.randomUUID();
        UUID oldVersionId = UUID.randomUUID();
        AgentLearningCandidate candidate = skillCandidate(candidateId, skillId);
        Map<String, Object> skillPatch = goodSkillPatch(skillId, oldVersionId);
        when(candidateService.get(candidateId)).thenReturn(Mono.just(candidate));
        when(candidateService.patch(candidate)).thenReturn(skillPatch);
        when(candidateService.risk(candidate)).thenReturn(Map.of());
        when(evaluationService.latest(candidateId)).thenReturn(Mono.just(passedRun(candidateId)));
        when(skillService.getSkill(skillId)).thenReturn(Mono.just(skillDetail(skillId, oldVersionId)));
        when(skillSafetyChecker.assess(any(), any())).thenReturn(new SkillSafetyAssessment(
                false,
                true,
                false,
                false,
                false,
                false,
                false,
                "BLOCKED_BY_SAFETY",
                List.of(),
                List.of("candidate_contains_secret_like_value"),
                java.time.Instant.parse("2026-07-04T00:00:00Z")
        ));

        StepVerifier.create(service.promote(candidateId, request(AgentLearningPromotionMode.PROMOTE)))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(ResponseStatusException.class)
                        .hasMessageContaining("blocked by safety"))
                .verify();

        verify(skillService, never()).createVersion(any(), any());
    }

    @Test
    void skillPromotionBlocksDuplicateTargetOutsideSelectedSkill() {
        UUID candidateId = UUID.randomUUID();
        UUID skillId = UUID.randomUUID();
        UUID oldVersionId = UUID.randomUUID();
        UUID otherSkillId = UUID.randomUUID();
        AgentLearningCandidate candidate = skillCandidate(candidateId, skillId);
        Map<String, Object> skillPatch = goodSkillPatch(skillId, oldVersionId);
        when(candidateService.get(candidateId)).thenReturn(Mono.just(candidate));
        when(candidateService.patch(candidate)).thenReturn(skillPatch);
        when(candidateService.risk(candidate)).thenReturn(Map.of());
        when(evaluationService.latest(candidateId)).thenReturn(Mono.just(passedRun(candidateId)));
        when(skillService.getSkill(skillId)).thenReturn(Mono.just(skillDetail(skillId, oldVersionId)));
        when(skillSafetyChecker.assess(any(), any())).thenReturn(safeAssessment());
        when(skillDuplicateDetector.assess(any())).thenReturn(Mono.just(new SkillDuplicateAssessment(
                DuplicateRiskLevel.EXACT,
                otherSkillId,
                "other-skill",
                0.95,
                "reject_or_merge_existing_skill",
                List.of("exact duplicate")
        )));

        StepVerifier.create(service.promote(candidateId, request(AgentLearningPromotionMode.PROMOTE)))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(ResponseStatusException.class)
                        .hasMessageContaining("duplicate risk"))
                .verify();

        verify(skillService, never()).createVersion(any(), any());
    }

    @Test
    void skillPromotionBlocksLowQualityBeforeCreatingVersion() {
        UUID candidateId = UUID.randomUUID();
        UUID skillId = UUID.randomUUID();
        UUID oldVersionId = UUID.randomUUID();
        AgentLearningCandidate candidate = skillCandidate(candidateId, skillId);
        Map<String, Object> skillPatch = goodSkillPatch(skillId, oldVersionId);
        when(candidateService.get(candidateId)).thenReturn(Mono.just(candidate));
        when(candidateService.patch(candidate)).thenReturn(skillPatch);
        when(candidateService.risk(candidate)).thenReturn(Map.of());
        when(evaluationService.latest(candidateId)).thenReturn(Mono.just(passedRun(candidateId)));
        when(skillService.getSkill(skillId)).thenReturn(Mono.just(skillDetail(skillId, oldVersionId)));
        when(skillSafetyChecker.assess(any(), any())).thenReturn(safeAssessment());
        when(skillDuplicateDetector.assess(any())).thenReturn(Mono.just(noDuplicate()));
        when(skillQualityScorer.score(any(), any(), any())).thenReturn(new SkillQualityScore(
                0.4,
                0.95,
                1.0,
                0.4,
                0.0,
                0.6,
                0.45,
                List.of("too_weak")
        ));

        StepVerifier.create(service.promote(candidateId, request(AgentLearningPromotionMode.PROMOTE)))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(ResponseStatusException.class)
                        .hasMessageContaining("quality score"))
                .verify();

        verify(skillService, never()).createVersion(any(), any());
    }

    private AgentLearningPromotionRequest request(AgentLearningPromotionMode mode) {
        return new AgentLearningPromotionRequest("qa-owner", "manual approval in test", mode);
    }

    private AgentLearningCandidate candidate(UUID id, AgentLearningCandidateType type, AgentLearningCandidateStatus status) {
        AgentLearningCandidate candidate = new AgentLearningCandidate();
        candidate.setId(id);
        candidate.setCandidateType(type.name());
        candidate.setStatus(status.name());
        candidate.setGateVerdict(AgentLearningGateVerdict.PASSED.name());
        candidate.setSummary("summary");
        candidate.setPatchJson("{\"content\":\"memory\"}");
        candidate.setRiskJson("{}");
        return candidate;
    }

    private AgentLearningCandidate skillCandidate(UUID candidateId, UUID skillId) {
        AgentLearningCandidate candidate = candidate(candidateId, AgentLearningCandidateType.SKILL_PATCH, AgentLearningCandidateStatus.EVALUATED);
        candidate.setTargetRef(skillId.toString());
        candidate.setRuntimeModeId("TMS_WORKER");
        candidate.setSourceAgent("agent-skill-curator");
        candidate.setSourceTrajectoryId(UUID.randomUUID());
        candidate.setRationale("Evidence-backed skill update with enough replay context for promotion quality checks.");
        return candidate;
    }

    private Map<String, Object> goodSkillPatch(UUID skillId, UUID oldVersionId) {
        return Map.of(
                "skillId", skillId.toString(),
                "baseVersionId", oldVersionId.toString(),
                "proposedSkillMd", goodSkillMarkdown(),
                "allowedRuntimeModes", List.of("TMS_WORKER"),
                "sourceScope", Map.of("runtimeModes", List.of("TMS_WORKER"), "agentIds", List.of("agent-skill-curator")),
                "evidenceRefs", List.of("trace:0", "trajectory:1", "evaluation:1"),
                "eventNames", List.of("agent_runtime_started", "tool_completed", "evaluation_completed")
        );
    }

    private String goodSkillMarkdown() {
        return """
                # Runtime Skill

                ## When to use

                Use this skill when the same runtime mode needs a reviewed, evidence-backed testing workflow.

                ## Procedure

                1. Read scoped evidence before changing any artifact.
                2. Keep the workflow inside the selected runtime mode.
                3. Record the result and rollback reference.

                ## Safety

                Do not store secrets, expand permissions, or bypass manual approvals.
                """;
    }

    private void stubSkillHardeningPass(UUID skillId) {
        when(skillSafetyChecker.assess(any(), any())).thenReturn(safeAssessment());
        when(skillDuplicateDetector.assess(any())).thenReturn(Mono.just(new SkillDuplicateAssessment(
                DuplicateRiskLevel.NEAR,
                skillId,
                "runtime-skill",
                0.72,
                "update_existing_skill",
                List.of("same target skill")
        )));
        when(skillQualityScorer.score(any(), any(), any())).thenReturn(goodQualityScore());
    }

    private SkillSafetyAssessment safeAssessment() {
        return new SkillSafetyAssessment(
                true,
                false,
                false,
                false,
                false,
                false,
                false,
                "SAFE_TO_PROPOSE",
                List.of(),
                List.of(),
                java.time.Instant.parse("2026-07-04T00:00:00Z")
        );
    }

    private SkillDuplicateAssessment noDuplicate() {
        return new SkillDuplicateAssessment(DuplicateRiskLevel.NONE, null, "", 0.0, "create_allowed", List.of());
    }

    private SkillQualityScore goodQualityScore() {
        return new SkillQualityScore(
                0.82,
                0.96,
                1.0,
                0.78,
                0.1,
                0.65,
                0.82,
                List.of("candidate_has_reusable_procedure")
        );
    }

    private AgentLearningEvaluationRun passedRun(UUID candidateId) {
        AgentLearningEvaluationRun run = new AgentLearningEvaluationRun();
        run.setId(UUID.randomUUID());
        run.setCandidateId(candidateId);
        run.setStatus(AgentLearningEvaluationStatus.PASSED.name());
        run.setGateVerdict(AgentLearningGateVerdict.PASSED.name());
        return run;
    }

    private AgentLearningCandidateEvent event(UUID candidateId) {
        AgentLearningCandidateEvent event = new AgentLearningCandidateEvent();
        event.setId(UUID.randomUUID());
        event.setCandidateId(candidateId);
        event.setEventType("test");
        return event;
    }

    private AgentExperienceRecord experienceRecord(UUID id) {
        AgentExperienceRecord record = new AgentExperienceRecord();
        record.setId(id);
        record.setStatus(ExperienceStatus.ACTIVE.name());
        record.setTitle("Успешный паттерн");
        return record;
    }

    private SkillDtos.SkillDetailResponse skillDetail(UUID skillId, UUID currentVersionId) {
        SkillDtos.SkillVersionResponse version = currentVersionId == null ? null : new SkillDtos.SkillVersionResponse(
                currentVersionId,
                skillId,
                2,
                "updated",
                "# Skill\n\nUpdated body",
                "hash",
                "valid",
                java.util.List.of(),
                java.time.OffsetDateTime.parse("2026-07-04T00:00:00Z")
        );
        SkillDtos.SkillSummaryResponse summary = new SkillDtos.SkillSummaryResponse(
                skillId,
                "runtime-skill",
                "Runtime Skill",
                "Test skill",
                "active",
                "workspace",
                "manual",
                null,
                null,
                currentVersionId,
                version == null ? null : version.versionNumber(),
                "hash",
                "valid",
                0,
                java.time.OffsetDateTime.parse("2026-07-04T00:00:00Z"),
                java.time.OffsetDateTime.parse("2026-07-04T00:00:00Z")
        );
        return new SkillDtos.SkillDetailResponse(
                summary,
                version,
                version == null ? java.util.List.of() : java.util.List.of(version),
                java.util.List.of(),
                java.util.List.of()
        );
    }
}
