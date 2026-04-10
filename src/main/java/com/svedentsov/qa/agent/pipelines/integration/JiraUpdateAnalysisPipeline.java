package com.svedentsov.qa.agent.pipelines.integration;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.jira.domain.JiraFetcherAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class JiraUpdateAnalysisPipeline implements AgentPipeline {

    private final JiraFetcherAgent jiraFetcher;

    @Override
    public String getName() {
        return "jira-update-analysis-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(jiraFetcher)
        );
    }
}
