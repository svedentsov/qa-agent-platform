package com.svedentsov.rag.agent.pipelines.analytics;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.git.domain.GitInspectorAgent;
import com.svedentsov.rag.agent.testanalysis.domain.RootCauseAnalyzerAgent;
import com.svedentsov.rag.agent.testanalysis.domain.TestFlakyDetectorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class RootCauseAnalysisPipeline implements AgentPipeline {

    private final TestFlakyDetectorAgent flakyDetector;
    private final GitInspectorAgent gitInspector;
    private final RootCauseAnalyzerAgent rcaAgent;

    @Override
    public String getName() {
        return "root-cause-analysis-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(flakyDetector, gitInspector),
                List.of(rcaAgent)
        );
    }
}
