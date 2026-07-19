package com.svedentsov.qa.rag.pipeline.steps;

import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTaskEventPort;
import com.svedentsov.qa.rag.pipeline.RagFlowContext;
import com.svedentsov.qa.rag.pipeline.RagPipelineStep;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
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
    private final AssistantTaskEventPort taskEventPort;

    @Override
    public Mono<RagFlowContext> process(RagFlowContext context) {
        List<Document> searchDocs = context.rerankedDocuments();
        if (searchDocs.isEmpty()) {
            log.info("ContextualCompressionStep: результаты поиска пусты, сжатие не требуется.");
            return Mono.just(context.withCompressedContext(""));
        }
        log.info("ContextualCompressionStep: сжатие {} найденных документов...", searchDocs.size());
        String docsForCompression = searchDocs.stream()
                .map(doc -> String.format("<doc id=\"%s\">\n%s\n</doc>",
                        doc.getMetadata().get("chunkId"), doc.getText()))
                .collect(Collectors.joining("\n\n"));
        return taskLifecycleService.getActiveTaskForSession(context.sessionId())
                .doOnNext(task -> taskEventPort.emit(task.getId(), new AssistantStreamEvent.StatusUpdate("Сжимаю результаты поиска...")))
                .then(Mono.defer(() -> promptService.renderAsync("contextCompressorPrompt", Map.of(
                        "question", context.originalQuery(),
                        "documents", docsForCompression
                )).flatMap(promptString ->
                        llmClient.callChat(new Prompt(promptString), ModelCapability.FASTEST, false)
                                .map(tuple -> {
                                    log.info("ContextualCompressionStep: поиск успешно сжат.");
                                    return context.withCompressedContext(tuple.getT1());
                                })
                )));
    }
}
