package com.example.ragollama.agent.pipelines.data;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.datageneration.impl.DifferentiallyPrivateDataAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class DpSyntheticDataPipeline implements AgentPipeline {

    private final DifferentiallyPrivateDataAgent dpAgent;

    @Override
    public String getName() {
        return "dp-synthetic-data-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(dpAgent)
        );
    }
}
