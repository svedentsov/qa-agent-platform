package com.example.ragollama.rag.pipeline.steps;

import com.example.ragollama.rag.api.dto.StreamingResponsePart;
import com.example.ragollama.rag.domain.GenerationService;
import com.example.ragollama.rag.domain.model.QueryFormationStep;
import com.example.ragollama.rag.pipeline.RagFlowContext;
import com.example.ragollama.rag.pipeline.RagPipelineStep;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;

@Component
@Order(40)
@RequiredArgsConstructor
@Slf4j
public class GenerationStep implements RagPipelineStep {

    private final GenerationService generationService;

    @Override
    public Mono<RagFlowContext> process(RagFlowContext context) {
        log.info("Шаг [40] Generation: подготовка к генерации ответа. Всего документов: {}", context.allDocuments().size());
        List<QueryFormationStep> history = context.processedQueries() != null ? context.processedQueries().formationHistory() : List.of();
        return generationService.generate(context.finalPrompt(), context.allDocuments(), history)
                .map(context::withFinalAnswer);
    }

    public Flux<StreamingResponsePart> generateStructuredStream(Prompt prompt, List<Document> documents, List<QueryFormationStep> queryFormationHistory) {
        log.info("Шаг [40] Generation (Stream): делегирование генерации потокового ответа для {} документов.", documents.size());
        return generationService.generateStructuredStream(prompt, documents, queryFormationHistory);
    }
}
