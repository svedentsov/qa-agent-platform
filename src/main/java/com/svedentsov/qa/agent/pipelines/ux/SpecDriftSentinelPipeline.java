package com.svedentsov.qa.agent.pipelines.ux;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.openapi.domain.SpecDriftSentinelAgent;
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
