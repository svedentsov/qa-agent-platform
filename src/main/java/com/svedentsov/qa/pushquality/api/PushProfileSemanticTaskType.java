package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;

/**
 * Transport enum for the retained task-level profile prompt slots.
 *
 * <p>Do not derive this list from the internal semantic task enum: the
 * profile-owned workflow deliberately exposes only its supported slots.</p>
 */
public enum PushProfileSemanticTaskType {
    CLAIM_EXTRACT,
    LANGUAGE_RELATION_EVALUATE,
    TONE_SAFETY_CLASSIFY,
    FINDING_VERIFY;

    public SemanticTaskType semanticTaskType() {
        return SemanticTaskType.valueOf(name());
    }
}
