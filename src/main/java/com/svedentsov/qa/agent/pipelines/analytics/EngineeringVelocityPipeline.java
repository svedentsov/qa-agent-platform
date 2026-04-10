package com.svedentsov.qa.agent.pipelines.analytics;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.executive.domain.EngineeringVelocityGovernorAgent;
import com.svedentsov.qa.agent.git.domain.GitMetricsFetcherAgent;
import com.svedentsov.qa.agent.jira.domain.JiraMetricsFetcherAgent;
import com.svedentsov.qa.agent.metrics.domain.CiCdMetricsFetcherAgent;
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
