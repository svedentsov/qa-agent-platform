package com.example.ragollama.agent.pipelines;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.prometheus.QualiaSimulationAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Конвейер для L6-агента-симулятора "Призрак".
 * <p>
 * Предоставляет именованную точку входа для выполнения "мысленных экспериментов"
 * и прогнозирования будущих состояний системы.
 */
@Component
@RequiredArgsConstructor
public class QualiaSimulationPipeline implements AgentPipeline {

    private final QualiaSimulationAgent qualiaSimulationAgent;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "qualia-simulation-pipeline";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(qualiaSimulationAgent)
        );
    }
}
