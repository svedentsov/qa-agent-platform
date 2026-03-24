package com.svedentsov.rag.agent.pipelines.cicd;

import com.svedentsov.rag.agent.AgentLevel;
import com.svedentsov.rag.agent.AgentMetadata;
import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.scaffolding.ExecutiveOrchestratorAgent;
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
