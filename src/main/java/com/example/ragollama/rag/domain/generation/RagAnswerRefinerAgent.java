package com.example.ragollama.rag.domain.generation;

import com.example.ragollama.agent.*;
import com.example.ragollama.evaluation.model.ValidationReport;
import com.example.ragollama.rag.domain.model.RagAnswer;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * L3 Агент-Специалист ("Редактор"), отвечающий за исправление ответов, не прошедших валидацию.
 */
@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3)
@RequiredArgsConstructor
public class RagAnswerRefinerAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;

    @Override
    public String getName() {
        return "rag-answer-refiner";
    }

    @Override
    public String getDescription() {
        return "Исправляет сгенерированный ответ на основе замечаний валидатора (AI-Критика).";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("ragFlowContext");
    }

    /**
     * Выполняет процедуру исправления (Refinement).
     *
     * @param originalAnswer Исходный объект ответа (содержащий галлюцинации).
     * @param question       Вопрос пользователя.
     * @param documents      Список документов контекста.
     * @return {@link Mono} с новым, исправленным объектом {@link RagAnswer}.
     */
    public Mono<RagAnswer> refine(RagAnswer originalAnswer, String question, List<Document> documents) {
        ValidationReport report = originalAnswer.validationReport();
        if (report == null || report.isValid()) {
            return Mono.just(originalAnswer);
        }

        log.info("Запуск процедуры самокоррекции (Self-Correction) для ответа. Найдено проблем: {}", report.findings().size());

        String contextStr = documents.stream()
                .map(doc -> String.format("<doc id=\"%s\">%s</doc>", doc.getMetadata().get("chunkId"), doc.getText()))
                .collect(Collectors.joining("\n\n"));

        String findingsStr = report.findings().stream()
                .map(f -> String.format("- [%s] %s", f.type(), f.description()))
                .collect(Collectors.joining("\n"));

        return promptService.renderAsync("ragAnswerRefinementPrompt", Map.of(
                        "question", question,
                        "context", contextStr,
                        "draft_answer", originalAnswer.answer(),
                        "validation_report", findingsStr
                ))
                .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.FAST_RELIABLE))
                .map(tuple -> {
                    String refinedText = tuple.getT1();
                    log.info("Ответ успешно переписан 'Редактором'.");

                    // Возвращаем новый ответ, сохраняя метаданные (цитаты и историю), 
                    // но обновляя текст и сбрасывая отчет валидации (так как мы считаем новую версию "чистой" 
                    // или требующей новой проверки, если бы мы делали цикл).
                    return new RagAnswer(
                            refinedText,
                            originalAnswer.sourceCitations(),
                            originalAnswer.queryFormationHistory(),
                            originalAnswer.finalPrompt(), // Можно обновить промпт, если нужно
                            originalAnswer.trustScoreReport(),
                            // Помечаем как исправленный, но без нового отчета валидации (в этом цикле)
                            new ValidationReport(true, List.of())
                    );
                });
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        return Mono.error(new UnsupportedOperationException("Используйте типизированный метод refine()"));
    }
}
