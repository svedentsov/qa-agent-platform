package com.svedentsov.qa.orchestration.runtime.postrun;

/** Durable execution phases used to decide whether an expired lease is safe to recover. */
enum PostRunReviewPhase {
    PREPARING,
    REVIEWING,
    OUTPUT_PERSISTED,
    ROUTING,
    FINALIZING,
    TERMINAL,
    RECOVERY_ACTION_REQUIRED
}
