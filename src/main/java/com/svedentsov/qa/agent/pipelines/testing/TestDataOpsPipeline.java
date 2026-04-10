package com.svedentsov.qa.agent.pipelines.testing;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.optimization.TestDataOpsOrchestratorAgent;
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
