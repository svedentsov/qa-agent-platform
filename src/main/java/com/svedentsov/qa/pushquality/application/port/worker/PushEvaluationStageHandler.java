package com.svedentsov.qa.pushquality.application.port.worker;

import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.StageOutcome;
import reactor.core.publisher.Mono;

/**
 * Stage-specific handler selected by the worker pipeline.
 */
public interface PushEvaluationStageHandler {

    RunStatus stage();

    Mono<StageOutcome> process(ClaimedJob job);
}
