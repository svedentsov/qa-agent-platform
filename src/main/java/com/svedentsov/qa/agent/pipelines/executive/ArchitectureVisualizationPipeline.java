package com.svedentsov.qa.agent.pipelines.executive;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.architecture.domain.ComponentDependencyExtractorAgent;
import com.svedentsov.qa.agent.git.domain.GitInspectorAgent;
import com.svedentsov.qa.agent.visualization.domain.MermaidDiagramGeneratorAgent;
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
