package com.svedentsov.rag.rag.pipeline.steps;

import com.svedentsov.rag.optimization.GraphContextExpanderService;
import com.svedentsov.rag.orchestration.dto.UniversalResponse;
import com.svedentsov.rag.rag.pipeline.RagFlowContext;
import com.svedentsov.rag.rag.pipeline.RagPipelineStep;
import com.svedentsov.rag.shared.config.properties.AppProperties;
import com.svedentsov.rag.shared.task.TaskLifecycleService;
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

    public GraphExpansionStep(GraphContextExpanderService expanderService, AppProperties appProperties, TaskLifecycleService taskLifecycleService) {
        this.expanderService = expanderService;
        this.taskLifecycleService = taskLifecycleService;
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

        taskLifecycleService.getActiveTaskForSession(context.sessionId())
                .doOnNext(task -> taskLifecycleService.emitEvent(task.getId(), new UniversalResponse.StatusUpdate("Ищу связи в графе знаний...")))
                .subscribe();

        return expanderService.expand(context.rerankedDocuments())
                .map(context::withRerankedDocuments);
    }
}
