package com.svedentsov.qa.agent.pipelines.analytics;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.analytics.domain.RegressionPredictorAgent;
import com.svedentsov.qa.agent.coverage.domain.CoverageAuditorAgent;
import com.svedentsov.qa.agent.git.domain.GitInspectorAgent;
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
