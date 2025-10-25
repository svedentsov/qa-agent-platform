package com.example.ragollama.agent.pipelines;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.prometheus.AnalogyEngineAgent;
import com.example.ragollama.prometheus.ConceptPairSamplerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Конвейер, реализующий механизм "Интеллектуального Хаоса" для
 * Вектора "Дельфи". Его задача — генерировать провокационные
 * вопросы путем поиска аналогий между случайными концептами.
 */
@Component
@RequiredArgsConstructor
public class DelphiProvocationPipeline implements AgentPipeline {

    private final ConceptPairSamplerAgent conceptPairSamplerAgent;
    private final AnalogyEngineAgent analogyEngineAgent;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "delphi-provocation-pipeline";
    }

    /**
     * {@inheritDoc}
     * <p>
     * Определяет два последовательных этапа:
     * <ol>
     *     <li>{@link ConceptPairSamplerAgent} выбирает случайную пару концептов.</li>
     *     <li>{@link AnalogyEngineAgent} получает эту пару и пытается найти
     *     между ними творческую связь, генерируя вопрос "Что если?".</li>
     * </ol>
     *
     * @return Список этапов конвейера.
     */
    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(conceptPairSamplerAgent),
                List.of(analogyEngineAgent)
        );
    }
}
