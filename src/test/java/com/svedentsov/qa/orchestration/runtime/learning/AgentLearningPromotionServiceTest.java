package com.svedentsov.qa.orchestration.runtime.learning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.memory.AgentExperienceCreateRequest;
import com.svedentsov.qa.orchestration.memory.AgentExperienceMemoryService;
import com.svedentsov.qa.orchestration.memory.AgentExperienceRecord;
import com.svedentsov.qa.orchestration.memory.ExperienceStatus;
import com.svedentsov.qa.orchestration.runtime.AgentSessionMemoryVectorService;
import com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryService;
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
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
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

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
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
    void promotionRejectsPassedResultBoundToAnotherCandidateRevision() {
        UUID candidateId = UUID.randomUUID();
        AgentLearningCandidate candidate = candidate(
                candidateId,
                AgentLearningCandidateType.MEMORY_ENTRY,
                AgentLearningCandidateStatus.EVALUATED
        );
        AgentLearningEvaluationRun run = passedRun(candidate);
        run.setCandidateRevisionId(UUID.randomUUID());
        when(candidateService.get(candidateId)).thenReturn(Mono.just(candidate));
        when(evaluationService.latest(candidateId)).thenReturn(Mono.just(run));

        StepVerifier.create(service.promote(candidateId, request(AgentLearningPromotionMode.PROMOTE)))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(ResponseStatusException.class)
                        .hasMessageContaining("not a positive proof"))
                .verify();

        verify(experienceMemoryService, never()).create(any());
        verify(skillService, never()).createVersion(any(), any());
    }

    @Test
    void promotionRejectsPostRunCandidateFromNonProductionEvidence() {
        UUID candidateId = UUID.randomUUID();
        AgentLearningCandidate candidate = candidate(
                candidateId,
                AgentLearningCandidateType.MEMORY_ENTRY,
                AgentLearningCandidateStatus.EVALUATED
        );
        when(candidateService.get(candidateId)).thenReturn(Mono.just(candidate));
        when(candidateService.patch(candidate)).thenReturn(Map.of(
                "source", "post_run_review",
                "evidenceProvenance", "SYNTHETIC",
                "productionLearningEligible", false
        ));

        StepVerifier.create(service.promote(candidateId, request(AgentLearningPromotionMode.PROMOTE)))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(ResponseStatusException.class)
                        .hasMessageContaining("provenance does not permit"))
                .verify();

        verify(evaluationService, never()).latest(any());
        verify(experienceMemoryService, never()).create(any());
        verify(skillService, never()).createVersion(any(), any());
    }

    @Test
    void promotionRejectsCandidateExcludedByHistoricalIntegrityAudit() {
        UUID candidateId = UUID.randomUUID();
        AgentLearningCandidate candidate = candidate(
                candidateId,
                AgentLearningCandidateType.MEMORY_ENTRY,
                AgentLearningCandidateStatus.EVALUATED
        );
        candidate.setIntegrityStatus("UNVERIFIABLE_LEGACY_EVIDENCE");
        candidate.setIntegrityReason("LEGACY_PROVENANCE_NOT_PROVABLE");
        candidate.setExcludedFromLearning(true);
        when(candidateService.get(candidateId)).thenReturn(Mono.just(candidate));

        StepVerifier.create(service.promote(candidateId, request(AgentLearningPromotionMode.PROMOTE)))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(ResponseStatusException.class)
                        .hasMessageContaining("excluded by orchestration integrity audit"))
                .verify();

        verify(evaluationService, never()).latest(any());
        verify(experienceMemoryService, never()).create(any());
        verify(skillService, never()).createVersion(any(), any());
    }

    @Test
    void dryRunRequiresGateButDoesNotApplySideEffects() {
        UUID candidateId = UUID.randomUUID();
        AgentLearningCandidate candidate = candidate(candidateId, AgentLearningCandidateType.MEMORY_ENTRY, AgentLearningCandidateStatus.EVALUATED);
        candidate.setRollbackRef("memory:none");
        when(candidateService.get(candidateId)).thenReturn(Mono.just(candidate));
        when(evaluationService.latest(candidateId)).thenReturn(Mono.just(passedRun(candidate)));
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
        when(evaluationService.latest(candidateId)).thenReturn(Mono.just(passedRun(candidate)));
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
        when(evaluationService.latest(candidateId)).thenReturn(Mono.just(passedRun(candidate)));

        StepVerifier.create(service.promote(candidateId, new AgentLearningPromotionRequest("", "", AgentLearningPromotionMode.PROMOTE)))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(ResponseStatusException.class)
                        .hasMessageContaining("Manual approval actor and reason are required"))
                .verify();

        verify(skillService, never()).createVersion(any(), any());
    }

    @Test
    void legacyCanaryPromotionCannotBypassReviewedCanaryFlow() {
        UUID candidateId = UUID.randomUUID();
        AgentLearningCandidate candidate = candidate(candidateId, AgentLearningCandidateType.TEST_MATRIX_UPDATE, AgentLearningCandidateStatus.EVALUATED);
        when(candidateService.get(candidateId)).thenReturn(Mono.just(candidate));
        when(evaluationService.latest(candidateId)).thenReturn(Mono.just(passedRun(candidate)));

        StepVerifier.create(service.promote(candidateId, request(AgentLearningPromotionMode.CANARY)))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(ResponseStatusException.class)
                        .hasMessageContaining("reviewed canary start operation"))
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
        when(evaluationService.latest(candidateId)).thenReturn(Mono.just(passedRun(candidate)));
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
        when(evaluationService.latest(candidateId)).thenReturn(Mono.just(passedRun(candidate)));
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
        when(evaluationService.latest(candidateId)).thenReturn(Mono.just(passedRun(candidate)));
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
        when(evaluationService.latest(candidateId)).thenReturn(Mono.just(passedRun(candidate)));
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
        when(evaluationService.latest(candidateId)).thenReturn(Mono.just(passedRun(candidate)));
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

    @Test
    void promotionPrerequisiteRulesCoverIntegrityStatusGateProvenanceEvaluationAndApproval() {
        AgentLearningCandidate candidate = candidate(
                UUID.randomUUID(), AgentLearningCandidateType.MEMORY_ENTRY, AgentLearningCandidateStatus.EVALUATED);

        candidate.setEvidencePackageId(null);
        verifyMonoError(invoke("requirePromotable", new Class<?>[]{AgentLearningCandidate.class}, candidate),
                "verified immutable evidence");
        candidate.setEvidencePackageId(UUID.randomUUID());
        candidate.setEvidencePackageHash(null);
        verifyMonoError(invoke("requirePromotable", new Class<?>[]{AgentLearningCandidate.class}, candidate),
                "verified immutable evidence");
        candidate.setEvidencePackageHash("not-a-hash");
        verifyMonoError(invoke("requirePromotable", new Class<?>[]{AgentLearningCandidate.class}, candidate),
                "verified immutable evidence");
        candidate.setEvidencePackageHash("a".repeat(64));
        candidate.setIntegrityStatus("UNVERIFIED");
        verifyMonoError(invoke("requirePromotable", new Class<?>[]{AgentLearningCandidate.class}, candidate),
                "verified immutable evidence");
        candidate.setIntegrityStatus("VERIFIED_IMMUTABLE_EVIDENCE");
        candidate.setStatus(AgentLearningCandidateStatus.BLOCKED.name());
        verifyMonoError(invoke("requirePromotable", new Class<?>[]{AgentLearningCandidate.class}, candidate),
                "blocked by learning gate");
        candidate.setStatus(AgentLearningCandidateStatus.EVALUATED.name());
        candidate.setGateVerdict(AgentLearningGateVerdict.FAILED.name());
        verifyMonoError(invoke("requirePromotable", new Class<?>[]{AgentLearningCandidate.class}, candidate),
                "blocked by learning gate");
        candidate.setGateVerdict(AgentLearningGateVerdict.PASSED.name());
        candidate.setStatus(AgentLearningCandidateStatus.DRAFT.name());
        verifyMonoError(invoke("requirePromotable", new Class<?>[]{AgentLearningCandidate.class}, candidate),
                "evaluated before promotion");
        candidate.setStatus(AgentLearningCandidateStatus.EVALUATED.name());
        StepVerifier.create(this.<Mono<Void>>invoke(
                        "requirePromotable", new Class<?>[]{AgentLearningCandidate.class}, candidate))
                .verifyComplete();
        candidate.setStatus(AgentLearningCandidateStatus.CANARY.name());
        StepVerifier.create(this.<Mono<Void>>invoke(
                        "requirePromotable", new Class<?>[]{AgentLearningCandidate.class}, candidate))
                .verifyComplete();

        when(candidateService.patch(candidate)).thenReturn(Map.of());
        StepVerifier.create(this.<Mono<Void>>invoke(
                        "requireEligibleEvidenceProvenance", new Class<?>[]{AgentLearningCandidate.class}, candidate))
                .verifyComplete();
        when(candidateService.patch(candidate)).thenReturn(Map.of(
                "source", "post_run_review", "evidenceProvenance", "REAL", "productionLearningEligible", true));
        StepVerifier.create(this.<Mono<Void>>invoke(
                        "requireEligibleEvidenceProvenance", new Class<?>[]{AgentLearningCandidate.class}, candidate))
                .verifyComplete();
        when(candidateService.patch(candidate)).thenReturn(Map.of(
                "source", "post_run_review", "evidenceProvenance", "SYNTHETIC", "productionLearningEligible", true));
        verifyMonoError(invoke("requireEligibleEvidenceProvenance",
                new Class<?>[]{AgentLearningCandidate.class}, candidate), "provenance does not permit");

        properties.setEvaluationRequiredForPromotion(false);
        StepVerifier.create(this.<Mono<Void>>invoke(
                        "requireEvaluation", new Class<?>[]{AgentLearningCandidate.class}, candidate))
                .verifyComplete();
        properties.setEvaluationRequiredForPromotion(true);
        AgentLearningEvaluationRun failed = passedRun(candidate);
        failed.setGateVerdict(AgentLearningGateVerdict.NEEDS_REVIEW.name());
        when(evaluationService.latest(candidate.getId())).thenReturn(Mono.just(failed));
        verifyMonoError(invoke("requireEvaluation", new Class<?>[]{AgentLearningCandidate.class}, candidate),
                "does not permit promotion");

        candidate.setCandidateType(AgentLearningCandidateType.MEMORY_ENTRY.name());
        StepVerifier.create(this.<Mono<Void>>invoke("requireManualApproval",
                        new Class<?>[]{AgentLearningCandidate.class, AgentLearningPromotionRequest.class},
                        candidate, null))
                .verifyComplete();
        candidate.setCandidateType(AgentLearningCandidateType.MODE_POLICY_TUNING.name());
        verifyMonoError(invoke("requireManualApproval",
                new Class<?>[]{AgentLearningCandidate.class, AgentLearningPromotionRequest.class},
                candidate, new AgentLearningPromotionRequest(" ", "reason", AgentLearningPromotionMode.PROMOTE)),
                "Manual approval actor and reason");
        StepVerifier.create(this.<Mono<Void>>invoke("requireManualApproval",
                        new Class<?>[]{AgentLearningCandidate.class, AgentLearningPromotionRequest.class},
                        candidate, request(AgentLearningPromotionMode.PROMOTE)))
                .verifyComplete();
    }

    @Test
    void scalarSelectorsAndReferenceParsersCoverNullBlankFallbackAndPrefixBranches() {
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        AgentLearningCandidate candidate = candidate(
                UUID.randomUUID(), AgentLearningCandidateType.MEMORY_ENTRY, AgentLearningCandidateStatus.EVALUATED);
        candidate.setTargetRef("skill:" + secondId);

        assertThat((String) invoke("firstText", new Class<?>[]{Map.class, String[].class}, null,
                new String[]{"a"})).isNull();
        assertThat((String) invoke("firstText", new Class<?>[]{Map.class, String[].class}, Map.of(),
                new String[]{"a"})).isNull();
        assertThat((String) invoke("firstText", new Class<?>[]{Map.class, String[].class},
                Map.of("a", " ", "b", " value "), new String[]{"a", "b"})).isEqualTo("value");
        assertThat((Object) invoke("firstValue", new Class<?>[]{Map.class, Map.class, String.class},
                null, Map.of("k", "second"), "k")).isEqualTo("second");
        assertThat((Object) invoke("firstValue", new Class<?>[]{Map.class, Map.class, String.class},
                Map.of("k", "first"), Map.of("k", "second"), "k")).isEqualTo("first");
        assertThat((Object) invoke("firstValue", new Class<?>[]{Map.class, Map.class, String.class},
                Map.of(), null, "k")).isNull();
        assertThat((Object) invoke("firstPresent", new Class<?>[]{Object[].class}, (Object) null)).isNull();
        assertThat((Object) invoke("firstPresent", new Class<?>[]{Object[].class},
                (Object) new Object[]{null, " ", List.of(), "winner"})).isEqualTo("winner");
        assertThat((Object) invoke("firstPresent", new Class<?>[]{Object[].class},
                (Object) new Object[]{List.of("item")})).isEqualTo(List.of("item"));

        assertThat(this.<Map<String, Object>>invoke("firstMap",
                new Class<?>[]{Map.class, Map.class, String.class}, Map.of("k", "text"), null, "k")).isEmpty();
        Map<Object, Object> values = new LinkedHashMap<>();
        values.put(null, "ignored");
        values.put(7, "seven");
        assertThat(this.<Map<String, Object>>invoke("firstMap",
                new Class<?>[]{Map.class, Map.class, String.class}, Map.of("k", values), null, "k"))
                .containsOnlyKeys("7");

        assertThat((UUID) invoke("skillId", new Class<?>[]{AgentLearningCandidate.class, Map.class},
                candidate, Map.of("skillId", firstId.toString()))).isEqualTo(firstId);
        assertThat((UUID) invoke("skillId", new Class<?>[]{AgentLearningCandidate.class, Map.class},
                candidate, Map.of())).isEqualTo(secondId);
        assertThat((UUID) invoke("baselineVersionId", new Class<?>[]{Map.class},
                Map.of("baselineVersionRef", "skillVersion:" + firstId))).isEqualTo(firstId);
        assertThat((String) invoke("versionRefValue", new Class<?>[]{String.class}, (Object) null)).isNull();
        assertThat((String) invoke("versionRefValue", new Class<?>[]{String.class}, " ")).isNull();
        assertThat((String) invoke("versionRefValue", new Class<?>[]{String.class}, " plain ")).isEqualTo("plain");
        assertThat((String) invoke("firstNonBlank", new Class<?>[]{String[].class}, (Object) null)).isEmpty();
        assertThat((String) invoke("firstNonBlank", new Class<?>[]{String[].class},
                (Object) new String[]{null, " ", " value "})).isEqualTo("value");
        assertThat((String) invoke("firstNonBlank", new Class<?>[]{String[].class},
                (Object) new String[]{})).isEmpty();
        assertThat((String) invoke("firstNonBlankRaw", new Class<?>[]{String[].class}, (Object) null)).isEmpty();
        assertThat((String) invoke("firstNonBlankRaw", new Class<?>[]{String[].class},
                (Object) new String[]{" ", " raw "})).isEqualTo("raw");

        assertThat((UUID) invoke("parseUuid", new Class<?>[]{String.class}, (Object) null)).isNull();
        assertThat((UUID) invoke("parseUuid", new Class<?>[]{String.class}, " ")).isNull();
        assertThat((UUID) invoke("parseUuid", new Class<?>[]{String.class}, "bad")).isNull();
        assertThat((UUID) invoke("parseUuid", new Class<?>[]{String.class}, "skill:" + firstId)).isEqualTo(firstId);
        assertThat((UUID) invoke("firstUuid", new Class<?>[]{Map.class, Map.class, String[].class},
                Map.of(), Map.of("id", secondId.toString()), new String[]{"id"})).isEqualTo(secondId);
        assertThat((UUID) invoke("firstUuid", new Class<?>[]{Map.class, Map.class, String[].class},
                Map.of("id", firstId.toString()), Map.of("id", secondId.toString()), new String[]{"id"}))
                .isEqualTo(firstId);
        assertThat((UUID) invoke("firstUuid", new Class<?>[]{Map.class, Map.class, String[].class},
                Map.of(), Map.of(), new String[]{"id"})).isNull();
        assertThat((UUID) invoke("refUuid", new Class<?>[]{String.class, String.class}, null, "experience:")).isNull();
        assertThat((UUID) invoke("refUuid", new Class<?>[]{String.class, String.class}, "experience:x", null)).isNull();
        assertThat((UUID) invoke("refUuid", new Class<?>[]{String.class, String.class}, "memory:x", "experience:")).isNull();
        assertThat((UUID) invoke("refUuid", new Class<?>[]{String.class, String.class},
                "experience:" + firstId, "experience:")).isEqualTo(firstId);
        candidate.setPromotedRef("experience:bad");
        candidate.setRollbackRef("experience:" + secondId);
        assertThat((UUID) invoke("experienceRecordId", new Class<?>[]{AgentLearningCandidate.class}, candidate))
                .isEqualTo(secondId);
        candidate.setPromotedRef("experience:" + firstId);
        assertThat((UUID) invoke("experienceRecordId", new Class<?>[]{AgentLearningCandidate.class}, candidate))
                .isEqualTo(firstId);
    }

    @Test
    void memoryProjectionHelpersCoverFailureSuccessDefaultsScopeEvidenceTagsAndScalars() {
        AgentLearningCandidate candidate = candidate(
                UUID.fromString("12345678-0000-0000-0000-000000000000"),
                AgentLearningCandidateType.MEMORY_ENTRY, AgentLearningCandidateStatus.EVALUATED);
        candidate.setSummary(null);
        candidate.setRationale(null);
        candidate.setRuntimeModeId(null);
        candidate.setTargetRef(null);
        candidate.setSourceAgent(null);
        candidate.setSourceTrajectoryId(null);

        assertThat((com.svedentsov.qa.orchestration.memory.ExperienceType) invoke(
                "memoryType", new Class<?>[]{AgentLearningCandidate.class, Map.class, Map.class},
                null, Map.of(), Map.of())).isEqualTo(com.svedentsov.qa.orchestration.memory.ExperienceType.SUCCESS_PATTERN);
        assertThat((com.svedentsov.qa.orchestration.memory.ExperienceType) invoke(
                "memoryType", new Class<?>[]{AgentLearningCandidate.class, Map.class, Map.class},
                candidate, Map.of("content", "tool_failure"), Map.of()))
                .isEqualTo(com.svedentsov.qa.orchestration.memory.ExperienceType.FAILURE_LESSON);
        for (String signal : List.of("failed", "failure", "denied", "blocked", "error")) {
            assertThat((com.svedentsov.qa.orchestration.memory.ExperienceType) invoke(
                    "memoryType", new Class<?>[]{AgentLearningCandidate.class, Map.class, Map.class},
                    null, Map.of("content", signal), Map.of()))
                    .isEqualTo(com.svedentsov.qa.orchestration.memory.ExperienceType.FAILURE_LESSON);
        }

        assertThat((String) invoke("title", new Class<?>[]{AgentLearningCandidate.class, Map.class},
                candidate, Map.of())).isEqualTo("Learning memory candidate 12345678");
        String longTitle = "x".repeat(200);
        assertThat((String) invoke("title", new Class<?>[]{AgentLearningCandidate.class, Map.class},
                candidate, Map.of("title", longTitle))).hasSize(160);
        assertThat(this.<List<String>>invoke("applicability",
                new Class<?>[]{AgentLearningCandidate.class, Map.class}, candidate, Map.of()))
                .containsExactly("agent-runtime");
        assertThat(this.<List<String>>invoke("applicability",
                new Class<?>[]{AgentLearningCandidate.class, Map.class}, null, Map.of()))
                .containsExactly("agent-runtime");
        candidate.setRuntimeModeId(" ");
        candidate.setTargetRef(" ");
        assertThat(this.<List<String>>invoke("applicability",
                new Class<?>[]{AgentLearningCandidate.class, Map.class}, candidate, Map.of()))
                .containsExactly("agent-runtime");
        candidate.setRuntimeModeId("TMS_WORKER");
        candidate.setTargetRef("target");
        assertThat(this.<List<String>>invoke("applicability",
                new Class<?>[]{AgentLearningCandidate.class, Map.class}, candidate,
                Map.of("applicability", List.of("payments"))))
                .containsExactly("payments", "runtimeMode:TMS_WORKER", "targetRef:target");

        assertThat(this.<List<String>>invoke("constraints", new Class<?>[]{Map.class, Map.class},
                Map.of("constraints", List.of("keep scope"), "scopeExpansion", "true"), Map.of()))
                .contains("keep scope", "Scope expansion requires manual review");
        candidate.setSourceAgent("curator");
        assertThat(this.<List<String>>invoke("agentIds", new Class<?>[]{AgentLearningCandidate.class, Map.class},
                candidate, Map.of())).containsExactly("curator");
        assertThat(this.<List<String>>invoke("agentIds", new Class<?>[]{AgentLearningCandidate.class, Map.class},
                candidate, Map.of("agentIds", List.of("explicit")))).containsExactly("explicit");
        assertThat(this.<List<String>>invoke("agentIds", new Class<?>[]{AgentLearningCandidate.class, Map.class},
                null, Map.of())).isEmpty();
        candidate.setSourceAgent(" ");
        assertThat(this.<List<String>>invoke("agentIds", new Class<?>[]{AgentLearningCandidate.class, Map.class},
                candidate, Map.of())).isEmpty();

        UUID trajectory = UUID.randomUUID();
        candidate.setSourceTrajectoryId(trajectory);
        assertThat(this.<List<String>>invoke("evidenceRefs", new Class<?>[]{AgentLearningCandidate.class, Map.class},
                candidate, Map.of("evidenceRefs", List.of("trajectory:" + trajectory))))
                .containsExactly("trajectory:" + trajectory);
        assertThat(this.<List<String>>invoke("evidenceRefs", new Class<?>[]{AgentLearningCandidate.class, Map.class},
                null, Map.of())).isEmpty();
        assertThat(this.<List<String>>invoke("tags",
                new Class<?>[]{AgentLearningCandidate.class, Map.class, Map.class},
                candidate, Map.of("tags", List.of("custom", "learning")), Map.of("error", true)))
                .contains("custom", "learning", "agent-learning", "memory_entry", "TMS_WORKER", "failure")
                .doesNotHaveDuplicates();
        List<Object> rawTags = new ArrayList<>();
        rawTags.add(null);
        rawTags.add(" ");
        rawTags.add("custom");
        assertThat(this.<List<String>>invoke("tags",
                new Class<?>[]{AgentLearningCandidate.class, Map.class, Map.class},
                null, Map.of("tags", rawTags), Map.of()))
                .contains("custom", "learning", "agent-learning", "success")
                .doesNotContainNull();

        assertThat(this.<List<String>>invoke("stringList", new Class<?>[]{Object.class},
                List.of(" ", "a", 2))).containsExactly("a", "2");
        assertThat(this.<List<String>>invoke("stringList", new Class<?>[]{Object.class}, " value "))
                .containsExactly("value");
        assertThat(this.<List<String>>invoke("stringList", new Class<?>[]{Object.class}, (Object) null)).isEmpty();
        assertThat(this.<List<String>>invoke("stringList", new Class<?>[]{Object.class}, List.of())).isEmpty();
        assertThat(this.<List<String>>invoke("stringList", new Class<?>[]{Object.class}, " ")).isEmpty();
        assertThat(this.<Set<String>>invoke("stringSet", new Class<?>[]{Object.class},
                List.of("a", " a ", " "))).containsExactly("a");
        assertThat(this.<Set<String>>invoke("stringSet", new Class<?>[]{Object.class}, (Object) null)).isEmpty();
        assertThat(bool("truthy", new Class<?>[]{Object.class}, true)).isTrue();
        assertThat(bool("truthy", new Class<?>[]{Object.class}, false)).isFalse();
        assertThat(bool("truthy", new Class<?>[]{Object.class}, " true ")).isTrue();
        assertThat(bool("truthy", new Class<?>[]{Object.class}, "false")).isFalse();
        assertThat(bool("truthy", new Class<?>[]{Object.class}, 1)).isFalse();
        assertThat(this.<Map<String, Object>>invoke("safeMap", new Class<?>[]{Map.class}, (Object) null)).isEmpty();
        assertThat((String) invoke("shortId", new Class<?>[]{UUID.class}, (Object) null)).isEqualTo("unknown");
    }

    @Test
    void enumRequestAndTextFallbackHelpersCoverInvalidNullAndExplicitValues() {
        AgentLearningCandidate candidate = new AgentLearningCandidate();
        candidate.setId(UUID.randomUUID());
        candidate.setStatus(null);
        candidate.setCandidateType("BAD");
        assertThat((AgentLearningCandidateStatus) invoke("status",
                new Class<?>[]{AgentLearningCandidate.class}, candidate)).isEqualTo(AgentLearningCandidateStatus.DRAFT);
        assertThat((AgentLearningCandidateType) invoke("type",
                new Class<?>[]{AgentLearningCandidate.class}, candidate)).isEqualTo(AgentLearningCandidateType.MEMORY_ENTRY);
        candidate.setStatus(AgentLearningCandidateStatus.PROMOTED.name());
        candidate.setCandidateType(AgentLearningCandidateType.PROMPT_PATCH.name());
        assertThat((AgentLearningCandidateStatus) invoke("status",
                new Class<?>[]{AgentLearningCandidate.class}, candidate)).isEqualTo(AgentLearningCandidateStatus.PROMOTED);
        assertThat((AgentLearningCandidateType) invoke("type",
                new Class<?>[]{AgentLearningCandidate.class}, candidate)).isEqualTo(AgentLearningCandidateType.PROMPT_PATCH);
        assertThat((AgentLearningGateVerdict) invoke("gateVerdict", new Class<?>[]{String.class}, (Object) null))
                .isEqualTo(AgentLearningGateVerdict.NEEDS_REVIEW);
        assertThat((AgentLearningGateVerdict) invoke("gateVerdict", new Class<?>[]{String.class}, "PASSED"))
                .isEqualTo(AgentLearningGateVerdict.PASSED);

        AgentLearningPromotionRequest safe = invoke("safe", new Class<?>[]{AgentLearningPromotionRequest.class},
                (Object) null);
        assertThat(safe.actor()).isEqualTo("agent-learning");
        assertThat(safe.promotionMode()).isEqualTo(AgentLearningPromotionMode.PROMOTE);
        AgentLearningPromotionRequest explicit = new AgentLearningPromotionRequest(" actor ", " reason ",
                AgentLearningPromotionMode.DRY_RUN);
        assertThat((AgentLearningPromotionRequest) invoke("safe",
                new Class<?>[]{AgentLearningPromotionRequest.class}, explicit)).isSameAs(explicit);
        assertThat((String) invoke("actor", new Class<?>[]{AgentLearningPromotionRequest.class},
                new AgentLearningPromotionRequest(" ", "", null))).isEqualTo("agent-learning");
        assertThat((String) invoke("actor", new Class<?>[]{AgentLearningPromotionRequest.class},
                new AgentLearningPromotionRequest(null, null, null))).isEqualTo("agent-learning");
        assertThat((String) invoke("actor", new Class<?>[]{AgentLearningPromotionRequest.class}, explicit))
                .isEqualTo("actor");
        assertThat((String) invoke("reason",
                new Class<?>[]{AgentLearningPromotionRequest.class, String.class},
                new AgentLearningPromotionRequest("a", " ", null), "fallback")).isEqualTo("fallback");
        assertThat((String) invoke("reason",
                new Class<?>[]{AgentLearningPromotionRequest.class, String.class}, explicit, "fallback"))
                .isEqualTo("reason");
        assertThat((String) invoke("reason",
                new Class<?>[]{AgentLearningPromotionRequest.class, String.class},
                new AgentLearningPromotionRequest("actor", null, null), "fallback")).isEqualTo("fallback");
        assertThat((String) invoke("nullToEmpty", new Class<?>[]{String.class}, (Object) null)).isEmpty();
        assertThat((String) invoke("trimToNull", new Class<?>[]{String.class}, " ")).isNull();
        assertThat((String) invoke("trimToNull", new Class<?>[]{String.class}, (Object) null)).isNull();
        assertThat((String) invoke("trimToNull", new Class<?>[]{String.class}, " x ")).isEqualTo("x");

        candidate.setPromotedRef("promoted");
        candidate.setRollbackRef(null);
        candidate.setDecidedAt(Instant.parse("2026-07-04T01:02:03Z"));
        AgentLearningPromotionResult result = invoke("result",
                new Class<?>[]{AgentLearningCandidate.class, UUID.class}, candidate, UUID.randomUUID());
        assertThat(result.createdAt()).isEqualTo(candidate.getDecidedAt());
        candidate.setDecidedAt(null);
        assertThat(((AgentLearningPromotionResult) invoke("result",
                new Class<?>[]{AgentLearningCandidate.class, UUID.class}, candidate, UUID.randomUUID())).createdAt())
                .isNotNull();

        properties.setEnabled(false);
        assertThatThrownBy(() -> invoke("ensureEnabled", new Class<?>[]{}))
                .isInstanceOf(ResponseStatusException.class);
        properties.setEnabled(true);
        invoke("ensureEnabled", new Class<?>[]{});
    }

    @Test
    void memoryRequestPreservesReviewForGlobalUnscopedCandidateAndNullCoordinates() {
        AgentLearningCandidate candidate = candidate(
                UUID.randomUUID(), AgentLearningCandidateType.MEMORY_ENTRY,
                AgentLearningCandidateStatus.EVALUATED);
        candidate.setId(null);
        candidate.setGateVerdict(AgentLearningGateVerdict.NEEDS_REVIEW.name());
        candidate.setRuntimeModeId(" ");
        candidate.setProjectId(null);
        candidate.setCreatedAt(null);
        candidate.setSourceTrajectoryId(null);
        candidate.setSessionId(null);
        candidate.setSourceAgent(null);
        candidate.setSummary(null);
        candidate.setRationale(null);

        AgentExperienceCreateRequest request = invoke(
                "memoryRequest",
                new Class<?>[]{AgentLearningCandidate.class, Map.class, Map.class, String.class},
                candidate,
                Map.of("globalScope", true, "content", "reusable success"),
                Map.of(),
                "safe fallback");

        assertThat(request.status()).isEqualTo(ExperienceStatus.REVIEW_REQUIRED);
        assertThat(request.globalScope()).isTrue();
        assertThat(request.projectId()).isNull();
        assertThat(request.runtimeModes()).isEmpty();
        assertThat(request.observedAt()).isNotNull();
        assertThat(request.metadata()).containsEntry("candidateId", "");
    }

    @Test
    void skillQualityDuplicateAndManualApprovalValidatorsRejectEveryUnsafeBoundary() {
        UUID skillId = UUID.randomUUID();
        invoke("validateDuplicateRisk",
                new Class<?>[]{UUID.class, SkillDuplicateAssessment.class}, skillId, null);
        invoke("validateDuplicateRisk",
                new Class<?>[]{UUID.class, SkillDuplicateAssessment.class}, skillId,
                new SkillDuplicateAssessment(DuplicateRiskLevel.NONE, null, null, 0, null, List.of()));
        invoke("validateDuplicateRisk",
                new Class<?>[]{UUID.class, SkillDuplicateAssessment.class}, skillId,
                new SkillDuplicateAssessment(DuplicateRiskLevel.THEMATIC, null, null, 0.4, null, List.of()));
        invoke("validateDuplicateRisk",
                new Class<?>[]{UUID.class, SkillDuplicateAssessment.class}, skillId,
                new SkillDuplicateAssessment(DuplicateRiskLevel.EXACT, skillId, "same", 1, null, List.of()));

        assertThatThrownBy(() -> invoke("validateQuality",
                new Class<?>[]{SkillQualityScore.class}, (Object) null))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("missing");
        assertThatThrownBy(() -> invoke("validateQuality",
                new Class<?>[]{SkillQualityScore.class}, new SkillQualityScore(
                        1, 0.1, 1, 1, 0, 1, 1, List.of())))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("safety");
        assertThatThrownBy(() -> invoke("validateQuality",
                new Class<?>[]{SkillQualityScore.class}, new SkillQualityScore(
                        1, 1, 1, 1, 0, 0.1, 1, List.of())))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("evidence strength");
        invoke("validateQuality", new Class<?>[]{SkillQualityScore.class}, goodQualityScore());

        AgentLearningCandidate candidate = candidate(
                UUID.randomUUID(), AgentLearningCandidateType.SKILL_PATCH,
                AgentLearningCandidateStatus.EVALUATED);
        verifyMonoError(invoke("requireManualApproval",
                new Class<?>[]{AgentLearningCandidate.class, AgentLearningPromotionRequest.class},
                candidate, null), "Manual approval");
        verifyMonoError(invoke("requireManualApproval",
                new Class<?>[]{AgentLearningCandidate.class, AgentLearningPromotionRequest.class},
                candidate, new AgentLearningPromotionRequest(null, "reason", null)), "Manual approval");
        verifyMonoError(invoke("requireManualApproval",
                new Class<?>[]{AgentLearningCandidate.class, AgentLearningPromotionRequest.class},
                candidate, new AgentLearningPromotionRequest("owner", null, null)), "Manual approval");
        verifyMonoError(invoke("requireManualApproval",
                new Class<?>[]{AgentLearningCandidate.class, AgentLearningPromotionRequest.class},
                candidate, new AgentLearningPromotionRequest("owner", " ", null)), "Manual approval");
    }

    @Test
    void canaryGuardsRequireBothServicesAndCanaryTransitionPreservesRollbackReference() {
        assertThatThrownBy(() -> invoke("ensureCanaryOperational", new Class<?>[]{}))
                .isInstanceOf(IllegalStateException.class);

        CanaryService canaryService = mock(CanaryService.class);
        SecurityContextAccessor security = mock(SecurityContextAccessor.class);
        service.configureReviewedCanary(canaryService, security);
        assertThatThrownBy(() -> invoke("ensureCanaryOperational", new Class<?>[]{}))
                .isInstanceOf(IllegalStateException.class);

        AgentLearningSkillCanaryExecutor executor = mock(AgentLearningSkillCanaryExecutor.class);
        service.configureSkillCanaryExecutor(executor);
        invoke("ensureCanaryOperational", new Class<?>[]{});
        when(security.getCurrentTrustedIdentity()).thenReturn(Mono.empty());
        StepVerifier.create(this.<Mono<?>>invoke("trustedIdentity", new Class<?>[]{}))
                .expectError().verify();

        AgentLearningCandidate candidate = candidate(
                UUID.randomUUID(), AgentLearningCandidateType.MEMORY_ENTRY,
                AgentLearningCandidateStatus.EVALUATED);
        properties.setCanaryEnabled(false);
        StepVerifier.create(this.<Mono<AgentLearningPromotionResult>>invoke(
                        "canary", new Class<?>[]{AgentLearningCandidate.class, AgentLearningPromotionRequest.class},
                        candidate, request(AgentLearningPromotionMode.CANARY)))
                .expectError(ResponseStatusException.class).verify();

        properties.setCanaryEnabled(true);
        when(candidateService.save(candidate)).thenReturn(Mono.just(candidate));
        when(candidateService.audit(eq(candidate.getId()), any(), anyString(), anyString(), anyMap()))
                .thenReturn(Mono.just(event(candidate.getId())));
        StepVerifier.create(this.<Mono<AgentLearningPromotionResult>>invoke(
                        "canary", new Class<?>[]{AgentLearningCandidate.class, AgentLearningPromotionRequest.class},
                        candidate, request(AgentLearningPromotionMode.CANARY)))
                .assertNext(result -> assertThat(result.rollbackRef()).startsWith("candidate:"))
                .verifyComplete();

        candidate.setRollbackRef("skillVersion:" + UUID.randomUUID());
        StepVerifier.create(this.<Mono<AgentLearningPromotionResult>>invoke(
                        "canary", new Class<?>[]{AgentLearningCandidate.class, AgentLearningPromotionRequest.class},
                        candidate, request(AgentLearningPromotionMode.CANARY)))
                .assertNext(result -> assertThat(result.rollbackRef()).startsWith("skillVersion:"))
                .verifyComplete();
    }

    private AgentLearningPromotionRequest request(AgentLearningPromotionMode mode) {
        return new AgentLearningPromotionRequest("qa-owner", "manual approval in test", mode);
    }

    private void verifyMonoError(Mono<?> mono, String message) {
        StepVerifier.create(mono)
                .expectErrorSatisfies(error -> assertThat(error).hasMessageContaining(message))
                .verify();
    }

    private boolean bool(String method, Class<?>[] types, Object... arguments) {
        return invoke(method, types, arguments);
    }

    @SuppressWarnings("unchecked")
    private <T> T invoke(String methodName, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = AgentLearningPromotionService.class.getDeclaredMethod(methodName, parameterTypes);
            method.setAccessible(true);
            return (T) method.invoke(service, arguments);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new AssertionError(error.getCause());
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private AgentLearningCandidate candidate(UUID id, AgentLearningCandidateType type, AgentLearningCandidateStatus status) {
        AgentLearningCandidate candidate = new AgentLearningCandidate();
        candidate.setId(id);
        candidate.setCandidateType(type.name());
        candidate.setStatus(status.name());
        candidate.setGateVerdict(AgentLearningGateVerdict.PASSED.name());
        candidate.setFrozenCandidateRevisionId(UUID.randomUUID());
        candidate.setFrozenCandidateVersionRef("candidate:" + id + ":v1:test");
        candidate.setFrozenCandidateHash("a".repeat(64));
        candidate.setFrozenArtifactHash("b".repeat(64));
        candidate.setEvidencePackageId(UUID.randomUUID());
        candidate.setEvidencePackageHash("d".repeat(64));
        candidate.setEvidenceItemIdsJson("[\"" + UUID.randomUUID() + "\"]");
        candidate.setIntegrityStatus("VERIFIED_IMMUTABLE_EVIDENCE");
        candidate.setExcludedFromLearning(false);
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

    private AgentLearningEvaluationRun passedRun(AgentLearningCandidate candidate) {
        AgentLearningEvaluationRun run = new AgentLearningEvaluationRun();
        run.setId(UUID.randomUUID());
        run.setCandidateId(candidate.getId());
        run.setStatus(AgentLearningEvaluationStatus.PASSED.name());
        run.setGateVerdict(AgentLearningGateVerdict.PASSED.name());
        run.setCandidateRevisionId(candidate.getFrozenCandidateRevisionId());
        run.setCandidateRevisionHash(candidate.getFrozenCandidateHash());
        run.setCandidateArtifactHash(candidate.getFrozenArtifactHash());
        run.setCandidateArtifactVerificationStatus("VERIFIED");
        run.setEvaluationSetId(UUID.randomUUID());
        run.setEvaluationSetHash("c".repeat(64));
        run.setEvaluatorVersion("paired-evaluator-v7");
        run.setSampleSize(10);
        run.setScoreDelta(0.10d);
        run.setMinimumScoreDelta(0.03d);
        run.setConfidenceLowerBound(0.06d);
        run.setConfidenceConditionMet(true);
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
