package com.example.ragollama.agent.pipelines;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.optimization.CurationCandidateFinderAgent;
import com.example.ragollama.optimization.DocumentEnhancerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Конвейер для проактивного курирования и обогащения базы знаний.
 * <p>
 * Запускается по расписанию в фоновом режиме для выполнения ресурсоемких
 * операций по улучшению качества данных в `vector_store`.
 */
@Component
@RequiredArgsConstructor
public class KnowledgeCurationPipeline implements AgentPipeline {
    private final CurationCandidateFinderAgent finderAgent;
    private final DocumentEnhancerAgent enhancerAgent;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "knowledge-curation-pipeline";
    }

    /**
     * {@inheritDoc}
     * <p>
     * Определяет два последовательных этапа: сначала поиск кандидатов
     * на курирование, затем их обогащение метаданными.
     *
     * @return Список этапов конвейера.
     */
    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(finderAgent),
                List.of(enhancerAgent)
        );
    }
}
