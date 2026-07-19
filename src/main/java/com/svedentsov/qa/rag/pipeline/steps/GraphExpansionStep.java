package com.svedentsov.qa.rag.pipeline.steps;

import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTaskEventPort;
import com.svedentsov.qa.optimization.GraphContextExpanderService;
import com.svedentsov.qa.rag.pipeline.RagFlowContext;
import com.svedentsov.qa.rag.pipeline.RagPipelineStep;
import com.svedentsov.qa.shared.config.properties.AppProperties;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
@Order(27)
@Slf4j
@ConditionalOnProperty(name = "app.expansion.graph.enabled", havingValue = "true")
public class GraphExpansionStep implements RagPipelineStep {

    private final GraphContextExpanderService expanderService;
    private final TaskLifecycleService taskLifecycleService;
    private final AssistantTaskEventPort taskEventPort;

    public GraphExpansionStep(
            GraphContextExpanderService expanderService,
            AppProperties appProperties,
            TaskLifecycleService taskLifecycleService,
            AssistantTaskEventPort taskEventPort
    ) {
        this.expanderService = expanderService;
        this.taskLifecycleService = taskLifecycleService;
        this.taskEventPort = taskEventPort;
        if (appProperties.expansion().graph().enabled()) {
            log.info("Активирован шаг конвейера: GraphExpansionStep");
        }
    }

    @Override
    public Mono<RagFlowContext> process(RagFlowContext context) {
        if (context.rerankedDocuments().isEmpty()) {
            return Mono.just(context);
        }
        log.info("Шаг [27] Graph Expansion: расширение контекста через Граф Знаний...");

        return taskLifecycleService.getActiveTaskForSession(context.sessionId())
                .doOnNext(task -> taskEventPort.emit(task.getId(), new AssistantStreamEvent.StatusUpdate("Ищу связи в графе знаний...")))
                .then(Mono.defer(() -> expanderService.expand(context.rerankedDocuments())
                        .map(context::withRerankedDocuments)));
    }
}
