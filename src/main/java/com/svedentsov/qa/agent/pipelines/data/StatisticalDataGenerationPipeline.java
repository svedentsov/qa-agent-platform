package com.svedentsov.qa.agent.pipelines.data;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.datageneration.impl.DataGeneratorAgent;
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
