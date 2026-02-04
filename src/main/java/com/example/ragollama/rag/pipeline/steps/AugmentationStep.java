package com.example.ragollama.rag.pipeline.steps;

import com.example.ragollama.rag.advisors.RagAdvisor;
import com.example.ragollama.rag.pipeline.RagFlowContext;
import com.example.ragollama.rag.pipeline.RagPipelineStep;
import com.example.ragollama.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@Component
@Order(38)
@RequiredArgsConstructor
public class AugmentationStep implements RagPipelineStep {

    private final List<RagAdvisor> advisors;
    private final PromptService promptService;

    @Override
    public Mono<RagFlowContext> process(RagFlowContext context) {
        log.info("Шаг [38] Augmentation: сборка финального контекста...");
        return Flux.fromIterable(advisors)
                .reduce(Mono.just(context), (contextMono, advisor) -> contextMono.flatMap(advisor::advise))
                .flatMap(mono -> mono)
                .flatMap(finalContext -> {
                    String explicitContext = finalContext.explicitDocuments().stream()
                            .map(doc -> String.format("<doc id=\"%s\" source=\"%s\">\n%s\n</doc>",
                                    doc.getMetadata().get("chunkId"),
                                    doc.getMetadata().get("source"),
                                    doc.getText()))
                            .collect(Collectors.joining("\n\n"));
                    finalContext.promptModel().put("userProvidedContext", explicitContext);
                    String searchContext = finalContext.compressedContext();
                    finalContext.promptModel().put("structuredContext", (searchContext == null || searchContext.isBlank()) ? "<no_search_results />" : searchContext);
                    finalContext.promptModel().put("question", finalContext.originalQuery());
                    return promptService.renderAsync("ragPrompt", finalContext.promptModel())
                            .map(promptString -> {
                                log.info("AugmentationStep: Финальный промпт собран. Длина контекста от пользователя: {} символов.", explicitContext.length());
                                return finalContext.withFinalPrompt(new Prompt(promptString));
                            });
                });
    }
}
