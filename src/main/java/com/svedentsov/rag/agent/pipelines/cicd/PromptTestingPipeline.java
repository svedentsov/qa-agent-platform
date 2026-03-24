package com.svedentsov.rag.agent.pipelines.cicd;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.optimization.ExperimentAnalysisAgent;
import com.svedentsov.rag.optimization.PromptTestManagerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class PromptTestingPipeline implements AgentPipeline {

    private final PromptTestManagerAgent testManagerAgent;
    private final ExperimentAnalysisAgent analysisAgent;

    @Override
    public String getName() {
        return "prompt-testing-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(testManagerAgent),
                List.of(analysisAgent)
        );
    }
}
