package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface PushGoldenProgramPort {

    record ProfilePublication(
        UUID id,
        UUID projectId,
        UUID profileId,
        long profileVersion,
        String executionPlanDigest,
        int bindingCount,
        JsonNode bindings,
        Instant publishedAt
    ) {
    }

    record EvaluatorCandidate(
        String evaluatorCode,
        String label,
        String familyCode,
        UUID currentVersionId,
        int currentVersionNumber,
        UUID productionVersionId,
        Integer productionVersionNumber,
        String contentDigest,
        String promptDigest,
        String missingContextOutcome,
        JsonNode profileBinding,
        UUID publishedPolicyVersionId,
        int existingAdjudicatedItems
    ) {
        public boolean publishedPolicyAvailable() {
            return publishedPolicyVersionId != null;
        }
    }

    record ParticipantReadiness(
        int activeHumanMembers,
        int annotators,
        int adjudicators,
        int qaLeads,
        int goldenCurators,
        boolean distinctWorkflowTeamAvailable,
        boolean independentCuratorAvailable
    ) {
    }

    record EligibleParticipant(
        UUID membershipId,
        UUID userId,
        String username,
        String displayName,
        boolean canAnnotate,
        boolean canAdjudicate,
        boolean canApprove
    ) {
    }

    record ExistingEvidence(
        int heldOutRevisions,
        int cleanHeldOutRevisions,
        int evaluatorCodesWithHeldOutOracle,
        UUID latestProgramId,
        String latestProgramStatus,
        Integer latestProgramSourceItems,
        Instant latestProgramUpdatedAt
    ) {
    }

    record DraftEvaluatorPlan(
        UUID id,
        String evaluatorCode,
        UUID evaluatorVersionId,
        int evaluatorVersionNumber,
        String contentDigest,
        String promptDigest,
        JsonNode profileBindingSnapshot,
        String systemRiskMode,
        UUID policyVersionId,
        int initialTarget,
        int requiredTarget,
        int maximumTarget
    ) {
    }

    record CreateDraft(
        UUID id,
        UUID eventId,
        UUID projectId,
        ProfilePublication profile,
        String activeCatalogDigest,
        String requestFingerprint,
        String idempotencyKeyHash,
        String actorId,
        UUID correlationId,
        Instant occurredAt,
        int targetIncrement,
        int minimumOraclePositive,
        int minimumOracleNegative,
        int minimumSliceSize,
        double minimumAgreementAlpha,
        double maximumAgreementCiHalfWidth,
        List<DraftEvaluatorPlan> evaluatorPlans
    ) {
        public CreateDraft {
            evaluatorPlans = List.copyOf(evaluatorPlans);
        }
    }

    record DraftProgram(
        UUID id,
        UUID projectId,
        UUID profilePublicationId,
        String status,
        int evaluatorPlanCount,
        String activeCatalogDigest,
        String executionPlanDigest,
        String requestFingerprint,
        long aggregateRevision,
        Instant createdAt,
        boolean idempotentReplay
    ) {
        public DraftProgram replayed() {
            return new DraftProgram(
                id, projectId, profilePublicationId, status,
                evaluatorPlanCount, activeCatalogDigest, executionPlanDigest,
                requestFingerprint, aggregateRevision, createdAt, true
            );
        }
    }

    record StartLabeling(
        UUID eventId,
        UUID projectId,
        UUID programId,
        long expectedProgramRevision,
        String actorId,
        UUID actorUserId,
        String idempotencyKeyHash,
        String requestFingerprint,
        UUID correlationId,
        Instant occurredAt
    ) {
    }

    record LabelingProgram(
        UUID id,
        UUID projectId,
        String status,
        int evaluatorPlanCount,
        int annotationBatchCount,
        int sourceItemCount,
        int annotationUnitCount,
        long aggregateRevision,
        Instant updatedAt,
        boolean idempotentReplay
    ) {
        public LabelingProgram replayed() {
            return new LabelingProgram(
                id, projectId, status, evaluatorPlanCount,
                annotationBatchCount, sourceItemCount, annotationUnitCount,
                aggregateRevision, updatedAt, true
            );
        }
    }

    record RegistryParticipant(
        UUID id,
        UUID membershipId,
        UUID userId,
        String role,
        String assignmentReason
    ) {
    }

    record RegistryRiskDecision(
        String evaluatorCode,
        String qaRiskMode,
        String rationale
    ) {
    }

    record AssignParticipants(
        UUID eventId,
        UUID projectId,
        UUID programId,
        long expectedProgramRevision,
        String actorId,
        UUID actorUserId,
        String idempotencyKeyHash,
        String requestFingerprint,
        UUID correlationId,
        Instant occurredAt,
        List<RegistryParticipant> participants
    ) {
        public AssignParticipants {
            participants = List.copyOf(participants);
        }
    }

    record ParticipantConfiguration(
        UUID id,
        UUID projectId,
        String status,
        int participantCount,
        long aggregateRevision,
        Instant updatedAt,
        boolean idempotentReplay
    ) {
        public ParticipantConfiguration replayed() {
            return new ParticipantConfiguration(
                id, projectId, status, participantCount,
                aggregateRevision, updatedAt, true
            );
        }
    }

    record ApproveRiskDecisions(
        UUID eventId,
        UUID projectId,
        UUID programId,
        long expectedProgramRevision,
        String actorId,
        UUID actorUserId,
        String idempotencyKeyHash,
        String requestFingerprint,
        UUID correlationId,
        Instant occurredAt,
        List<RegistryRiskDecision> riskDecisions
    ) {
        public ApproveRiskDecisions {
            riskDecisions = List.copyOf(riskDecisions);
        }
    }

    record RiskConfiguration(
        UUID id,
        UUID projectId,
        String status,
        int riskDecisionCount,
        long aggregateRevision,
        Instant updatedAt,
        boolean idempotentReplay
    ) {
        public RiskConfiguration replayed() {
            return new RiskConfiguration(
                id, projectId, status, riskDecisionCount,
                aggregateRevision, updatedAt, true
            );
        }
    }

    record FreezeRegistry(
        UUID eventId,
        UUID projectId,
        UUID programId,
        long expectedProgramRevision,
        String actorId,
        UUID actorUserId,
        String idempotencyKeyHash,
        String requestFingerprint,
        UUID correlationId,
        Instant occurredAt,
        Instant sourceCutoffAt
    ) {
    }

    record RegistryProgram(
        UUID id,
        UUID projectId,
        String status,
        String registryHash,
        int evaluatorPlanCount,
        int participantCount,
        int riskDecisionCount,
        Instant sourceCutoffAt,
        long aggregateRevision,
        Instant updatedAt,
        boolean idempotentReplay
    ) {
        public RegistryProgram replayed() {
            return new RegistryProgram(
                id, projectId, status, registryHash, evaluatorPlanCount,
                participantCount, riskDecisionCount, sourceCutoffAt,
                aggregateRevision, updatedAt, true
            );
        }
    }

    Mono<ProfilePublication> findPublication(
        UUID projectId,
        UUID profilePublicationId
    );

    Flux<EvaluatorCandidate> listActiveLlmEvaluators(
        UUID projectId,
        UUID profilePublicationId
    );

    Mono<ParticipantReadiness> participantReadiness(UUID projectId);

    Flux<EligibleParticipant> listEligibleParticipants(
        UUID projectId,
        UUID excludedUserId
    );

    Mono<ExistingEvidence> existingEvidence(
        UUID projectId,
        UUID profilePublicationId
    );

    Mono<DraftProgram> createDraft(CreateDraft command);

    Mono<ParticipantConfiguration> assignParticipants(
        AssignParticipants command
    );

    Mono<RiskConfiguration> approveRiskDecisions(
        ApproveRiskDecisions command
    );

    Mono<RegistryProgram> freezeRegistry(FreezeRegistry command);

    Mono<LabelingProgram> startLabeling(StartLabeling command);
}
