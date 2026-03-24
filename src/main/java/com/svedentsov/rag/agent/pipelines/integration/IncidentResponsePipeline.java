package com.svedentsov.rag.agent.pipelines.integration;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.git.domain.GitInspectorAgent;
import com.svedentsov.rag.agent.incidentresponse.domain.IncidentCommanderAgent;
import com.svedentsov.rag.agent.incidentresponse.domain.IncidentSummarizerAgent;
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
