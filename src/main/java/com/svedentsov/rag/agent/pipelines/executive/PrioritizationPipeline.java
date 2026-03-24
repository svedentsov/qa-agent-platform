package com.svedentsov.rag.agent.pipelines.executive;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.optimization.PrioritizationAgent;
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
