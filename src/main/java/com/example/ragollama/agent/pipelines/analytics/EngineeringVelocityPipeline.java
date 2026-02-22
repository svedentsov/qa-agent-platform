package com.example.ragollama.agent.pipelines.analytics;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.executive.domain.EngineeringVelocityGovernorAgent;
import com.example.ragollama.agent.metrics.domain.CiCdMetricsFetcherAgent;
import com.example.ragollama.agent.git.domain.GitMetricsFetcherAgent;
import com.example.ragollama.agent.jira.domain.JiraMetricsFetcherAgent;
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
