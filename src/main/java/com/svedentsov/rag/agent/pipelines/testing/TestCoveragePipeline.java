package com.svedentsov.rag.agent.pipelines.testing;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.coverage.domain.TestGapAnalyzerAgent;
import com.svedentsov.rag.agent.git.domain.GitInspectorAgent;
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
