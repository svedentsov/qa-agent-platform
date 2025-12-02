package com.example.ragollama.optimization;

import com.example.ragollama.evaluation.RagEvaluationService;
import com.example.ragollama.evaluation.model.EvaluationResult;
import com.example.ragollama.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.Map;

/**
 * Сервис-исполнитель для запуска оценки RAG в изолированном контексте.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IsolatedEvaluationRunner {

    private final RagEvaluationService evaluationService;

    /**
     * Запускает прогон оценки с временным переопределением промпта.
     * Операция выполняется полностью неблокирующим образом.
     *
     * @param promptName       Имя промпта для переопределения (например, "ragPrompt").
     * @param newPromptContent Новое содержимое промпта. Если `null`, используется baseline.
     * @return {@link Mono} с результатом оценки.
     */
    public Mono<EvaluationResult> runWithPromptOverride(String promptName, String newPromptContent) {
        Mono<EvaluationResult> evaluationMono = evaluationService.evaluate();

        if (newPromptContent != null) {
            // Оборачиваем выполнение в контекст с переопределением
            return evaluationMono.contextWrite(ctx -> {
                Map<String, String> overrides = new HashMap<>();
                if (ctx.hasKey(PromptService.PROMPT_OVERRIDE_CONTEXT_KEY)) {
                    // Если уже есть overrides, копируем их (для вложенности)
                    overrides.putAll(ctx.get(PromptService.PROMPT_OVERRIDE_CONTEXT_KEY));
                }
                overrides.put(promptName, newPromptContent);

                log.info("Запуск оценки с переопределением промпта '{}'.", promptName);
                return ctx.put(PromptService.PROMPT_OVERRIDE_CONTEXT_KEY, overrides);
            });
        }

        return evaluationMono;
    }

    /**
     * Заглушка для существующего метода, вызывающего оценку с переопределением конфигурации.
     * В будущем здесь также можно использовать Context для переопределения параметров конфига.
     */
    public Mono<EvaluationResult> runEvaluationWithOverrides(Map<String, Object> overrides) {
        // TODO: Реализовать проброс параметров конфигурации через Reactor Context
        return evaluationService.evaluate();
    }
}
