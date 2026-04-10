package com.svedentsov.qa.agent.pipelines.cicd;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.analytics.domain.CodeQualityImpactEstimatorAgent;
import com.svedentsov.qa.agent.analytics.domain.ReleaseReadinessAssessorAgent;
import com.svedentsov.qa.agent.coverage.domain.CoverageAuditorAgent;
import com.svedentsov.qa.agent.git.domain.GitInspectorAgent;
import com.svedentsov.qa.agent.testanalysis.domain.FlakinessTrackerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class ReleaseReadinessPipeline implements AgentPipeline {

    private final GitInspectorAgent gitInspector;
    private final CoverageAuditorAgent coverageAuditor;
    private final CodeQualityImpactEstimatorAgent qualityEstimator;
    private final FlakinessTrackerAgent flakinessTracker;
    private final ReleaseReadinessAssessorAgent assessorAgent;

    @Override
    public String getName() {
        return "release-readiness-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(gitInspector),
                List.of(
                        coverageAuditor,
                        qualityEstimator,
                        flakinessTracker
                ),
                List.of(assessorAgent)
        );
    }
}
