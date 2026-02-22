package com.example.ragollama.agent.pipelines.integration;

import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.scaffolding.*;
import com.example.ragollama.agent.codegeneration.domain.GeneratedCodeAggregatorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@AgentMetadata(level = AgentLevel.L4)
@RequiredArgsConstructor
public class FeatureScaffoldingPipeline implements AgentPipeline {

    private final ApiContractAgent apiContractAgent;
    private final DataModelAgent dataModelAgent;
    private final ServiceLayerAgent serviceLayerAgent;
    private final AutoTestGeneratorAgent autoTestGeneratorAgent;
    private final ComponentScaffoldAgent componentScaffoldAgent;
    private final GeneratedCodeAggregatorAgent generatedCodeAggregatorAgent;
    private final AutonomousDeveloperAgent autonomousDeveloperAgent;
    private final PullRequestReporterAgent pullRequestReporterAgent;
    private final PullRequestCreatorAgent pullRequestCreatorAgent;

    @Override
    public String getName() {
        return "daedalus-scaffolding-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(apiContractAgent, dataModelAgent),
                List.of(serviceLayerAgent, componentScaffoldAgent, autoTestGeneratorAgent),
                List.of(generatedCodeAggregatorAgent),
                List.of(autonomousDeveloperAgent),
                List.of(pullRequestReporterAgent),
                List.of(pullRequestCreatorAgent)
        );
    }
}
