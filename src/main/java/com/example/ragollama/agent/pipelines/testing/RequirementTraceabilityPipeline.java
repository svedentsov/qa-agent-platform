package com.example.ragollama.agent.pipelines.testing;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.tms.application.service.agents.TmsRequirementTracerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class RequirementTraceabilityPipeline implements AgentPipeline {

    private final TmsRequirementTracerAgent tracerAgent;

    @Override
    public String getName() {
        return "requirement-traceability-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(List.of(tracerAgent));
    }
}
