package com.svedentsov.rag.agent.pipelines.analytics;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.optimization.ChartGeneratorAgent;
import com.svedentsov.rag.optimization.DataSummarizerAgent;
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
