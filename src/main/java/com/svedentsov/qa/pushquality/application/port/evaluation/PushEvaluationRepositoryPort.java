package com.svedentsov.qa.pushquality.application.port.evaluation;

/**
 * Canonical composition for the workflow that owns the complete evaluation
 * persistence transaction. Narrow callers inject an individual role instead.
 */
public interface PushEvaluationRepositoryPort extends
        PushEvaluationContextReader,
        PushEvaluationFactWriter,
        PushEvaluationProjectionReader {
}
