package com.example.ragollama.agent.pipelines;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.analytics.domain.ImpactAnalyzerAgent;
import com.example.ragollama.agent.git.domain.GitInspectorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Реализация конвейера для анализа влияния (Impact Analysis) изменений в коде.
 * <p>
 * Этот конвейер инкапсулирует двухэтапный процесс:
 * <ol>
 *     <li><b>Сбор контекста:</b> {@link GitInspectorAgent} извлекает список
 *     измененных файлов между двумя Git-ссылками.</li>
 *     <li><b>Анализ:</b> {@link ImpactAnalyzerAgent} принимает этот список
 *     и использует LLM для прогнозирования потенциального влияния этих
 *     изменений на другие компоненты системы.</li>
 * </ol>
 * Эта последовательная структура обеспечивает, что анализ всегда выполняется на актуальных и релевантных данных.
 */
@Component
@RequiredArgsConstructor
public class ImpactAnalysisPipeline implements AgentPipeline {

    private final GitInspectorAgent gitInspector;
    private final ImpactAnalyzerAgent impactAnalyzer;

    /**
     * {@inheritDoc}
     *
     * @return Уникальное имя конвейера "impact-analysis-pipeline".
     */
    @Override
    public String getName() {
        return "impact-analysis-pipeline";
    }

    /**
     * {@inheritDoc}
     *
     * @return Список из двух последовательных этапов, так как анализ
     * зависит от результатов инспекции Git.
     */
    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(gitInspector),
                List.of(impactAnalyzer)
        );
    }
}
