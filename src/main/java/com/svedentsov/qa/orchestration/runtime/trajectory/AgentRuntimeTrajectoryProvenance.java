package com.svedentsov.qa.orchestration.runtime.trajectory;

/** Trusted write-path classification; it is never inferred from model text. */
public enum AgentRuntimeTrajectoryProvenance {
    REAL(true),
    RECOVERY(false),
    REPLAY(false),
    SYNTHETIC(false),
    FAULT_INJECTION(false),
    MIGRATED_LEGACY(false),
    INCOMPLETE(false),
    LEGACY_UNVERIFIED(false);

    private final boolean productionLearningEligible;

    AgentRuntimeTrajectoryProvenance(boolean productionLearningEligible) {
        this.productionLearningEligible = productionLearningEligible;
    }

    public boolean productionLearningEligible() {
        return productionLearningEligible;
    }
}
