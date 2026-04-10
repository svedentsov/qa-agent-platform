package com.svedentsov.qa.agent.pipelines.integration;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.git.domain.GitInspectorAgent;
import com.svedentsov.qa.agent.incidentresponse.domain.IncidentCommanderAgent;
import com.svedentsov.qa.agent.incidentresponse.domain.IncidentSummarizerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
class IncidentResponsePipeline implements AgentPipeline {
    private final GitInspectorAgent gitInspector;
    private final IncidentSummarizerAgent incidentSummarizer;
    private final IncidentCommanderAgent incidentCommander;

    @Override
    public String getName() {
        return "incident-response-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(gitInspector),
                List.of(incidentSummarizer),
                List.of(incidentCommander)
        );
    }
}
