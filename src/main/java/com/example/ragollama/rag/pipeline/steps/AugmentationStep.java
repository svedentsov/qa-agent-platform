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

@Slf4j
@Component
@Order(38)
@RequiredArgsConstructor
public class AugmentationStep implements RagPipelineStep {

    private final List<RagAdvisor> advisors;
    private final PromptService promptService;

    @Override
    public Mono<RagFlowContext> process(RagFlowContext context) {
        log.info("Шаг [38] Augmentation: запуск обогащения и сборки финального промпта...");
        Mono<RagFlowContext> finalContextMono = Flux.fromIterable(advisors)
                .reduce(Mono.just(context), (contextMono, advisor) -> contextMono.flatMap(advisor::advise))
                .flatMap(mono -> mono);
        return finalContextMono.flatMap(finalContext -> {
            String structuredContext = finalContext.compressedContext();
            if (structuredContext == null || structuredContext.isBlank()) {
                structuredContext = "<no_relevant_context_found />";
            }
            finalContext.promptModel().put("structuredContext", structuredContext);
            finalContext.promptModel().put("question", finalContext.originalQuery());
            return promptService.renderAsync("ragPrompt", finalContext.promptModel())
                    .map(promptString -> {
                        log.debug("Этап Augmentation успешно завершен. Финальный промпт собран.");
                        return finalContext.withFinalPrompt(new Prompt(promptString));
                    });
        });
    }
}
