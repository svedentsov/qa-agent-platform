package com.svedentsov.rag.agent.pipelines.analytics;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.git.domain.GitInspectorAgent;
import com.svedentsov.rag.agent.performance.domain.PerformancePredictorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class PerformancePredictionPipeline implements AgentPipeline {

    private final GitInspectorAgent gitInspector;
    private final PerformancePredictorAgent performancePredictor;

    @Override
    public String getName() {
        return "performance-prediction-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(gitInspector),
                List.of(performancePredictor)
        );
    }
}
