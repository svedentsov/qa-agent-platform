package com.example.ragollama.agent.pipelines.ux;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.openapi.domain.SpecDriftSentinelAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class SpecDriftSentinelPipeline implements AgentPipeline {

    private final SpecDriftSentinelAgent sentinelAgent;

    @Override
    public String getName() {
        return "spec-drift-sentinel-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(List.of(sentinelAgent));
    }
}
