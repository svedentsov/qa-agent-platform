package com.svedentsov.rag.agent.pipelines.analytics;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.analytics.domain.CustomerImpactAnalyzerAgent;
import com.svedentsov.rag.agent.git.domain.GitInspectorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class CustomerImpactAnalysisPipeline implements AgentPipeline {

    private final GitInspectorAgent gitInspector;
    private final CustomerImpactAnalyzerAgent impactAnalyzer;

    @Override
    public String getName() {
        return "customer-impact-analysis-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(gitInspector),
                List.of(impactAnalyzer)
        );
    }
}
