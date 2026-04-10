package com.svedentsov.qa.agent.pipelines.data;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.datageneration.impl.DataSubsetMaskerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class DataSubsetMaskingPipeline implements AgentPipeline {

    private final DataSubsetMaskerAgent maskerAgent;

    @Override
    public String getName() {
        return "data-subset-masking-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(maskerAgent)
        );
    }
}
