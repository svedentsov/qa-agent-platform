package com.example.ragollama.agent.pipelines.data;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.datageneration.impl.DataGeneratorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class StatisticalDataGenerationPipeline implements AgentPipeline {

    private final DataGeneratorAgent dataGenerator;

    @Override
    public String getName() {
        return "statistical-data-generation-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(dataGenerator)
        );
    }
}
