package com.svedentsov.qa.rag.pipeline.steps;

import com.svedentsov.qa.rag.api.dto.StreamingResponsePart;
import com.svedentsov.qa.rag.domain.GenerationService;
import com.svedentsov.qa.rag.domain.model.QueryFormationStep;
import com.svedentsov.qa.rag.pipeline.RagFlowContext;
import com.svedentsov.qa.rag.pipeline.RagPipelineStep;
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
        return generationService.generate(context.finalPrompt(), context.allDocuments(), history, context.modelName())
                .map(context::withFinalAnswer);
    }

    public Flux<StreamingResponsePart> generateStructuredStream(Prompt prompt, List<Document> documents, List<QueryFormationStep> queryFormationHistory) {
        return generateStructuredStream(prompt, documents, queryFormationHistory, null);
    }

    public Flux<StreamingResponsePart> generateStructuredStream(Prompt prompt, List<Document> documents, List<QueryFormationStep> queryFormationHistory, String modelName) {
        log.info("Шаг [40] Generation (Stream): делегирование генерации потокового ответа для {} документов.", documents.size());
        return generationService.generateStructuredStream(prompt, documents, queryFormationHistory, modelName);
    }
}
