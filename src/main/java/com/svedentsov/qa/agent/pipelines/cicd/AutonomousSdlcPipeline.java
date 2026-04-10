package com.svedentsov.qa.agent.pipelines.cicd;

import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.scaffolding.ExecutiveOrchestratorAgent;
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
