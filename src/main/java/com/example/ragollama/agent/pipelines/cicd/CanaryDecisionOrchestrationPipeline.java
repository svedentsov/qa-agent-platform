package com.example.ragollama.agent.pipelines.cicd;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.analytics.domain.CanaryAnalyzerAgent;
import com.example.ragollama.agent.analytics.domain.CanaryDecisionOrchestratorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class CanaryDecisionOrchestrationPipeline implements AgentPipeline {

    private final CanaryAnalyzerAgent canaryAnalyzer;
    private final CanaryDecisionOrchestratorAgent orchestratorAgent;

    @Override
    public String getName() {
        return "canary-decision-orchestration-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(canaryAnalyzer),
                List.of(orchestratorAgent)
        );
    }
}
