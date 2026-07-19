package com.svedentsov.qa.orchestration.runtime.learning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryHashing;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class AgentLearningCanaryAdaptersTest {

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final CanaryHashing hashing = new CanaryHashing(mapper);

    @Test
    void evaluationComesFromLatestFrozenPositiveProofAndRejectsForgedVersion() {
        AgentLearningCandidateRepository candidates = mock(AgentLearningCandidateRepository.class);
        AgentLearningCandidateEventRepository events = mock(AgentLearningCandidateEventRepository.class);
        AgentLearningEvaluationRunRepository evaluations = mock(AgentLearningEvaluationRunRepository.class);
        AgentLearningCandidate candidate = candidate(AgentLearningCandidateStatus.EVALUATED);
        AgentLearningEvaluationRun run = passedRun(candidate);
        when(candidates.findById(candidate.getId())).thenReturn(Mono.just(candidate));
        when(evaluations.findByCandidateIdOrderByCreatedAtDesc(candidate.getId()))
                .thenReturn(Flux.just(run));
        AgentLearningCanaryEvaluationAdapter adapter = new AgentLearningCanaryEvaluationAdapter(
                candidates, evaluations, mapper, hashing);

        CandidateVersion version = AgentLearningCanaryProjection.candidate(candidate, "owner-7");
        EvaluationQuery draft = new EvaluationQuery(
                AgentLearningCanaryProjection.scope(candidate), version, Instant.now(), ZERO_SHA256);
        EvaluationQuery query = new EvaluationQuery(
                draft.scope(), draft.candidate(), draft.asOf(), hashing.evaluationQueryHash(draft));

        StepVerifier.create(adapter.read(query))
                .assertNext(result -> {
                    assertEquals(EvaluationReadStatus.PRESENT, result.status());
                    assertEquals(EvaluationVerdict.PASSED, result.snapshot().verdict());
                    assertEquals(run.getId(), result.snapshot().evaluationId());
                    assertEquals(AgentLearningCanaryProjection.baselineVersionRef(run),
                            result.snapshot().baselineVersionRef());
                })
                .verifyComplete();

        CandidateVersion forged = new CandidateVersion(
                candidate.getId(), "candidate://forged/version",
                candidate.getFrozenArtifactHash(), "owner-7");
        EvaluationQuery forgedDraft = new EvaluationQuery(
                draft.scope(), forged, Instant.now(), ZERO_SHA256);
        EvaluationQuery forgedQuery = new EvaluationQuery(
                forgedDraft.scope(), forgedDraft.candidate(), forgedDraft.asOf(),
                hashing.evaluationQueryHash(forgedDraft));
        StepVerifier.create(adapter.read(forgedQuery))
                .assertNext(result -> assertEquals(EvaluationReadStatus.MISSING, result.status()))
                .verifyComplete();
    }

    @Test
    void rollbackCallsRealLearningRollbackOnlyForExactCandidateAndBaseline() {
        AgentLearningCandidateRepository candidates = mock(AgentLearningCandidateRepository.class);
        AgentLearningCandidateEventRepository events = mock(AgentLearningCandidateEventRepository.class);
        AgentLearningEvaluationRunRepository evaluations = mock(AgentLearningEvaluationRunRepository.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<AgentLearningPromotionService> provider = mock(ObjectProvider.class);
        AgentLearningPromotionService promotion = mock(AgentLearningPromotionService.class);
        AgentLearningCandidate candidate = candidate(AgentLearningCandidateStatus.CANARY);
        AgentLearningEvaluationRun run = passedRun(candidate);
        when(candidates.findById(candidate.getId())).thenReturn(Mono.just(candidate));
        when(evaluations.findByCandidateIdOrderByCreatedAtDesc(candidate.getId()))
                .thenReturn(Flux.just(run));
        when(provider.getObject()).thenReturn(promotion);
        UUID auditId = UUID.randomUUID();
        when(promotion.rollback(eq(candidate.getId()), any(AgentLearningPromotionRequest.class)))
                .thenReturn(Mono.just(new AgentLearningPromotionResult(
                        candidate.getId(), AgentLearningCandidateStatus.ROLLED_BACK,
                        candidate.getPromotedRef(), candidate.getRollbackRef(), auditId, Instant.now())));
        AgentLearningCanaryRollbackAdapter adapter = new AgentLearningCanaryRollbackAdapter(
                candidates, events, evaluations, provider, hashing);

        RollbackCommand draft = new RollbackCommand(
                UUID.randomUUID(), UUID.randomUUID(), sha("plan"), candidate.getId(),
                AgentLearningCanaryProjection.candidate(candidate, "owner").versionRef(),
                AgentLearningCanaryProjection.baselineVersionRef(run),
                MonitoringReason.ERROR_RATE_REGRESSION, sha("trigger"), Instant.now(),
                ZERO_SHA256, "pending");
        RollbackCommand command = new RollbackCommand(
                draft.rollbackId(), draft.planId(), draft.planHash(), draft.candidateId(),
                draft.candidateVersionRef(), draft.baselineVersionRef(), draft.reason(),
                draft.triggerRecordHash(), draft.requestedAt(), hashing.rollbackCommandHash(draft),
                "canary-rollback:" + draft.planId() + ":" + draft.rollbackId()
                        + ":" + draft.planHash().substring(0, 16));

        StepVerifier.create(adapter.rollback(command))
                .assertNext(receipt -> {
                    assertEquals(command.baselineVersionRef(), receipt.restoredVersionRef());
                    assertEquals(RollbackReceiptStatus.COMPLETED, receipt.status());
                    assertEquals(command.commandHash(), receipt.commandHash());
                })
                .verifyComplete();
        verify(promotion).rollback(eq(candidate.getId()), any(AgentLearningPromotionRequest.class));
    }

    @Test
    void rollbackRecoveryReusesPriorAuditWhenSideEffectAlreadyCompleted() {
        AgentLearningCandidateRepository candidates = mock(AgentLearningCandidateRepository.class);
        AgentLearningCandidateEventRepository events = mock(AgentLearningCandidateEventRepository.class);
        AgentLearningEvaluationRunRepository evaluations = mock(AgentLearningEvaluationRunRepository.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<AgentLearningPromotionService> provider = mock(ObjectProvider.class);
        AgentLearningCandidate candidate = candidate(AgentLearningCandidateStatus.ROLLED_BACK);
        AgentLearningEvaluationRun run = passedRun(candidate);
        AgentLearningCandidateEvent event = new AgentLearningCandidateEvent();
        event.setId(UUID.randomUUID());
        event.setCandidateId(candidate.getId());
        event.setEventType("candidate_rolled_back");
        event.setActor("reviewed-canary");
        event.setCreatedAt(Instant.now());
        when(candidates.findById(candidate.getId())).thenReturn(Mono.just(candidate));
        when(evaluations.findByCandidateIdOrderByCreatedAtDesc(candidate.getId()))
                .thenReturn(Flux.just(run));
        when(events.findByCandidateIdOrderByCreatedAtDesc(candidate.getId()))
                .thenReturn(Flux.just(event));
        AgentLearningCanaryRollbackAdapter adapter = new AgentLearningCanaryRollbackAdapter(
                candidates, events, evaluations, provider, hashing);
        RollbackCommand command = rollbackCommand(candidate, run, event.getCreatedAt().minusSeconds(1));

        StepVerifier.create(adapter.rollback(command))
                .assertNext(receipt -> {
                    assertEquals("agent-learning://rollback/" + event.getId(),
                            receipt.executorReceiptRef());
                    assertEquals(command.commandHash(), receipt.commandHash());
                })
                .verifyComplete();
        verify(provider, never()).getObject();
    }

    private RollbackCommand rollbackCommand(
            AgentLearningCandidate candidate,
            AgentLearningEvaluationRun run,
            Instant requestedAt
    ) {
        RollbackCommand draft = new RollbackCommand(
                UUID.randomUUID(), UUID.randomUUID(), sha("plan-recovery"), candidate.getId(),
                AgentLearningCanaryProjection.candidate(candidate, "owner").versionRef(),
                AgentLearningCanaryProjection.baselineVersionRef(run),
                MonitoringReason.ERROR_RATE_REGRESSION, sha("trigger-recovery"), requestedAt,
                ZERO_SHA256, "pending");
        return new RollbackCommand(
                draft.rollbackId(), draft.planId(), draft.planHash(), draft.candidateId(),
                draft.candidateVersionRef(), draft.baselineVersionRef(), draft.reason(),
                draft.triggerRecordHash(), draft.requestedAt(), hashing.rollbackCommandHash(draft),
                "canary-rollback:" + draft.planId() + ":" + draft.rollbackId()
                        + ":" + draft.planHash().substring(0, 16));
    }

    private AgentLearningCandidate candidate(AgentLearningCandidateStatus status) {
        AgentLearningCandidate candidate = new AgentLearningCandidate();
        candidate.setId(UUID.randomUUID());
        candidate.setStatus(status.name());
        candidate.setGateVerdict(AgentLearningGateVerdict.PASSED.name());
        candidate.setTenantId("tenant-a");
        candidate.setProjectId(UUID.randomUUID());
        candidate.setFrozenCandidateRevisionId(UUID.randomUUID());
        candidate.setFrozenCandidateVersionRef("candidate-source-v1");
        candidate.setFrozenCandidateHash(sha("candidate"));
        candidate.setFrozenArtifactHash(sha("artifact"));
        candidate.setIntegrityStatus("VERIFIED_IMMUTABLE_EVIDENCE");
        candidate.setEvidencePackageId(UUID.randomUUID());
        candidate.setEvidencePackageHash(sha("evidence"));
        candidate.setEvidenceItemIdsJson("[\"evidence-1\"]");
        return candidate;
    }

    private AgentLearningEvaluationRun passedRun(AgentLearningCandidate candidate) {
        AgentLearningEvaluationRun run = new AgentLearningEvaluationRun();
        run.setId(UUID.randomUUID());
        run.setCandidateId(candidate.getId());
        run.setStatus(AgentLearningEvaluationStatus.PASSED.name());
        run.setGateVerdict(AgentLearningGateVerdict.PASSED.name());
        run.setBaselineVersionRef("baseline-v1");
        run.setCandidateVersionRef(candidate.getFrozenCandidateVersionRef());
        run.setCandidateRevisionId(candidate.getFrozenCandidateRevisionId());
        run.setCandidateRevisionHash(candidate.getFrozenCandidateHash());
        run.setCandidateArtifactHash(candidate.getFrozenArtifactHash());
        run.setCandidateArtifactVerificationStatus("VERIFIED");
        run.setEvaluationSetId(UUID.randomUUID());
        run.setEvaluationSetHash(sha("evaluation-set"));
        run.setEvaluatorVersion("evaluation-v1");
        run.setSampleSize(20);
        run.setScoreDelta(0.2d);
        run.setMinimumScoreDelta(0.1d);
        run.setConfidenceConditionMet(true);
        run.setConfidenceLowerBound(0.15d);
        run.setHardFailuresJson("[]");
        run.setCreatedAt(Instant.now().minusSeconds(60));
        run.setFinishedAt(Instant.now().minusSeconds(30));
        return run;
    }

    private String sha(String value) {
        return AgentLearningEvaluationIntegrity.sha256(value);
    }
}
