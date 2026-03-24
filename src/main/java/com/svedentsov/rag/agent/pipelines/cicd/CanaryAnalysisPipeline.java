package com.svedentsov.rag.agent.pipelines.cicd;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.analytics.domain.CanaryAnalyzerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class CanaryAnalysisPipeline implements AgentPipeline {

    private final CanaryAnalyzerAgent canaryAnalyzer;

    @Override
    public String getName() {
        return "canary-analysis-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(canaryAnalyzer)
        );
    }
}
