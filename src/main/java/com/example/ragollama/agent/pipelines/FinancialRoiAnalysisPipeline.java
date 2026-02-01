package com.example.ragollama.agent.pipelines;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.executive.domain.LlmCostAnalysisAgent;
import com.example.ragollama.agent.executive.domain.RoiSynthesizerAgent;
import com.example.ragollama.agent.executive.domain.fetchers.CloudCostFetcherAgent;
import com.example.ragollama.agent.executive.domain.fetchers.JiraMetricsFetcherAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class FinancialRoiAnalysisPipeline implements AgentPipeline {

    private final CloudCostFetcherAgent cloudCostFetcherAgent;
    private final LlmCostAnalysisAgent llmCostAnalysisAgent;
    private final JiraMetricsFetcherAgent jiraMetricsFetcherAgent;
    private final RoiSynthesizerAgent roiSynthesizerAgent;

    @Override
    public String getName() {
        return "financial-roi-analysis-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(
                        cloudCostFetcherAgent,
                        llmCostAnalysisAgent,
                        jiraMetricsFetcherAgent
                ),
                List.of(roiSynthesizerAgent)
        );
    }
}
