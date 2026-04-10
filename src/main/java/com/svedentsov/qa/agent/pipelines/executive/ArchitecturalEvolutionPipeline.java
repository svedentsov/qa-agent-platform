package com.svedentsov.qa.agent.pipelines.executive;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.codegeneration.domain.DependencyGraphBuilderAgent;
import com.svedentsov.qa.agent.executive.domain.ArchitecturalHealthGovernorAgent;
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
