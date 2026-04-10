package com.svedentsov.qa.agent.pipelines.analytics;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.analytics.domain.BugPatternDetectorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class BugPatternDetectionPipeline implements AgentPipeline {

    private final BugPatternDetectorAgent bugPatternDetectorAgent;

    @Override
    public String getName() {
        return "bug-pattern-detection-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(bugPatternDetectorAgent)
        );
    }
}
