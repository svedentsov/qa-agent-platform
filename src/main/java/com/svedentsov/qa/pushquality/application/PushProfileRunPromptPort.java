package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .Publication;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import reactor.core.publisher.Mono;

import java.util.UUID;

/** Finds the exact evaluator publication frozen for a started run. */
public interface PushProfileRunPromptPort {

    Mono<Publication> find(
            UUID projectId,
            UUID runId,
            SemanticTaskType taskType,
            String runConfigFingerprint
    );
}
