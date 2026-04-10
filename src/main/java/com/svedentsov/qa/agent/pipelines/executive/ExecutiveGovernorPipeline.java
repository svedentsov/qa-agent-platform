package com.svedentsov.qa.agent.pipelines.executive;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.strategy.domain.FederatedInsightsAgent;
import com.svedentsov.qa.agent.strategy.domain.StrategicInitiativePlannerAgent;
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
