package com.example.ragollama.agent.pipelines;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.scaffolding.CompilerAgent;
import com.example.ragollama.scaffolding.SelfModificationAgent;
import com.example.ragollama.optimization.InteractionAnalyzerAgent;
import com.example.ragollama.optimization.PromptRefinementAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Замкнутый конвейер самосовершенствования.
 * <p>
 * Реализует полный цикл: анализ неэффективности, генерация улучшения,
 * его применение и проверка.
 */
@Component
@RequiredArgsConstructor
public class SelfImprovementPipeline implements AgentPipeline {

    private final InteractionAnalyzerAgent analyzerAgent;
    private final PromptRefinementAgent refinementAgent;
    private final SelfModificationAgent modificationAgent;
    private final CompilerAgent compilerAgent;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "self-improvement-pipeline";
    }

    /**
     * {@inheritDoc}
     * <p>
     * Определяет четыре последовательных этапа:
     * <ol>
     *     <li>Анализ логов и поиск неэффективности.</li>
     *     <li>Генерация diff-патча для улучшения проблемного промпта.</li>
     *     <li>**Применение патча к исходному коду (требует утверждения).**</li>
     *     <li>Запуск компиляции для проверки, что система не сломана.</li>
     * </ol>
     *
     * @return Список этапов конвейера.
     */
    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(analyzerAgent),
                List.of(refinementAgent),
                List.of(modificationAgent),
                List.of(compilerAgent)
        );
    }
}
