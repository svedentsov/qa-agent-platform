package com.example.ragollama.rag.pipeline.steps;

import com.example.ragollama.orchestration.dto.UniversalResponse;
import com.example.ragollama.rag.pipeline.RagFlowContext;
import com.example.ragollama.rag.pipeline.RagPipelineStep;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.task.TaskLifecycleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Шаг RAG-конвейера, отвечающий за интеллектуальное сжатие контекста.
 * <p>
 * Использует быструю LLM для извлечения только самых релевантных фактов
 * из полного, расширенного контекста, чтобы уменьшить "шум" для финальной
 * модели-генератора.
 */
@Slf4j
@Component
@Order(35)
@RequiredArgsConstructor
public class ContextualCompressionStep implements RagPipelineStep {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final TaskLifecycleService taskLifecycleService;

    /**
     * {@inheritDoc}
     */
    @Override
    public Mono<RagFlowContext> process(RagFlowContext context) {
        List<Document> documents = context.rerankedDocuments();
        if (documents.isEmpty()) {
            log.info("Шаг [35] Context Compression: пропущен, нет документов для сжатия.");
            return Mono.just(context.withCompressedContext(""));
        }
        log.info("Шаг [35] Context Compression: запуск сжатия {} документов...", documents.size());

        taskLifecycleService.getActiveTaskForSession(context.sessionId())
                .doOnNext(task -> taskLifecycleService.emitEvent(task.getId(), new UniversalResponse.StatusUpdate("Сжимаю найденную информацию...")))
                .subscribe();

        String documentsForPrompt = documents.stream()
                .map(doc -> String.format("<doc id=\"%s\">\n%s\n</doc>",
                        doc.getMetadata().get("chunkId"), doc.getText()))
                .collect(Collectors.joining("\n\n"));
        return promptService.renderAsync("contextCompressorPrompt", Map.of(
                "question", context.originalQuery(),
                "documents", documentsForPrompt
        )).flatMap(promptString -> {
            return llmClient.callChat(new Prompt(promptString), ModelCapability.FASTEST, false)
                    .map(tuple -> {
                        String compressedText = tuple.getT1();
                        log.info("Контекст успешно сжат.");
                        return context.withCompressedContext(compressedText);
                    });
        });
    }
}
