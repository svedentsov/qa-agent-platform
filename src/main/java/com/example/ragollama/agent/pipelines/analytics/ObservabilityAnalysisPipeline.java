package com.example.ragollama.agent.pipelines.analytics;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.optimization.ObservabilityDirectorAgent;
import com.example.ragollama.agent.analytics.domain.TraceCollectorAgent;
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
