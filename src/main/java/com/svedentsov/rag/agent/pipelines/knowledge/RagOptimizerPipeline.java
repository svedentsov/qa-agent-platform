package com.svedentsov.rag.agent.pipelines.knowledge;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.optimization.RagOptimizerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class RagOptimizerPipeline implements AgentPipeline {

    private final RagOptimizerAgent ragOptimizerAgent;

    @Override
    public String getName() {
        return "rag-optimizer-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(ragOptimizerAgent)
        );
    }
}
