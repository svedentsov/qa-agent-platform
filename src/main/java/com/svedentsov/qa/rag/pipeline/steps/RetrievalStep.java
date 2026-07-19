package com.svedentsov.qa.rag.pipeline.steps;

import com.svedentsov.qa.knowledge.service.KnowledgeBaseService;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTaskEventPort;
import com.svedentsov.qa.rag.pipeline.RagFlowContext;
import com.svedentsov.qa.rag.pipeline.RagPipelineStep;
import com.svedentsov.qa.rag.retrieval.HybridRetrievalStrategy;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import com.svedentsov.qa.web.application.service.FileContentService;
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
    private final AssistantTaskEventPort taskEventPort;
    private final KnowledgeBaseService knowledgeBaseService;
    private final FileContentService fileContentService;

    @Override
    public Mono<RagFlowContext> process(RagFlowContext context) {
        log.info("RetrievalStep: Инициирован сбор контекста для сессии {}", context.sessionId());

        return notifyStatus(context, "Выполняю поиск в источниках...")
                .then(Mono.defer(() -> {
                    Flux<Document> explicitDocs = Flux.concat(
                            knowledgeBaseService.getDocuments(context.targetKnowledgeIds()),
                            fileContentService.getDocuments(context.targetFileIds())
                    );
                    Mono<List<Document>> searchDocs = retrievalStrategy.retrieve(
                            context.processedQueries(),
                            context.originalQuery(),
                            context.topK(),
                            context.similarityThreshold(),
                            null
                    );
                    return explicitDocs.collectList()
                        .zipWith(searchDocs)
                        .map(tuple -> {
                            log.debug("RetrievalStep: Найдено {} явных и {} поисковых документов", tuple.getT1().size(), tuple.getT2().size());
                            return context.withExplicitDocuments(tuple.getT1())
                                    .withRetrievedDocuments(tuple.getT2());
                        });
                }));
    }

    private Mono<Void> notifyStatus(RagFlowContext context, String message) {
        return taskLifecycleService.getActiveTaskForSession(context.sessionId())
                .doOnNext(task -> taskEventPort.emit(task.getId(), new AssistantStreamEvent.StatusUpdate(message)))
                .then();
    }
}
