package com.svedentsov.rag.agent.pipelines.integration;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.jira.domain.JiraFetcherAgent;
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
