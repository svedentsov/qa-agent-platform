package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.*;
import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryOperationalRecords.*;
import static org.junit.jupiter.api.Assertions.*;

class CanaryOperationalEndToEndTest {

    @Test
    void trustedReceiptsRouteRealCallsObserveAndStopCandidateAfterRollback() {
        Instant now = Instant.now();
        CanaryHashing hashing = CanaryTestFixtures.HASHING;
        CanaryTestFixtures.InMemoryRepository repository = new CanaryTestFixtures.InMemoryRepository();
        InMemoryOperationalStore operationalStore = new InMemoryOperationalStore();
        PostgresCanaryAuthorityVerifier authority = new PostgresCanaryAuthorityVerifier(
                operationalStore, hashing);
        PostgresCanaryObservationAdapter observation = new PostgresCanaryObservationAdapter(
                repository, operationalStore, hashing);

        CohortDefinition cohort = cohort(now, hashing);
        EvaluationSnapshot evaluation = evaluation(now, hashing);
        RollbackPolicy rollbackPolicy = CanaryTestFixtures.rollbackPolicy();
        PromotionApprovalClaim unsigned = approval(
                evaluation, cohort, rollbackPolicy, now, hashing, null, null);

        CanaryService service = new CanaryService(
                query -> Mono.just(new EvaluationReadResult(
                        EvaluationReadStatus.PRESENT, evaluation, query.asOf(), "PRESENT")),
                authority,
                observation,
                command -> Mono.just(CanaryTestFixtures.rollbackReceipt(command)),
                authority,
                repository,
                hashing,
                operationalStore,
                operationalStore);

        ApprovalSignature owner = service.issueApprovalSignature(
                unsigned, "owner-17", List.of("ORCHESTRATION_IMPROVEMENT_OWNER"),
                now.minusSeconds(20)).block();
        assertNotNull(owner);
        PromotionApprovalClaim ownerSigned = approval(
                evaluation, cohort, rollbackPolicy, now, hashing, owner, null);
        ApprovalSignature reviewer = service.issueApprovalSignature(
                ownerSigned, "qa-reviewer-4", List.of("ORCHESTRATION_QA_REVIEWER"),
                now.minusSeconds(10)).block();
        assertNotNull(reviewer);
        PromotionApprovalClaim approved = approval(
                evaluation, cohort, rollbackPolicy, now, hashing, owner, reviewer);

        StartCanaryCommand command = new StartCanaryCommand(
                UUID.randomUUID(), evaluation.scope(), evaluation.candidate(), cohort,
                rollbackPolicy, approved, now);
        CanaryPlan plan = service.start(command).block();
        assertNotNull(plan);

        AtomicInteger baselineCalls = new AtomicInteger();
        AtomicInteger candidateCalls = new AtomicInteger();
        AtomicReference<Map<String, String>> routeContext = new AtomicReference<>();

        ExposureCommand control = exposure(plan, false, now, hashing);
        String controlResult = service.execute(
                control,
                Mono.fromSupplier(() -> {
                    baselineCalls.incrementAndGet();
                    return "baseline";
                }),
                Mono.fromSupplier(() -> {
                    candidateCalls.incrementAndGet();
                    return "candidate";
                }),
                value -> 8_000,
                value -> false).block();
        assertEquals("baseline", controlResult);

        ExposureCommand canary = exposure(plan, true, now, hashing);
        String exactBaselineRef = "skill-version://" + UUID.randomUUID();
        String exactCandidateRef = "skill-version://" + UUID.randomUUID();
        String canaryResult = service.execute(
                canary,
                Mono.fromSupplier(() -> {
                    baselineCalls.incrementAndGet();
                    return "baseline";
                }),
                Mono.deferContextual(context -> {
                    candidateCalls.incrementAndGet();
                    routeContext.set(context.get(CanaryService.ROUTE_CONTEXT_KEY));
                    return Mono.just("candidate");
                }),
                exactBaselineRef,
                exactCandidateRef,
                value -> 8_500,
                value -> false).block();
        assertEquals("candidate", canaryResult);
        assertEquals("CANARY", routeContext.get().get("arm"));
        assertEquals(exactCandidateRef, routeContext.get().get("selectedVersionRef"));
        assertEquals(exactCandidateRef,
                operationalStore.outcomes.get(canary.exposureId()).selectedVersionRef());

        MonitoringResult incomplete = service.monitor(new MonitorCommand(
                UUID.randomUUID(), plan.planId(), Instant.now())).block();
        assertNotNull(incomplete);
        assertEquals(MonitoringDecision.CONTINUE, incomplete.record().decision());
        assertEquals(MonitoringReason.SAMPLE_INCOMPLETE, incomplete.record().reason());

        ExposureCommand failing = exposure(plan, true, now, hashing);
        StepVerifier.create(service.execute(
                        failing,
                        Mono.just("baseline"),
                        Mono.error(new IllegalStateException("candidate failed")),
                        value -> 0,
                        value -> false))
                .expectErrorMessage("candidate failed")
                .verify();

        MonitoringResult rolledBack = service.monitor(new MonitorCommand(
                UUID.randomUUID(), plan.planId(), Instant.now())).block();
        assertNotNull(rolledBack);
        assertEquals(MonitoringDecision.ROLLBACK_REQUIRED, rolledBack.record().decision());
        assertEquals(MonitoringReason.CRITICAL_INCIDENT, rolledBack.record().reason());
        assertNotNull(rolledBack.rollbackReceipt());

        int candidateCallsBeforeInactiveRoute = candidateCalls.get();
        ExposureCommand afterRollback = exposure(plan, true, now, hashing);
        String afterRollbackResult = service.execute(
                afterRollback,
                Mono.fromSupplier(() -> {
                    baselineCalls.incrementAndGet();
                    return "baseline-after-rollback";
                }),
                Mono.fromSupplier(() -> {
                    candidateCalls.incrementAndGet();
                    return "candidate-should-not-run";
                }),
                value -> 8_000,
                value -> false).block();
        assertEquals("baseline-after-rollback", afterRollbackResult);
        assertEquals(candidateCallsBeforeInactiveRoute, candidateCalls.get());
        assertTrue(baselineCalls.get() >= 2);
        assertTrue(operationalStore.outcomes.size() >= 4);
    }

    private CohortDefinition cohort(Instant now, CanaryHashing hashing) {
        CohortDefinition draft = new CohortDefinition(
                UUID.randomUUID(), 2_000, 2_500, 100,
                CanaryTestFixtures.sha("operational-routing-seed"),
                now.minusSeconds(60), now.plusSeconds(3_600), ZERO_SHA256);
        return new CohortDefinition(
                draft.cohortId(), draft.bucketStartInclusive(), draft.bucketEndExclusive(),
                draft.maxSubjects(), draft.routingSeedHash(), draft.startsAt(), draft.endsAt(),
                hashing.cohortHash(draft));
    }

    private EvaluationSnapshot evaluation(Instant now, CanaryHashing hashing) {
        EvaluationSnapshot draft = new EvaluationSnapshot(
                UUID.randomUUID(), "evaluation-v1", CanaryTestFixtures.scope(),
                CanaryTestFixtures.candidate(), EvaluationVerdict.PASSED,
                "baseline://immutable/version-16", "evaluation://immutable/operational-run",
                CanaryTestFixtures.sha("operational-evaluation"),
                now.minusSeconds(600), now.plusSeconds(7_200), ZERO_SHA256);
        return new EvaluationSnapshot(
                draft.evaluationId(), draft.evaluationVersion(), draft.scope(), draft.candidate(),
                draft.verdict(), draft.baselineVersionRef(), draft.immutableResultRef(),
                draft.sourceResultHash(), draft.evaluatedAt(), draft.validUntil(),
                hashing.evaluationSnapshotHash(draft));
    }

    private PromotionApprovalClaim approval(
            EvaluationSnapshot evaluation,
            CohortDefinition cohort,
            RollbackPolicy rollbackPolicy,
            Instant now,
            CanaryHashing hashing,
            ApprovalSignature owner,
            ApprovalSignature reviewer
    ) {
        SanitizedText reason = new SanitizedText(
                "Проверенный ограниченный запуск",
                hashing.encode(Map.of(
                        "sanitizerVersion", "canary-safe-text-v1",
                        "value", "Проверенный ограниченный запуск")).documentHash());
        Instant issuedAt = now.minusSeconds(30);
        Instant expiresAt = now.plusSeconds(1_800);
        UUID approvalId = UUID.nameUUIDFromBytes(
                (evaluation.evaluationId() + ":approval").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        List<ApprovalSignature> placeholders = List.of(
                owner == null ? placeholder(
                        ApprovalRole.IMPROVEMENT_OWNER, "owner-17", issuedAt, ZERO_SHA256) : owner,
                reviewer == null ? placeholder(
                        ApprovalRole.INDEPENDENT_QA_REVIEWER, "qa-reviewer-4", issuedAt, ZERO_SHA256) : reviewer);
        List<ApprovalSignature> draftSignatures = placeholders.stream()
                .map(signature -> new ApprovalSignature(
                        signature.role(), signature.subject(), ZERO_SHA256, signature.signedAt(),
                        signature.serverReceiptId(), signature.serverReceiptHash()))
                .toList();
        PromotionApprovalClaim draft = new PromotionApprovalClaim(
                approvalId, evaluation.candidate().candidateId(), evaluation.snapshotHash(),
                cohort.cohortHash(), rollbackPolicy.policyHash(), reason,
                issuedAt, expiresAt, ZERO_SHA256, draftSignatures);
        String payloadHash = hashing.approvalPayloadHash(draft);
        List<ApprovalSignature> signatures = placeholders.stream()
                .map(signature -> new ApprovalSignature(
                        signature.role(), signature.subject(), payloadHash, signature.signedAt(),
                        signature.serverReceiptId(), signature.serverReceiptHash()))
                .toList();
        return new PromotionApprovalClaim(
                draft.approvalId(), draft.candidateId(), draft.evaluationHash(), draft.cohortHash(),
                draft.rollbackPolicyHash(), draft.reason(), draft.issuedAt(), draft.expiresAt(),
                payloadHash, signatures);
    }

    private ApprovalSignature placeholder(
            ApprovalRole role,
            String subject,
            Instant signedAt,
            String payloadHash
    ) {
        return new ApprovalSignature(
                role, subject, payloadHash, signedAt,
                "placeholder-" + role.name().toLowerCase(),
                CanaryTestFixtures.sha("placeholder:" + role));
    }

    private ExposureCommand exposure(
            CanaryPlan plan,
            boolean inside,
            Instant now,
            CanaryHashing hashing
    ) {
        String prefix = UUID.randomUUID().toString();
        for (int index = 0; index < 100_000; index++) {
            String subject = CanaryTestFixtures.sha(prefix + ":" + index);
            int bucket = hashing.routingBucket(plan.cohort(), subject);
            boolean matches = bucket >= plan.cohort().bucketStartInclusive()
                    && bucket < plan.cohort().bucketEndExclusive();
            if (matches == inside) {
                return new ExposureCommand(
                        UUID.randomUUID(), plan.planId(), plan.scope(), subject, now.plusSeconds(1));
            }
        }
        throw new IllegalStateException("No deterministic cohort subject found");
    }

    private static final class InMemoryOperationalStore
            implements CanaryAuthorityReceiptStore, CanaryRouteOutcomeStore {

        private final Map<String, AuthorityReceipt> receipts = new LinkedHashMap<>();
        private final Map<UUID, RouteOutcome> outcomes = new LinkedHashMap<>();

        @Override
        public Mono<AuthorityReceipt> append(AuthorityReceipt receipt) {
            receipts.putIfAbsent(receipt.receiptId(), receipt);
            return Mono.just(receipts.get(receipt.receiptId()));
        }

        @Override
        public Mono<AuthorityReceipt> find(String receiptId) {
            return Mono.justOrEmpty(receipts.get(receiptId));
        }

        @Override
        public Mono<AuthorityReceipt> find(
                AuthorityReceiptKind kind,
                UUID operationId,
                String authorityRole,
                String subject
        ) {
            return Mono.justOrEmpty(receipts.values().stream()
                    .filter(receipt -> receipt.kind() == kind)
                    .filter(receipt -> receipt.operationId().equals(operationId))
                    .filter(receipt -> receipt.authorityRole().equals(authorityRole))
                    .filter(receipt -> receipt.subject().equals(subject))
                    .findFirst());
        }

        @Override
        public Mono<RouteOutcome> append(RouteOutcome outcome) {
            outcomes.putIfAbsent(outcome.exposureId(), outcome);
            return Mono.just(outcomes.get(outcome.exposureId()));
        }

        @Override
        public Flux<RouteOutcome> findWindow(UUID planId, Instant recordedUntil) {
            return Flux.fromIterable(outcomes.values())
                    .filter(outcome -> outcome.planId().equals(planId))
                    .filter(outcome -> !outcome.recordedAt().isAfter(recordedUntil));
        }
    }
}
