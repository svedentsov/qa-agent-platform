package com.svedentsov.rag.agent.pipelines.analytics;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.analytics.domain.RegressionPredictorAgent;
import com.svedentsov.rag.agent.coverage.domain.CoverageAuditorAgent;
import com.svedentsov.rag.agent.git.domain.GitInspectorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class RegressionPredictionPipeline implements AgentPipeline {

    private final GitInspectorAgent gitInspector;
    private final CoverageAuditorAgent coverageAuditor;
    private final RegressionPredictorAgent regressionPredictor;

    @Override
    public String getName() {
        return "regression-prediction-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(gitInspector),
                List.of(coverageAuditor),
                List.of(regressionPredictor)
        );
    }
}
