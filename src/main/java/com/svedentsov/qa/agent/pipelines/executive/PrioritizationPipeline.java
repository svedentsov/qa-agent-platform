package com.svedentsov.qa.agent.pipelines.executive;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.optimization.PrioritizationAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class PrioritizationPipeline implements AgentPipeline {

    private final PrioritizationAgent prioritizationAgent;

    @Override
    public String getName() {
        return "prioritization-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(prioritizationAgent)
        );
    }
}
