package com.example.ragollama.rag.pipeline.steps;

import com.example.ragollama.rag.domain.RagResponseProcessor;
import com.example.ragollama.rag.domain.generation.RagAnswerRefinerAgent;
import com.example.ragollama.rag.domain.model.RagAnswer;
import com.example.ragollama.rag.pipeline.RagFlowContext;
import com.example.ragollama.rag.pipeline.RagPipelineStep;
import com.example.ragollama.shared.metrics.MetricService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Slf4j
@Component
@Order(40)
@RequiredArgsConstructor
public class RobustGenerationCompositeStep implements RagPipelineStep {

    private final GenerationStep generationStep;
    private final ResponseValidationStep validationStep;
    private final RagAnswerRefinerAgent refinerAgent;
    private final RagResponseProcessor responseProcessor;
    private final MetricService metricService;

    @Override
    public Mono<RagFlowContext> process(RagFlowContext context) {
        log.info("Шаг [40] Robust Generation: запуск цикла генерации для {} документов...", context.allDocuments().size());
        return generate(context)
                .flatMap(this::validate)
                .flatMap(this::refineIfNecessary)
                .map(this::finalizeAnswer);
    }

    private Mono<RagFlowContext> generate(RagFlowContext context) {
        return metricService.recordTimer("rag.step.generation", () -> generationStep.process(context));
    }

    private Mono<RagFlowContext> validate(RagFlowContext context) {
        return metricService.recordTimer("rag.step.validation", () -> validationStep.process(context));
    }

    private Mono<RagFlowContext> refineIfNecessary(RagFlowContext context) {
        RagAnswer answer = context.finalAnswer();
        if (answer == null || answer.validationReport() == null || answer.validationReport().isValid()) {
            return Mono.just(context);
        }
        log.warn("AI-Критик отклонил ответ. Запуск Refinement агента. Проблемы: {}",
                answer.validationReport().findings().size());
        return refinerAgent.refine(answer, context.originalQuery(), context.allDocuments())
                .map(context::withFinalAnswer)
                .doOnSuccess(c -> log.info("Ответ успешно скорректирован."));
    }

    private RagFlowContext finalizeAnswer(RagFlowContext context) {
        RagAnswer answer = context.finalAnswer();
        if (answer == null) return context;
        String cleanText = responseProcessor.extractFinalAnswer(answer.answer());
        RagAnswer cleanedAnswer = new RagAnswer(
                cleanText,
                answer.sourceCitations(),
                answer.queryFormationHistory(),
                answer.finalPrompt(),
                answer.trustScoreReport(),
                answer.validationReport()
        );
        return context.withFinalAnswer(cleanedAnswer);
    }
}
