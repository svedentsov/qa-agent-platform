package com.example.ragollama.agent.pipelines;

import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.scaffolding.ExecutiveOrchestratorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Главный L5-конвейер системы, управляемый "Исполнительным Оркестратором".
 * <p>
 * Является единой точкой входа для выполнения самых высокоуровневых,
 * основанных на бизнес-целях задач.
 */
@Component
@AgentMetadata(level = AgentLevel.L5)
@RequiredArgsConstructor
public class AutonomousSdlcPipeline implements AgentPipeline {

    private final ExecutiveOrchestratorAgent executiveOrchestratorAgent;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "autonomous-sdlc-pipeline";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(executiveOrchestratorAgent)
        );
    }
}
