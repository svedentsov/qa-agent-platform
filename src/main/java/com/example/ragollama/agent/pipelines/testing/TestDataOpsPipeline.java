package com.example.ragollama.agent.pipelines.testing;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.optimization.TestDataOpsOrchestratorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class TestDataOpsPipeline implements AgentPipeline {

    private final TestDataOpsOrchestratorAgent orchestratorAgent;

    @Override
    public String getName() {
        return "test-data-ops-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(orchestratorAgent)
        );
    }
}
