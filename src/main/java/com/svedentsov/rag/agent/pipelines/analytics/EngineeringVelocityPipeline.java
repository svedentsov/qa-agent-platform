package com.svedentsov.rag.agent.pipelines.analytics;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.executive.domain.EngineeringVelocityGovernorAgent;
import com.svedentsov.rag.agent.git.domain.GitMetricsFetcherAgent;
import com.svedentsov.rag.agent.jira.domain.JiraMetricsFetcherAgent;
import com.svedentsov.rag.agent.metrics.domain.CiCdMetricsFetcherAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class EngineeringVelocityPipeline implements AgentPipeline {

    private final CiCdMetricsFetcherAgent ciCdMetricsFetcherAgent;
    private final GitMetricsFetcherAgent gitMetricsFetcherAgent;
    private final JiraMetricsFetcherAgent jiraMetricsFetcherAgent;
    private final EngineeringVelocityGovernorAgent governorAgent;

    @Override
    public String getName() {
        return "engineering-velocity-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(ciCdMetricsFetcherAgent, gitMetricsFetcherAgent, jiraMetricsFetcherAgent),
                List.of(governorAgent)
        );
    }
}
