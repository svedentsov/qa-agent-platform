package com.svedentsov.rag.agent.pipelines.cicd;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.infrastructure.domain.ResourceAllocatorAgent;
import com.svedentsov.rag.optimization.MetricsFetcherAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class ResourceAllocationPipeline implements AgentPipeline {

    private final MetricsFetcherAgent metricsFetcherAgent;
    private final ResourceAllocatorAgent resourceAllocatorAgent;

    @Override
    public String getName() {
        return "resource-allocation-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(metricsFetcherAgent),
                List.of(resourceAllocatorAgent)
        );
    }
}
