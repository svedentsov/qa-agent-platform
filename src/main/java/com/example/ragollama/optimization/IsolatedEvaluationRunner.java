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

@Slf4j
@Service
@RequiredArgsConstructor
public class IsolatedEvaluationRunner {

    private final RagEvaluationService evaluationService;

    public Mono<EvaluationResult> runWithPromptOverride(String promptName, String newPromptContent) {
        Mono<EvaluationResult> evaluationMono = evaluationService.evaluate();

        if (newPromptContent != null) {
            return evaluationMono.contextWrite(ctx -> {
                Map<String, String> overrides = new HashMap<>();
                if (ctx.hasKey(PromptService.PROMPT_OVERRIDE_CONTEXT_KEY)) {
                    overrides.putAll(ctx.get(PromptService.PROMPT_OVERRIDE_CONTEXT_KEY));
                }
                overrides.put(promptName, newPromptContent);

                log.info("Запуск оценки с переопределением промпта '{}'.", promptName);
                return ctx.put(PromptService.PROMPT_OVERRIDE_CONTEXT_KEY, overrides);
            });
        }

        return evaluationMono;
    }

    public Mono<EvaluationResult> runEvaluationWithOverrides(Map<String, Object> overrides) {
        return evaluationService.evaluate();
    }
}
