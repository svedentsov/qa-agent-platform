package com.svedentsov.qa.evaluation;

import com.svedentsov.qa.shared.exception.ProcessingException;

/**
 * Fail-closed error for an evaluation request that has no authoritative,
 * project-scoped PostgreSQL dataset.
 */
public final class RagEvaluationDataUnavailableException extends ProcessingException {

    public RagEvaluationDataUnavailableException(String reason) {
        super(reason);
    }
}
