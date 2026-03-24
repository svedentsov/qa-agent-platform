package com.svedentsov.rag.agent.pipelines.executive;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.executive.domain.LlmCostAnalysisAgent;
import com.svedentsov.rag.agent.executive.domain.RoiSynthesizerAgent;
import com.svedentsov.rag.agent.finops.domain.CloudCostFetcherAgent;
import com.svedentsov.rag.agent.jira.domain.JiraMetricsFetcherAgent;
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
