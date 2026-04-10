package com.svedentsov.qa.agent.pipelines.executive;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.executive.domain.LlmCostAnalysisAgent;
import com.svedentsov.qa.agent.executive.domain.RoiSynthesizerAgent;
import com.svedentsov.qa.agent.finops.domain.CloudCostFetcherAgent;
import com.svedentsov.qa.agent.jira.domain.JiraMetricsFetcherAgent;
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
