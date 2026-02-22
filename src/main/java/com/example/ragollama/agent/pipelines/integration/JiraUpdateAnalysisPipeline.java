package com.example.ragollama.agent.pipelines.integration;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.jira.domain.JiraFetcherAgent;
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
