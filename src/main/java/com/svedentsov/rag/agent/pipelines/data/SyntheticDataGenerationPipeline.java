package com.svedentsov.rag.agent.pipelines.data;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.datageneration.impl.SyntheticDataBuilderAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class SyntheticDataGenerationPipeline implements AgentPipeline {

    private final SyntheticDataBuilderAgent dataBuilder;

    @Override
    public String getName() {
        return "synthetic-data-generation-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(dataBuilder)
        );
    }
}
