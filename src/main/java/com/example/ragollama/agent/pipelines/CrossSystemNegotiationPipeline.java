package com.example.ragollama.agent.pipelines;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.scaffolding.CrossSystemNegotiatorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Конвейер-фасад для запуска кросс-системного агента-переговорщика.
 */
@Component
@RequiredArgsConstructor
public class CrossSystemNegotiationPipeline implements AgentPipeline {

    private final CrossSystemNegotiatorAgent negotiatorAgent;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "cross-system-negotiation-pipeline";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(negotiatorAgent)
        );
    }
}
