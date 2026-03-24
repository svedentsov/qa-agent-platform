package com.svedentsov.rag.agent.pipelines.executive;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.codegeneration.domain.DependencyGraphBuilderAgent;
import com.svedentsov.rag.agent.executive.domain.ArchitecturalHealthGovernorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class ArchitecturalEvolutionPipeline implements AgentPipeline {

    private final DependencyGraphBuilderAgent graphBuilder;
    private final ArchitecturalHealthGovernorAgent governorAgent;

    @Override
    public String getName() {
        return "architectural-evolution-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(graphBuilder),
                List.of(governorAgent)
        );
    }
}
