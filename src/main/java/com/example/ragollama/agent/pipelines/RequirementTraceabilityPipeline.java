package com.example.ragollama.agent.pipelines;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.testanalysis.domain.RequirementTracerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Реализация конвейера для агента "Трассировщик Требований".
 * <p>
 * Конвейер состоит из одного шага, который делегирует всю работу
 * {@link RequirementTracerAgent} для анализа покрытия требований тестами.
 */
@Component
@RequiredArgsConstructor
public class RequirementTraceabilityPipeline implements AgentPipeline {

    private final RequirementTracerAgent tracerAgent;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "requirement-traceability-pipeline";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(List.of(tracerAgent));
    }
}
