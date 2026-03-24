package com.svedentsov.rag.agent.pipelines.executive;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.optimization.InteractionAnalyzerAgent;
import com.svedentsov.rag.optimization.PromptRefinementAgent;
import com.svedentsov.rag.scaffolding.CompilerAgent;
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
