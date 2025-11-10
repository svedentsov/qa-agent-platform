package com.example.ragollama.agent.pipelines;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.optimization.PrioritizationAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Конвейер, реализующий полный цикл автоматической приоритизации задач.
 */
@Component
@RequiredArgsConstructor
public class PrioritizationPipeline implements AgentPipeline {

    private final PrioritizationAgent prioritizationAgent;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "prioritization-pipeline";
    }

    /**
     * {@inheritDoc}
     *
     * @return Список, содержащий один этап с одним агентом.
     */
    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(prioritizationAgent)
        );
    }
}
