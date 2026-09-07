package com.svedentsov.qa.pushquality.application;

import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** One common-ledger projection; monetary spend is not a token/call ceiling. */
public interface PushProjectSemanticBudgetPort {
    Mono<Snapshot> read(UUID projectId);
    /** Reads the project snapshot while holding the shared monthly-ledger lock. */
    Mono<Snapshot> readForAdmission(UUID projectId);
    Mono<Snapshot> appendPolicy(UUID projectId,long expectedRevision,Limits limits,String actor);

    record Limits(long monthlyCallLimit,long monthlyTokenLimit,long diagnosticCallLimit,long diagnosticTokenLimit) {
        public Limits {
            if(monthlyCallLimit<0 || monthlyTokenLimit<0 || diagnosticCallLimit<0 || diagnosticTokenLimit<0
                || diagnosticCallLimit>monthlyCallLimit || diagnosticTokenLimit>monthlyTokenLimit) {
                throw new PushQualityFailure(PushQualityFailure.FailureKind.BAD_REQUEST,"PROJECT_BUDGET_LIMITS_INVALID");
            }
        }
    }
    record Policy(long revision,Limits limits,Instant createdAt) { }
    record Counters(long reservedCalls,long pendingTelemetryCalls,long actualInputTokens,long actualOutputTokens,long heldTokens,long chargedTokens) { }
    enum SpendScope { TOTAL,PRODUCTION,DATASET_TEST,DIAGNOSTIC }
    record Spend(SpendScope scope,String currency,long physicalAttempts,long unpricedAttempts,BigDecimal knownCostSubtotal,BigDecimal confirmedCost) { }
    record Snapshot(String schemaVersion,UUID projectId,Instant periodStart,Instant periodEnd,Instant observedAt,
        Policy policy,Counters total,Counters diagnostic,List<Spend> spend) {
        public static final String VERSION="push-project-semantic-budget-v1";
        public Snapshot { Objects.requireNonNull(projectId); spend=List.copyOf(spend); }

        /**
         * Reports only a budget that is already exhausted before a new run can
         * create any attempt. The attempt ledger remains authoritative for
         * non-zero residual capacity and concurrent reservations.
         */
        public StartAdmission startAdmission() {
            if (policy == null) return StartAdmission.accepted();
            if (total.reservedCalls() >= policy.limits().monthlyCallLimit()) {
                return StartAdmission.rejected(StartRejection.PROJECT_CALL_BUDGET_EXHAUSTED);
            }
            if (total.chargedTokens() >= policy.limits().monthlyTokenLimit()) {
                return StartAdmission.rejected(StartRejection.PROJECT_TOKEN_BUDGET_EXHAUSTED);
            }
            return StartAdmission.accepted();
        }
    }

    record StartAdmission(StartRejection rejection) {
        public boolean admitted() { return rejection == null; }
        public static StartAdmission accepted() { return new StartAdmission(null); }
        public static StartAdmission rejected(StartRejection rejection) {
            return new StartAdmission(Objects.requireNonNull(rejection));
        }
    }

    enum StartRejection {
        PROJECT_CALL_BUDGET_EXHAUSTED,
        PROJECT_TOKEN_BUDGET_EXHAUSTED
    }
}
