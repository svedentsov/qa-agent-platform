package com.example.ragollama.agent.pipelines;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.optimization.InteractionAnalyzerAgent;
import com.example.ragollama.optimization.PromptRefinementAgent;
import com.example.ragollama.scaffolding.CompilerAgent;
import com.example.ragollama.scaffolding.SelfModificationAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class SelfImprovementPipeline implements AgentPipeline {

    private final InteractionAnalyzerAgent analyzerAgent;
    private final PromptRefinementAgent refinementAgent;
    private final SelfModificationAgent modificationAgent;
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
                List.of(modificationAgent),
                List.of(compilerAgent)
        );
    }
}
