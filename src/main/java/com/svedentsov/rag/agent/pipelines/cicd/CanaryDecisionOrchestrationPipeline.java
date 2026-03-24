package com.svedentsov.rag.agent.pipelines.cicd;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.analytics.domain.CanaryAnalyzerAgent;
import com.svedentsov.rag.agent.analytics.domain.CanaryDecisionOrchestratorAgent;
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
