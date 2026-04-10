package com.svedentsov.qa.agent.pipelines.analytics;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.optimization.ChartGeneratorAgent;
import com.svedentsov.qa.optimization.DataSummarizerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class VisualizationPipeline implements AgentPipeline {

    private final DataSummarizerAgent dataSummarizerAgent;
    private final ChartGeneratorAgent chartGeneratorAgent;

    @Override
    public String getName() {
        return "visualization-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(dataSummarizerAgent),
                List.of(chartGeneratorAgent)
        );
    }
}
