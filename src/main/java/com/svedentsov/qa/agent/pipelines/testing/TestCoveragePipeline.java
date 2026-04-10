package com.svedentsov.qa.agent.pipelines.testing;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.coverage.domain.TestGapAnalyzerAgent;
import com.svedentsov.qa.agent.git.domain.GitInspectorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class TestCoveragePipeline implements AgentPipeline {

    private final GitInspectorAgent gitInspector;
    private final TestGapAnalyzerAgent testGapAnalyzer;

    @Override
    public String getName() {
        return "test-coverage-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(gitInspector),
                List.of(testGapAnalyzer)
        );
    }
}
