package com.example.ragollama.agent.pipelines.cicd;

import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.scaffolding.ExecutiveOrchestratorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@AgentMetadata(level = AgentLevel.L5)
@RequiredArgsConstructor
public class AutonomousSdlcPipeline implements AgentPipeline {

    private final ExecutiveOrchestratorAgent executiveOrchestratorAgent;

    @Override
    public String getName() {
        return "autonomous-sdlc-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(executiveOrchestratorAgent)
        );
    }
}
