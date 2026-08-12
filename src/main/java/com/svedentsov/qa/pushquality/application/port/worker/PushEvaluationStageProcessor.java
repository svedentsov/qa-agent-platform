package com.svedentsov.qa.pushquality.application.port.worker;

import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.StageOutcome;
import reactor.core.publisher.Mono;

/**
 * Processes exactly one claimed stage.
 */
@FunctionalInterface
public interface PushEvaluationStageProcessor {

    Mono<StageOutcome> process(ClaimedJob job);
}
