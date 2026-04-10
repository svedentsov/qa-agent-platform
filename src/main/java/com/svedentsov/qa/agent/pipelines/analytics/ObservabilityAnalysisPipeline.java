package com.svedentsov.qa.agent.pipelines.analytics;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.analytics.domain.TraceCollectorAgent;
import com.svedentsov.qa.optimization.ObservabilityDirectorAgent;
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
