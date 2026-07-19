package com.svedentsov.qa.orchestration.durability;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

/** Auditable reconciliation result whose automatic actions require explicit proofs. */
public record QueueReconciliationResult(
        Disposition disposition,
        Action action,
        String reasonCode,
        List<String> evidenceReferences,
        boolean idempotencyProven,
        boolean currentFenceProven
) {

    public QueueReconciliationResult {
        disposition = Objects.requireNonNull(disposition, "disposition");
        action = Objects.requireNonNull(action, "action");
        reasonCode = requireText(reasonCode, "reasonCode");
        evidenceReferences = immutableEvidence(evidenceReferences);
        if (!compatible(disposition, action)) {
            throw new IllegalArgumentException("reconciliation disposition and action are incompatible");
        }
        if (disposition == Disposition.CONSISTENT) {
            if (!evidenceReferences.isEmpty() || idempotencyProven || currentFenceProven) {
                throw new IllegalArgumentException("CONSISTENT result must not claim repair evidence");
            }
        } else if (evidenceReferences.isEmpty()) {
            throw new IllegalArgumentException("non-consistent reconciliation requires audit evidence");
        }
        if (action.requiresIdempotencyProof() && !idempotencyProven) {
            throw new IllegalArgumentException("reconciliation action requires idempotency proof");
        }
        if (action.requiresCurrentFenceProof() && !currentFenceProven) {
            throw new IllegalArgumentException("reconciliation action requires current fencing proof");
        }
        if (action.automaticSideEffect() && (!idempotencyProven || !currentFenceProven)) {
            throw new IllegalArgumentException(
                    "automatic side effect requires both idempotency and current fencing proof");
        }
    }

    public static QueueReconciliationResult consistent() {
        return new QueueReconciliationResult(
                Disposition.CONSISTENT,
                Action.NONE,
                "CONSISTENT",
                List.of(),
                false,
                false);
    }

    public static QueueReconciliationResult manualReview(
            String reasonCode,
            List<String> evidenceReferences
    ) {
        return new QueueReconciliationResult(
                Disposition.MANUAL_REVIEW,
                Action.BLOCK_FOR_MANUAL_REVIEW,
                reasonCode,
                evidenceReferences,
                false,
                false);
    }

    public static QueueReconciliationResult integrityFailure(
            String reasonCode,
            List<String> evidenceReferences
    ) {
        return new QueueReconciliationResult(
                Disposition.INTEGRITY_FAILURE,
                Action.BLOCK_FOR_MANUAL_REVIEW,
                reasonCode,
                evidenceReferences,
                false,
                false);
    }

    public boolean auditRequired() {
        return disposition != Disposition.CONSISTENT;
    }

    public boolean permitsAutomaticSideEffect() {
        return action.automaticSideEffect();
    }

    private static boolean compatible(Disposition disposition, Action action) {
        return switch (disposition) {
            case CONSISTENT -> action == Action.NONE;
            case REPAIRED -> action == Action.REQUEUE_EXPIRED_CLAIM
                    || action == Action.RELEASE_TERMINAL_LEASE
                    || action == Action.REPLAY_RECORDED_RECEIPT;
            case RETRY_REQUIRED -> action == Action.RETRY_IDEMPOTENT_EFFECT;
            case MANUAL_REVIEW, INTEGRITY_FAILURE -> action == Action.BLOCK_FOR_MANUAL_REVIEW;
        };
    }

    private static List<String> immutableEvidence(List<String> references) {
        List<String> values = Objects.requireNonNull(references, "evidenceReferences").stream()
                .map(value -> requireText(value, "evidenceReference"))
                .toList();
        if (new LinkedHashSet<>(values).size() != values.size()) {
            throw new IllegalArgumentException("evidenceReferences must not contain duplicates");
        }
        return List.copyOf(values);
    }

    private static String requireText(String value, String name) {
        String normalized = Objects.requireNonNull(value, name).trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }

    public enum Disposition {
        CONSISTENT,
        REPAIRED,
        RETRY_REQUIRED,
        MANUAL_REVIEW,
        INTEGRITY_FAILURE
    }

    public enum Action {
        NONE(false, false, false),
        REQUEUE_EXPIRED_CLAIM(false, true, false),
        RELEASE_TERMINAL_LEASE(false, true, false),
        REPLAY_RECORDED_RECEIPT(true, false, false),
        RETRY_IDEMPOTENT_EFFECT(true, true, true),
        BLOCK_FOR_MANUAL_REVIEW(false, false, false);

        private final boolean requiresIdempotencyProof;
        private final boolean requiresCurrentFenceProof;
        private final boolean automaticSideEffect;

        Action(
                boolean requiresIdempotencyProof,
                boolean requiresCurrentFenceProof,
                boolean automaticSideEffect
        ) {
            this.requiresIdempotencyProof = requiresIdempotencyProof;
            this.requiresCurrentFenceProof = requiresCurrentFenceProof;
            this.automaticSideEffect = automaticSideEffect;
        }

        public boolean requiresIdempotencyProof() {
            return requiresIdempotencyProof;
        }

        public boolean requiresCurrentFenceProof() {
            return requiresCurrentFenceProof;
        }

        public boolean automaticSideEffect() {
            return automaticSideEffect;
        }
    }
}
