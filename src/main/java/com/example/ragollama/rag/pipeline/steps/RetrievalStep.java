package com.example.ragollama.rag.pipeline.steps;

import com.example.ragollama.orchestration.dto.UniversalResponse;
import com.example.ragollama.rag.pipeline.RagFlowContext;
import com.example.ragollama.rag.pipeline.RagPipelineStep;
import com.example.ragollama.rag.retrieval.HybridRetrievalStrategy;
import com.example.ragollama.shared.task.TaskLifecycleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Шаг RAG-конвейера, отвечающий за извлечение релевантных документов.
 * Поддерживает фильтрацию по конкретным файлам, если они указаны в контексте.
 */
@Slf4j
@Component
@Order(20)
@RequiredArgsConstructor
public class RetrievalStep implements RagPipelineStep {

    private final HybridRetrievalStrategy retrievalStrategy;
    private final TaskLifecycleService taskLifecycleService;

    /**
     * {@inheritDoc}
     */
    @Override
    public Mono<RagFlowContext> process(RagFlowContext context) {
        log.info("Шаг [20] Retrieval: запуск поиска...");
        taskLifecycleService.getActiveTaskForSession(context.sessionId())
                .doOnNext(task -> taskLifecycleService.emitEvent(task.getId(), new UniversalResponse.StatusUpdate("Ищу информацию в базе знаний...")))
                .subscribe();
        Filter.Expression fileFilter = buildFileFilter(context.targetFileIds());
        return retrievalStrategy.retrieve(
                        context.processedQueries(),
                        context.originalQuery(),
                        context.topK(),
                        context.similarityThreshold(),
                        fileFilter
                )
                .map(context::withRetrievedDocuments);
    }

    private Filter.Expression buildFileFilter(List<UUID> fileIds) {
        if (fileIds == null || fileIds.isEmpty()) {
            return null;
        }
        log.info("Ограничение поиска по {} файлам.", fileIds.size());
        List<String> stringIds = fileIds.stream()
                .map(UUID::toString)
                .collect(Collectors.toList());
        return new Filter.Expression(
                Filter.ExpressionType.IN,
                new Filter.Key("documentId"),
                new Filter.Value(stringIds)
        );
    }
}
