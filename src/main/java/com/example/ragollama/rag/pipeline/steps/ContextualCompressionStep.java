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

@Slf4j
@Component
@Order(35)
@RequiredArgsConstructor
public class ContextualCompressionStep implements RagPipelineStep {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final TaskLifecycleService taskLifecycleService;

    @Override
    public Mono<RagFlowContext> process(RagFlowContext context) {
        List<Document> searchDocs = context.rerankedDocuments();
        if (searchDocs.isEmpty()) {
            log.info("ContextualCompressionStep: результаты поиска пусты, сжатие не требуется.");
            return Mono.just(context.withCompressedContext(""));
        }
        log.info("ContextualCompressionStep: сжатие {} найденных документов...", searchDocs.size());
        taskLifecycleService.getActiveTaskForSession(context.sessionId())
                .doOnNext(task -> taskLifecycleService.emitEvent(task.getId(), new UniversalResponse.StatusUpdate("Сжимаю результаты поиска...")))
                .subscribe();
        String docsForCompression = searchDocs.stream()
                .map(doc -> String.format("<doc id=\"%s\">\n%s\n</doc>",
                        doc.getMetadata().get("chunkId"), doc.getText()))
                .collect(Collectors.joining("\n\n"));
        return promptService.renderAsync("contextCompressorPrompt", Map.of(
                "question", context.originalQuery(),
                "documents", docsForCompression
        )).flatMap(promptString ->
                llmClient.callChat(new Prompt(promptString), ModelCapability.FASTEST, false)
                        .map(tuple -> {
                            log.info("ContextualCompressionStep: поиск успешно сжат.");
                            return context.withCompressedContext(tuple.getT1());
                        })
        );
    }
}
