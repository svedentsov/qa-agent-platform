package com.svedentsov.rag.rag.pipeline.steps;

import com.svedentsov.rag.orchestration.dto.UniversalResponse;
import com.svedentsov.rag.rag.agent.QueryProcessingPipeline;
import com.svedentsov.rag.rag.pipeline.RagFlowContext;
import com.svedentsov.rag.rag.pipeline.RagPipelineStep;
import com.svedentsov.rag.shared.task.TaskLifecycleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
@Order(10)
@Slf4j
@RequiredArgsConstructor
public class QueryProcessingStep implements RagPipelineStep {

    private final QueryProcessingPipeline queryProcessingPipeline;
    private final TaskLifecycleService taskLifecycleService;

    @Override
    public Mono<RagFlowContext> process(RagFlowContext context) {
        log.info("Шаг [10] Query Processing: запуск обработки запроса '{}'", context.originalQuery());

        taskLifecycleService.getActiveTaskForSession(context.sessionId())
                .doOnNext(task -> taskLifecycleService.emitEvent(task.getId(), new UniversalResponse.StatusUpdate("Анализирую ваш вопрос...")))
                .subscribe();

        return queryProcessingPipeline.process(context.originalQuery())
                .map(context::withProcessedQueries);
    }
}
