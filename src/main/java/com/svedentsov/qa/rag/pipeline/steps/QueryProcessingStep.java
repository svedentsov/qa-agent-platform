package com.svedentsov.qa.rag.pipeline.steps;

import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTaskEventPort;
import com.svedentsov.qa.rag.agent.QueryProcessingPipeline;
import com.svedentsov.qa.rag.pipeline.RagFlowContext;
import com.svedentsov.qa.rag.pipeline.RagPipelineStep;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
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
    private final AssistantTaskEventPort taskEventPort;

    @Override
    public Mono<RagFlowContext> process(RagFlowContext context) {
        log.info("Шаг [10] Query Processing: запуск обработки запроса '{}'", context.originalQuery());

        return taskLifecycleService.getActiveTaskForSession(context.sessionId())
                .doOnNext(task -> taskEventPort.emit(task.getId(), new AssistantStreamEvent.StatusUpdate("Анализирую ваш вопрос...")))
                .then(Mono.defer(() -> queryProcessingPipeline.process(context.originalQuery())
                        .map(context::withProcessedQueries)));
    }
}
