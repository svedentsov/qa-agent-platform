package com.example.ragollama.agent.pipelines.analytics;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.analytics.domain.DefectTrendMinerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class DefectTrendAnalysisPipeline implements AgentPipeline {

    private final DefectTrendMinerAgent trendMiner;

    @Override
    public String getName() {
        return "defect-trend-analysis-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(trendMiner)
        );
    }
}
