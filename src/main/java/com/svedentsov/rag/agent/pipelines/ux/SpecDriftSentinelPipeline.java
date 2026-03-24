package com.svedentsov.rag.agent.pipelines.ux;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.openapi.domain.SpecDriftSentinelAgent;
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
