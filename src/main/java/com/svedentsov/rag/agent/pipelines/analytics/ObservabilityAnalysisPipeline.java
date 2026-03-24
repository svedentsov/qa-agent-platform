package com.svedentsov.rag.agent.pipelines.analytics;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.analytics.domain.TraceCollectorAgent;
import com.svedentsov.rag.optimization.ObservabilityDirectorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class ObservabilityAnalysisPipeline implements AgentPipeline {

    private final TraceCollectorAgent traceCollectorAgent;
    private final ObservabilityDirectorAgent observabilityDirectorAgent;

    @Override
    public String getName() {
        return "observability-analysis-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(traceCollectorAgent),
                List.of(observabilityDirectorAgent)
        );
    }
}
