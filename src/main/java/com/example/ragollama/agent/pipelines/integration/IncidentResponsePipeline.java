package com.example.ragollama.agent.pipelines.integration;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.git.domain.GitInspectorAgent;
import com.example.ragollama.agent.incidentresponse.domain.IncidentCommanderAgent;
import com.example.ragollama.agent.incidentresponse.domain.IncidentSummarizerAgent;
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
