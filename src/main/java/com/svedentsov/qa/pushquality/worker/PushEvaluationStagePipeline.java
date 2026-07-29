package com.svedentsov.qa.pushquality.worker;

import com.svedentsov.qa.pushquality.application.port.worker.PushEvaluationStageHandler;
import com.svedentsov.qa.pushquality.application.port.worker.PushEvaluationStageProcessor;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.StageFailure;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.StageOutcome;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

@Component
public final class PushEvaluationStagePipeline implements PushEvaluationStageProcessor {

    private final Map<RunStatus, PushEvaluationStageHandler> handlers;

    public PushEvaluationStagePipeline(
            List<PushEvaluationStageHandler> handlers
    ) {
        Map<RunStatus, PushEvaluationStageHandler> byStage =
                new EnumMap<>(RunStatus.class);
        for (PushEvaluationStageHandler handler : handlers) {
            PushEvaluationStageHandler duplicate = byStage.putIfAbsent(
                    handler.stage(),
                    handler
            );
            if (duplicate != null) {
                throw new IllegalStateException(
                        "Duplicate Push Quality stage handler for " + handler.stage()
                );
            }
        }
        this.handlers = Map.copyOf(byStage);
    }

    @Override
    public Mono<StageOutcome> process(ClaimedJob job) {
        PushEvaluationStageHandler handler = handlers.get(job.runStatus());
        if (handler == null) {
            return Mono.error(new StageFailure("PIPELINE_STAGE_NOT_CONFIGURED", false));
        }
        return handler.process(job);
    }
}
