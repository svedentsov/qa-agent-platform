package com.example.ragollama.agent.pipelines.testing;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.testanalysis.domain.TestMetricsAnalyzerAgent;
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
