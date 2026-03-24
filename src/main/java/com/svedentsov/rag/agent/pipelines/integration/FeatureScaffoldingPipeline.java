package com.svedentsov.rag.agent.pipelines.integration;

import com.svedentsov.rag.agent.AgentLevel;
import com.svedentsov.rag.agent.AgentMetadata;
import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.codegeneration.domain.GeneratedCodeAggregatorAgent;
import com.svedentsov.rag.scaffolding.*;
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
