package com.svedentsov.qa.orchestration.runtime.postrun;

/**
 * Origin and trust class of a post-run evidence package.
 *
 * <p>Only evidence produced by a complete real execution is eligible to create
 * production learning candidates. Other classes remain useful for diagnostics
 * and evaluation, but must never silently mutate memory, skills or policy.</p>
 */
public enum PostRunEvidenceProvenance {
    REAL(true),
    SYNTHETIC(false),
    FAULT_INJECTION(false),
    REPLAY(false),
    RECOVERY(false),
    MIGRATED_LEGACY(false),
    INCOMPLETE(false);

    private final boolean productionLearningEligible;

    PostRunEvidenceProvenance(boolean productionLearningEligible) {
        this.productionLearningEligible = productionLearningEligible;
    }

    public boolean productionLearningEligible() {
        return productionLearningEligible;
    }
}
