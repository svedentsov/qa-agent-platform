package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import com.fasterxml.jackson.databind.ObjectMapper;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.*;

final class CanaryTestFixtures {

    static final Instant AS_OF = Instant.parse("2026-07-11T12:00:00Z");
    static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();
    static final CanaryHashing HASHING = new CanaryHashing(MAPPER);
    static final CanaryPolicy POLICY = new CanaryPolicy(HASHING);

    private CanaryTestFixtures() {
    }

    static ImprovementScope scope() {
        return new ImprovementScope(
            "tenant-a", UUID.fromString("91000000-0000-0000-0000-000000000001"));
    }

    static CandidateVersion candidate() {
        return new CandidateVersion(
            UUID.fromString("91000000-0000-0000-0000-000000000002"),
            "candidate://immutable/revision-17", sha("candidate-artifact"), "owner-17");
    }

    static CohortDefinition cohort() {
        return cohort(100);
    }

    static CohortDefinition cohort(int maxSubjects) {
        CohortDefinition draft = new CohortDefinition(
            UUID.fromString("91000000-0000-0000-0000-000000000003"),
            2_000, 2_500, maxSubjects, sha("routing-seed"), AS_OF.minusSeconds(10),
            AS_OF.plusSeconds(3_600), ZERO_SHA256);
        return new CohortDefinition(
            draft.cohortId(), draft.bucketStartInclusive(), draft.bucketEndExclusive(),
            draft.maxSubjects(), draft.routingSeedHash(), draft.startsAt(), draft.endsAt(),
            HASHING.cohortHash(draft));
    }

    static RollbackPolicy rollbackPolicy() {
        RollbackPolicy draft = new RollbackPolicy(
            CanaryPolicy.POLICY_VERSION, 100, 100, 2_000, 0, 600, ZERO_SHA256);
        return new RollbackPolicy(
            draft.policyVersion(), draft.minimumSamplesPerArm(),
            draft.maxErrorRateIncreaseBasisPoints(), draft.maxLatencyIncreaseBasisPoints(),
            draft.minimumQualityDeltaBasisPoints(), draft.monitoringGraceSeconds(),
            HASHING.rollbackPolicyHash(draft));
    }

    static EvaluationSnapshot evaluation() {
        EvaluationSnapshot draft = new EvaluationSnapshot(
            UUID.fromString("91000000-0000-0000-0000-000000000004"), "evaluation-v1",
            scope(), candidate(), EvaluationVerdict.PASSED, "baseline://immutable/version-16",
            "evaluation://immutable/run-44", sha("source-evaluation-result"),
            AS_OF.minusSeconds(600), AS_OF.plusSeconds(7_200), ZERO_SHA256);
        return new EvaluationSnapshot(
            draft.evaluationId(), draft.evaluationVersion(), draft.scope(), draft.candidate(),
            draft.verdict(), draft.baselineVersionRef(), draft.immutableResultRef(),
            draft.sourceResultHash(), draft.evaluatedAt(), draft.validUntil(),
            HASHING.evaluationSnapshotHash(draft));
    }

    static PromotionApprovalClaim approvalClaim() {
        return approvalClaim(evaluation(), cohort(), rollbackPolicy());
    }

    static PromotionApprovalClaim approvalClaim(
        EvaluationSnapshot evaluation,
        CohortDefinition cohort,
        RollbackPolicy rollbackPolicy
    ) {
        SanitizedText reason = safe("Проверенный ограниченный запуск для измерения качества");
        Instant issued = AS_OF.minusSeconds(120);
        Instant expires = AS_OF.plusSeconds(1_800);
        List<ApprovalSignature> draftSignatures = signatures(ZERO_SHA256, issued.plusSeconds(10));
        PromotionApprovalClaim draft = new PromotionApprovalClaim(
            UUID.fromString("91000000-0000-0000-0000-000000000005"), candidate().candidateId(),
            evaluation.snapshotHash(), cohort.cohortHash(), rollbackPolicy.policyHash(), reason,
            issued, expires, ZERO_SHA256, draftSignatures);
        String payloadHash = HASHING.approvalPayloadHash(draft);
        return new PromotionApprovalClaim(
            draft.approvalId(), draft.candidateId(), draft.evaluationHash(), draft.cohortHash(),
            draft.rollbackPolicyHash(), draft.reason(), draft.issuedAt(), draft.expiresAt(),
            payloadHash, signatures(payloadHash, issued.plusSeconds(10)));
    }

    static VerifiedHumanApproval verifiedApproval(PromotionApprovalClaim claim) {
        VerifiedHumanApproval draft = new VerifiedHumanApproval(
            claim, "trusted-human-approval-verifier", AS_OF.minusSeconds(30),
            ZERO_SHA256, "pending");
        String hash = HASHING.approvalVerificationHash(draft);
        return new VerifiedHumanApproval(
            claim, draft.verifierId(), draft.verifiedAt(), hash, CanaryHashing.approvalKey(claim));
    }

    static StartCanaryCommand startCommand() {
        return startCommand(cohort());
    }

    static StartCanaryCommand startCommand(CohortDefinition cohort) {
        EvaluationSnapshot evaluation = evaluation();
        RollbackPolicy rollbackPolicy = rollbackPolicy();
        return new StartCanaryCommand(
            UUID.fromString("91000000-0000-0000-0000-000000000006"), scope(), candidate(),
            cohort, rollbackPolicy, approvalClaim(evaluation, cohort, rollbackPolicy), AS_OF);
    }

    static CanaryPlan plan() {
        return plan(cohort());
    }

    static CanaryPlan plan(CohortDefinition cohort) {
        StartCanaryCommand command = startCommand(cohort);
        return POLICY.plan(command, evaluation(), verifiedApproval(command.approvalClaim()));
    }

    static CanaryObservation healthyObservation(CanaryPlan plan) {
        return observation(plan, 100, 100, 100, 120, 100, 110, 100, 0);
    }

    static CanaryObservation regressingObservation(CanaryPlan plan) {
        return observation(plan, 100, 100, 100, 450, 100, 110, -50, 0);
    }

    static CanaryObservation observation(
        CanaryPlan plan,
        long controlSamples,
        long canarySamples,
        int controlError,
        int canaryError,
        long controlLatency,
        long canaryLatency,
        int qualityDelta,
        int incidents
    ) {
        CanaryObservation draft = new CanaryObservation(
            UUID.fromString("91000000-0000-0000-0000-000000000007"), plan.planId(),
            "window-1", "metrics://immutable/window-1", sha("metrics-window-1"),
            controlSamples, canarySamples, controlError, canaryError,
            controlLatency, canaryLatency, qualityDelta, incidents,
            plan.cohort().startsAt(), AS_OF.plusSeconds(300), ZERO_SHA256);
        return new CanaryObservation(
            draft.observationId(), draft.planId(), draft.windowRef(), draft.sourceRef(),
            draft.sourceHash(), draft.controlSamples(), draft.canarySamples(),
            draft.controlErrorRateBasisPoints(), draft.canaryErrorRateBasisPoints(),
            draft.controlLatencyMillis(), draft.canaryLatencyMillis(),
            draft.qualityDeltaBasisPoints(), draft.criticalIncidentCount(),
            draft.observedFrom(), draft.observedUntil(), HASHING.observationHash(draft));
    }

    static ExposureCommand inCohortExposure(CanaryPlan plan, UUID exposureId) {
        String subject = findSubject(plan.cohort(), true, exposureId.toString());
        return exposure(plan, exposureId, subject);
    }

    static ExposureCommand exposure(CanaryPlan plan, UUID exposureId, String subjectStableHash) {
        return new ExposureCommand(
            exposureId, plan.planId(), plan.scope(), subjectStableHash, AS_OF.plusSeconds(20));
    }

    static ExposureCommand outsideCohortExposure(CanaryPlan plan) {
        return new ExposureCommand(
            UUID.fromString("91000000-0000-0000-0000-000000000009"), plan.planId(), plan.scope(),
            findSubject(plan.cohort(), false, "outside"), AS_OF.plusSeconds(20));
    }

    static RollbackReceipt rollbackReceipt(RollbackCommand command) {
        RollbackReceipt draft = new RollbackReceipt(
            command.rollbackId(), command.planId(), command.candidateId(), command.commandHash(),
            command.baselineVersionRef(), RollbackReceiptStatus.COMPLETED,
            "rollback://receipt/" + command.rollbackId(), sha("executor:" + command.rollbackId()),
            command.requestedAt().plusSeconds(1), ZERO_SHA256, "pending");
        String hash = HASHING.rollbackReceiptHash(draft);
        return new RollbackReceipt(
            draft.rollbackId(), draft.planId(), draft.candidateId(), draft.commandHash(),
            draft.restoredVersionRef(), draft.status(), draft.executorReceiptRef(),
            draft.executorReceiptHash(), draft.completedAt(), hash,
            CanaryHashing.rollbackReceiptKey(command.rollbackId(), command.commandHash()));
    }

    static EmergencyStopClaim emergencyClaim(EmergencyTarget target) {
        SanitizedText reason = safe("Немедленная остановка из-за риска для качества");
        EmergencyStopClaim draft = new EmergencyStopClaim(
            UUID.fromString("91000000-0000-0000-0000-000000000010"), target,
            EmergencyAuthorityRole.ORCHESTRATION_ADMIN, "admin-9", reason,
            AS_OF.plusSeconds(60), "trusted-admin-receipt", sha("trusted-admin-receipt"),
            ZERO_SHA256);
        return new EmergencyStopClaim(
            draft.stopId(), draft.target(), draft.authorityRole(), draft.adminSubject(),
            draft.reason(), draft.requestedAt(), draft.serverReceiptId(), draft.serverReceiptHash(),
            HASHING.emergencyPayloadHash(draft));
    }

    static VerifiedEmergencyStop verifiedEmergency(EmergencyStopClaim claim) {
        VerifiedEmergencyStop draft = new VerifiedEmergencyStop(
            claim, "trusted-emergency-verifier", claim.requestedAt().plusSeconds(1),
            ZERO_SHA256, "pending");
        String hash = HASHING.emergencyVerificationHash(draft);
        return new VerifiedEmergencyStop(
            claim, draft.verifierId(), draft.verifiedAt(), hash,
            CanaryHashing.emergencyVerificationKey(claim));
    }

    static EmergencyStopRecord emergencyRecord(EmergencyStopClaim claim) {
        return POLICY.emergencyStop(claim, verifiedEmergency(claim));
    }

    static CanaryService service(InMemoryRepository repository, ObservationReadResult observation) {
        return new CanaryService(
            query -> Mono.just(new EvaluationReadResult(
                EvaluationReadStatus.PRESENT, evaluation(), query.asOf(), "PRESENT")),
            claim -> Mono.just(verifiedApproval(claim)),
            query -> Mono.just(observation),
            command -> Mono.just(rollbackReceipt(command)),
            claim -> Mono.just(verifiedEmergency(claim)),
            repository, HASHING);
    }

    static SanitizedText safe(String value) {
        return new SanitizedText(value, sha("sanitized:" + value));
    }

    static String sha(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private static List<ApprovalSignature> signatures(String payloadHash, Instant signedAt) {
        return List.of(
            new ApprovalSignature(
                ApprovalRole.IMPROVEMENT_OWNER, candidate().ownerSubject(), payloadHash, signedAt,
                "owner-receipt", sha("owner-receipt:" + payloadHash)),
            new ApprovalSignature(
                ApprovalRole.INDEPENDENT_QA_REVIEWER, "qa-reviewer-19", payloadHash,
                signedAt.plusSeconds(1), "qa-receipt", sha("qa-receipt:" + payloadHash)));
    }

    private static String findSubject(CohortDefinition cohort, boolean inside, String prefix) {
        for (int index = 0; index < 100_000; index++) {
            String subject = sha(prefix + ":" + index);
            int bucket = HASHING.routingBucket(cohort, subject);
            boolean matches = bucket >= cohort.bucketStartInclusive() && bucket < cohort.bucketEndExclusive();
            if (matches == inside) {
                return subject;
            }
        }
        throw new IllegalStateException("Не удалось найти устойчивую корзину для теста");
    }

    static final class InMemoryRepository implements CanaryRepository {
        private final Map<UUID, CanaryPlan> plans = new LinkedHashMap<>();
        private final Map<UUID, ExposureReceipt> exposures = new LinkedHashMap<>();
        private final Map<UUID, MonitoringRecord> monitoring = new LinkedHashMap<>();
        private final Map<UUID, RollbackReservation> reservations = new LinkedHashMap<>();
        private final Map<UUID, RollbackReceipt> receipts = new LinkedHashMap<>();
        private final Map<UUID, RollbackFailureRecord> failures = new LinkedHashMap<>();
        private final List<EmergencyStopRecord> stops = new ArrayList<>();
        private final List<String> journal = new ArrayList<>();

        @Override
        public Mono<CanaryPlan> appendPlan(CanaryPlan plan) {
            CanaryPlan existing = plans.putIfAbsent(plan.planId(), plan);
            if (existing != null && !existing.equals(plan)) {
                return Mono.error(new CanaryException(
                    CanaryFailureCode.IDEMPOTENCY_CONFLICT, "plan conflict"));
            }
            if (existing == null) {
                journal.add("EVALUATION_BOUND");
                journal.add("HUMAN_APPROVAL_VERIFIED");
                journal.add("CANARY_STARTED");
            }
            return Mono.just(existing == null ? plan : existing);
        }

        @Override
        public Mono<CanaryPlan> findPlan(UUID planId) {
            return Mono.justOrEmpty(plans.get(planId));
        }

        @Override
        public Mono<Boolean> isPlanActive(UUID planId) {
            boolean rolledBack = reservations.values().stream()
                .anyMatch(value -> value.command().planId().equals(planId));
            return Mono.just(plans.containsKey(planId) && !rolledBack);
        }

        @Override
        public Mono<Boolean> isEmergencyStopped(ImprovementScope scope, UUID candidateId) {
            return Mono.just(stops.stream().anyMatch(stop -> stop.verified().claim().target().matches(
                plans.values().stream().filter(plan -> plan.scope().equals(scope)
                    && plan.candidate().candidateId().equals(candidateId)).findFirst()
                    .orElseGet(() -> syntheticPlan(scope, candidateId)))));
        }

        @Override
        public Mono<ExposureReceipt> appendExposure(CanaryPlan plan, ExposureReceipt receipt) {
            long count = exposures.values().stream()
                .filter(value -> value.planId().equals(plan.planId()))
                .map(ExposureReceipt::subjectStableHash).distinct().count();
            boolean alreadyCounted = exposures.values().stream().anyMatch(value ->
                value.planId().equals(plan.planId())
                    && value.subjectStableHash().equals(receipt.subjectStableHash()));
            if ((count >= plan.cohort().maxSubjects() && !alreadyCounted)
                || reservations.values().stream()
                    .anyMatch(value -> value.command().planId().equals(plan.planId()))) {
                return Mono.error(new CanaryException(CanaryFailureCode.EXPOSURE_REJECTED, "limit or rollback"));
            }
            ExposureReceipt existing = exposures.putIfAbsent(receipt.exposureId(), receipt);
            if (existing != null && !existing.equals(receipt)) {
                return Mono.error(new CanaryException(CanaryFailureCode.IDEMPOTENCY_CONFLICT, "exposure conflict"));
            }
            if (existing == null) journal.add("EXPOSURE_ADMITTED");
            return Mono.just(existing == null ? receipt : existing);
        }

        @Override
        public Mono<MonitoringRecord> appendMonitoring(CanaryPlan plan, MonitoringRecord record) {
            MonitoringRecord existing = monitoring.putIfAbsent(record.monitoringId(), record);
            if (existing == null) {
                journal.add("OBSERVATION_RECORDED");
                if (record.decision() == MonitoringDecision.PROMOTION_READY) journal.add("PROMOTION_READY");
            }
            return Mono.just(existing == null ? record : existing);
        }

        @Override
        public Mono<RollbackReservation> reserveRollback(CanaryPlan plan, RollbackCommand command) {
            RollbackReservation existing = reservations.get(command.rollbackId());
            if (existing != null) return Mono.just(existing);
            RollbackReservation value = new RollbackReservation(
                command, journal.size() + 1L, sha("journal:" + command.commandHash()), true);
            reservations.put(command.rollbackId(), value);
            journal.add("ROLLBACK_REQUESTED");
            return Mono.just(value);
        }

        @Override
        public Mono<RollbackReceipt> appendRollbackReceipt(
            CanaryPlan plan,
            RollbackReservation reservation,
            RollbackReceipt receipt
        ) {
            RollbackReceipt existing = receipts.putIfAbsent(receipt.rollbackId(), receipt);
            if (existing == null) journal.add("ROLLBACK_COMPLETED");
            return Mono.just(existing == null ? receipt : existing);
        }

        @Override
        public Mono<RollbackFailureRecord> appendRollbackFailure(
            CanaryPlan plan,
            RollbackFailureRecord failure
        ) {
            RollbackFailureRecord existing = failures.putIfAbsent(failure.failureId(), failure);
            if (existing == null) journal.add("ROLLBACK_FAILED");
            return Mono.just(existing == null ? failure : existing);
        }

        @Override
        public Mono<EmergencyStopRecord> appendEmergencyStop(EmergencyStopRecord stop) {
            EmergencyStopRecord existing = stops.stream()
                .filter(value -> value.verified().claim().stopId().equals(stop.verified().claim().stopId()))
                .findFirst().orElse(null);
            if (existing == null) stops.add(stop);
            return Mono.just(existing == null ? stop : existing);
        }

        @Override
        public Flux<CanaryPlan> findActivePlans(EmergencyTarget target) {
            return Flux.fromIterable(plans.values().stream()
                .filter(target::matches)
                .filter(plan -> reservations.values().stream()
                    .noneMatch(value -> value.command().planId().equals(plan.planId())))
                .toList());
        }

        @Override
        public Flux<CanaryPlan> findActivePlansForCandidate(UUID candidateId) {
            return Flux.fromIterable(plans.values().stream()
                .filter(plan -> plan.candidate().candidateId().equals(candidateId))
                .filter(plan -> reservations.values().stream()
                    .noneMatch(value -> value.command().planId().equals(plan.planId())))
                .toList());
        }

        @Override
        public Flux<RollbackCommand> claimPendingRollbacks(
            String ownerId,
            int limit,
            Duration leaseDuration
        ) {
            return Flux.fromIterable(reservations.values().stream()
                .map(RollbackReservation::command)
                .filter(command -> !receipts.containsKey(command.rollbackId()))
                .limit(limit)
                .toList());
        }

        List<String> journal() {
            return List.copyOf(journal);
        }

        private CanaryPlan syntheticPlan(ImprovementScope scope, UUID candidateId) {
            CanaryPlan base = plan();
            CandidateVersion candidate = new CandidateVersion(
                candidateId, base.candidate().versionRef(), base.candidate().artifactHash(),
                base.candidate().ownerSubject());
            return new CanaryPlan(
                base.planId(), scope, candidate, base.evaluation(), base.cohort(),
                base.rollbackPolicy(), base.approval(), base.createdAt(), base.planHash(), base.idempotencyKey());
        }
    }
}
