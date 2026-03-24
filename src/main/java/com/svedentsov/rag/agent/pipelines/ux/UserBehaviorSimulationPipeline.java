package com.svedentsov.rag.agent.pipelines.ux;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.ux.domain.UserBehaviorSimulatorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class UserBehaviorSimulationPipeline implements AgentPipeline {

    private final UserBehaviorSimulatorAgent simulatorAgent;

    @Override
    public String getName() {
        return "user-behavior-simulation-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(List.of(simulatorAgent));
    }
}
