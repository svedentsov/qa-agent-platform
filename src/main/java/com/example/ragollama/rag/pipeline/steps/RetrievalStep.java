package com.example.ragollama.rag.pipeline.steps;

import com.example.ragollama.knowledge.service.KnowledgeBaseService;
import com.example.ragollama.orchestration.dto.UniversalResponse;
import com.example.ragollama.rag.pipeline.RagFlowContext;
import com.example.ragollama.rag.pipeline.RagPipelineStep;
import com.example.ragollama.rag.retrieval.HybridRetrievalStrategy;
import com.example.ragollama.shared.task.TaskLifecycleService;
import com.example.ragollama.web.FileContentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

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
        List<UUID> knowledgeIds = context.targetKnowledgeIds();
        List<UUID> fileIds = context.targetFileIds();
        log.info("RetrievalStep: Начало сбора документов. Явных Knowledge IDs: {}, File IDs: {}", knowledgeIds.size(), fileIds.size());
        taskLifecycleService.getActiveTaskForSession(context.sessionId())
                .doOnNext(task -> taskLifecycleService.emitEvent(task.getId(), new UniversalResponse.StatusUpdate("Собираю документы и запускаю поиск...")))
                .subscribe();
        Mono<List<Document>> explicitKnowledgeMono = knowledgeBaseService.getDocuments(knowledgeIds).collectList();
        Mono<List<Document>> explicitFilesMono = fileContentService.getDocuments(fileIds).collectList();
        Mono<List<Document>> searchMono = retrievalStrategy.retrieve(
                context.processedQueries(),
                context.originalQuery(),
                context.topK(),
                context.similarityThreshold(),
                null
        );
        return Mono.zip(explicitKnowledgeMono, explicitFilesMono, searchMono)
                .map(tuple -> {
                    List<Document> explicitDocs = new ArrayList<>();
                    explicitDocs.addAll(tuple.getT1());
                    explicitDocs.addAll(tuple.getT2());
                    List<Document> searchDocs = tuple.getT3();
                    log.info("RetrievalStep: Собрано {} явных документов и {} документов через поиск.", explicitDocs.size(), searchDocs.size());
                    return context.withExplicitDocuments(explicitDocs)
                            .withRetrievedDocuments(searchDocs);
                });
    }
}
