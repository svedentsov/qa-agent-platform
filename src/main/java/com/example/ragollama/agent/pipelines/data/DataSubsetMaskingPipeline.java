package com.example.ragollama.agent.pipelines.data;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.datageneration.impl.DataSubsetMaskerAgent;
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
