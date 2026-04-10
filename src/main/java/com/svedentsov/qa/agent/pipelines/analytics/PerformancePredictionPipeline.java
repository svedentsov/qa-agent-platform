package com.svedentsov.qa.agent.pipelines.analytics;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.git.domain.GitInspectorAgent;
import com.svedentsov.qa.agent.performance.domain.PerformancePredictorAgent;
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
