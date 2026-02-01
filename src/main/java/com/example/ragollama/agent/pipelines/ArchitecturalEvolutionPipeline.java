package com.example.ragollama.agent.pipelines;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.executive.domain.ArchitecturalHealthGovernorAgent;
import com.example.ragollama.agent.executive.domain.fetchers.DependencyGraphBuilderAgent;
import com.example.ragollama.agent.executive.domain.fetchers.TechDebtScannerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class ArchitecturalEvolutionPipeline implements AgentPipeline {

    private final DependencyGraphBuilderAgent graphBuilder;
    private final TechDebtScannerAgent techDebtScanner;
    private final ArchitecturalHealthGovernorAgent governorAgent;

    @Override
    public String getName() {
        return "architectural-evolution-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(graphBuilder, techDebtScanner),
                List.of(governorAgent)
        );
    }
}
