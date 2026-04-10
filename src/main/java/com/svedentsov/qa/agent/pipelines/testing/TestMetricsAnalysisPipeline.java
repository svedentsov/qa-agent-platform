package com.svedentsov.qa.agent.pipelines.testing;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.testanalysis.domain.TestMetricsAnalyzerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class TestMetricsAnalysisPipeline implements AgentPipeline {

    private final TestMetricsAnalyzerAgent testMetricsAnalyzer;

    @Override
    public String getName() {
        return "test-metrics-analysis-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(testMetricsAnalyzer)
        );
    }
}
