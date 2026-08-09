package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .EvaluationSubjectType;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Shared immutable fields required by the durable semantic-attempt boundary.
 *
 * <p>The legacy stage coordinator and the configurable evaluator coordinator
 * keep separate public command records, but both execute through the same
 * persistence, retry and circuit-breaker lifecycle.</p>
 */
interface PushSemanticEvaluationCommand {

    UUID projectId();

    UUID runId();

    UUID rowEvaluationId();

    UUID approvalId();

    String configFingerprint();

    SemanticContentItem item();

    Map<SemanticTaskType, PushSemanticBatchVersions> taskVersions();

    Instant retentionDeadline();

    SemanticCachePolicy semanticCachePolicy();

    EvaluationSubjectType evaluationSubjectType();

    UUID evaluationSubjectId();

    PushEvaluatorExecutionPlan evaluatorPlan();
}
