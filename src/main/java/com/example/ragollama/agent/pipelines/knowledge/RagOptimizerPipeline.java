package com.example.ragollama.agent.pipelines.knowledge;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.optimization.RagOptimizerAgent;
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
