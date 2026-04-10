package com.svedentsov.qa.agent.pipelines.cicd;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.optimization.ExperimentAnalysisAgent;
import com.svedentsov.qa.optimization.PromptTestManagerAgent;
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
