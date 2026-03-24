package com.svedentsov.rag.agent.pipelines.executive;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.architecture.domain.ComponentDependencyExtractorAgent;
import com.svedentsov.rag.agent.git.domain.GitInspectorAgent;
import com.svedentsov.rag.agent.visualization.domain.MermaidDiagramGeneratorAgent;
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
