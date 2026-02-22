package com.example.ragollama.agent.pipelines.executive;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.architecture.domain.ComponentDependencyExtractorAgent;
import com.example.ragollama.agent.visualization.domain.MermaidDiagramGeneratorAgent;
import com.example.ragollama.agent.git.domain.GitInspectorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class ArchitectureVisualizationPipeline implements AgentPipeline {

    private final GitInspectorAgent gitInspector;
    private final ComponentDependencyExtractorAgent dependencyExtractor;
    private final MermaidDiagramGeneratorAgent diagramGenerator;

    @Override
    public String getName() {
        return "architecture-visualization-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(gitInspector),
                List.of(dependencyExtractor),
                List.of(diagramGenerator)
        );
    }
}
