package com.example.ragollama.agent.pipelines;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.cognitive.HypotheticalScenarioAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Конвейер для L6-агента, симулирующего гипотетические сценарии.
 * <p>
 * Предоставляет именованную точку входа для выполнения "мысленных экспериментов"
 * и прогнозирования будущих состояний системы.
 */
@Component
@RequiredArgsConstructor
public class HypotheticalScenarioPipeline implements AgentPipeline {

    private final HypotheticalScenarioAgent hypotheticalScenarioAgent;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "hypothetical-scenario-pipeline";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(hypotheticalScenarioAgent)
        );
    }
}
