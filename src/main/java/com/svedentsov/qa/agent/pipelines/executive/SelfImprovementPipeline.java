package com.svedentsov.qa.agent.pipelines.executive;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.optimization.InteractionAnalyzerAgent;
import com.svedentsov.qa.optimization.PromptRefinementAgent;
import com.svedentsov.qa.scaffolding.CompilerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class SelfImprovementPipeline implements AgentPipeline {

    private final InteractionAnalyzerAgent analyzerAgent;
    private final PromptRefinementAgent refinementAgent;
    private final CompilerAgent compilerAgent;

    @Override
    public String getName() {
        return "self-improvement-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(analyzerAgent),
                List.of(refinementAgent),
                List.of(compilerAgent)
        );
    }
}
