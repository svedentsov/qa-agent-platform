package com.svedentsov.qa.rag.pipeline.steps;

import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTaskEventPort;
import com.svedentsov.qa.rag.domain.reranking.RerankingService;
import com.svedentsov.qa.rag.pipeline.RagFlowContext;
import com.svedentsov.qa.rag.pipeline.RagPipelineStep;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;

@Component
@Order(25)
@Slf4j
@RequiredArgsConstructor
public class RerankingStep implements RagPipelineStep {

    private final RerankingService rerankingService;
    private final TaskLifecycleService taskLifecycleService;
    private final AssistantTaskEventPort taskEventPort;

    @Override
    public Mono<RagFlowContext> process(RagFlowContext context) {
        if (context.retrievedDocuments().isEmpty()) {
            return Mono.just(context);
        }
        log.info("Шаг [25] Reranking: запуск переранжирования {} документов...", context.retrievedDocuments().size());

        return taskLifecycleService.getActiveTaskForSession(context.sessionId())
                .doOnNext(task -> taskEventPort.emit(task.getId(), new AssistantStreamEvent.StatusUpdate("Оцениваю релевантность найденного...")))
                .then(Mono.fromCallable(() -> {
            List<Document> reranked = rerankingService.rerank(
                    context.retrievedDocuments(),
                    context.originalQuery()
            );
            log.debug("Переранжирование завершено. Количество документов: {}", reranked.size());
            return context.withRerankedDocuments(reranked);
        }));
    }
}
