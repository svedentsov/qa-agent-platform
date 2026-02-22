package com.example.ragollama.agent.pipelines.cicd;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.analytics.domain.CodeQualityImpactEstimatorAgent;
import com.example.ragollama.agent.analytics.domain.ReleaseReadinessAssessorAgent;
import com.example.ragollama.agent.coverage.domain.CoverageAuditorAgent;
import com.example.ragollama.agent.git.domain.GitInspectorAgent;
import com.example.ragollama.agent.testanalysis.domain.FlakinessTrackerAgent;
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
