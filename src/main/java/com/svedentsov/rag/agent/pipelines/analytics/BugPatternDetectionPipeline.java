package com.svedentsov.rag.agent.pipelines.analytics;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.analytics.domain.BugPatternDetectorAgent;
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
