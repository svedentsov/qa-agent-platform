package com.svedentsov.rag.agent.pipelines.executive;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.strategy.domain.FederatedInsightsAgent;
import com.svedentsov.rag.agent.strategy.domain.StrategicInitiativePlannerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class ExecutiveGovernorPipeline implements AgentPipeline {

    private final FederatedInsightsAgent federatedInsightsAgent;
    private final StrategicInitiativePlannerAgent strategicInitiativePlannerAgent;

    @Override
    public String getName() {
        return "executive-governor-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(federatedInsightsAgent),
                List.of(strategicInitiativePlannerAgent)
        );
    }
}
