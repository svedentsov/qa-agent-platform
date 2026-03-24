package com.svedentsov.rag.rag.pipeline.steps;

import com.svedentsov.rag.knowledge.service.KnowledgeBaseService;
import com.svedentsov.rag.orchestration.dto.UniversalResponse;
import com.svedentsov.rag.rag.pipeline.RagFlowContext;
import com.svedentsov.rag.rag.pipeline.RagPipelineStep;
import com.svedentsov.rag.rag.retrieval.HybridRetrievalStrategy;
import com.svedentsov.rag.shared.task.TaskLifecycleService;
import com.svedentsov.rag.web.application.service.FileContentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;

@Slf4j
@Component
@Order(20)
@RequiredArgsConstructor
public class RetrievalStep implements RagPipelineStep {

    private final HybridRetrievalStrategy retrievalStrategy;
    private final TaskLifecycleService taskLifecycleService;
    private final KnowledgeBaseService knowledgeBaseService;
    private final FileContentService fileContentService;

    @Override
    public Mono<RagFlowContext> process(RagFlowContext context) {
        log.info("RetrievalStep: Инициирован сбор контекста для сессии {}", context.sessionId());

        notifyStatus(context, "Выполняю поиск в источниках...");

        Flux<Document> explicitDocs = Flux.concat(
                knowledgeBaseService.getDocuments(context.targetKnowledgeIds()),
                fileContentService.getDocuments(context.targetFileIds())
        );

        Mono<List<Document>> searchDocsMono = retrievalStrategy.retrieve(
                context.processedQueries(),
                context.originalQuery(),
                context.topK(),
                context.similarityThreshold(),
                null
        );

        return explicitDocs.collectList()
                .zipWith(searchDocsMono)
                .map(tuple -> {
                    log.debug("RetrievalStep: Найдено {} явных и {} поисковых документов", tuple.getT1().size(), tuple.getT2().size());
                    return context.withExplicitDocuments(tuple.getT1())
                            .withRetrievedDocuments(tuple.getT2());
                });
    }

    private void notifyStatus(RagFlowContext context, String message) {
        taskLifecycleService.getActiveTaskForSession(context.sessionId())
                .doOnNext(task -> taskLifecycleService.emitEvent(task.getId(), new UniversalResponse.StatusUpdate(message)))
                .subscribe();
    }
}
