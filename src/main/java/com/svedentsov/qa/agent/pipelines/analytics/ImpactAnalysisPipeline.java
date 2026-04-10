package com.svedentsov.qa.agent.pipelines.analytics;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.analytics.domain.ImpactAnalyzerAgent;
import com.svedentsov.qa.agent.git.domain.GitInspectorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class ImpactAnalysisPipeline implements AgentPipeline {

    private final GitInspectorAgent gitInspector;
    private final ImpactAnalyzerAgent impactAnalyzer;

    @Override
    public String getName() {
        return "impact-analysis-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(gitInspector),
                List.of(impactAnalyzer)
        );
    }
}
