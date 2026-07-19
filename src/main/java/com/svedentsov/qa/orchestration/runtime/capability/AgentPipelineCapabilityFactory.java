package com.svedentsov.qa.orchestration.runtime.capability;

import com.svedentsov.qa.agent.pipelines.core.PipelineRegistryService;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Описывает доступные конвейеры как отложенные возможности агентского режима.
 */
final class AgentPipelineCapabilityFactory {

    private final AgentRegistryService agentRegistryService;
    private final PipelineRegistryService pipelineRegistryService;

    AgentPipelineCapabilityFactory(
            AgentRegistryService agentRegistryService,
            PipelineRegistryService pipelineRegistryService
    ) {
        this.agentRegistryService = agentRegistryService;
        this.pipelineRegistryService = pipelineRegistryService;
    }

    List<AgentCapability> build(CapabilityProfile profile) {
        return pipelineRegistryService.getAllPipelines().stream()
                .map(pipeline -> {
                    Map<String, Object> metadata = new LinkedHashMap<>();
                    metadata.put("stageCount", pipeline.stages() == null ? 0 : pipeline.stages().size());
                    boolean requiresApproval = pipelineRequiresApproval(pipeline);
                    AgentCapabilityCheckpoint.addPipelineMetadata(
                            metadata,
                            pipeline,
                            requiresApproval,
                            agentRegistryService::getDefinition
                    );
                    return new AgentCapability(
                            pipeline.name(),
                            AgentCapabilityType.PIPELINE,
                            pipeline.description(),
                            profile,
                            false,
                            true,
                            requiresApproval,
                            CapabilityAvailability.available(),
                            metadata,
                            List.of("pipeline")
                    );
                })
                .toList();
    }

    private boolean pipelineRequiresApproval(PipelineRegistryService.PipelineDefinition pipeline) {
        if (pipeline == null || pipeline.stages() == null || pipeline.stages().isEmpty()) {
            return true;
        }
        if (pipeline.requiresApproval()) {
            return true;
        }
        return pipeline.stages().stream()
                .flatMap(stage -> stage.agents() == null ? java.util.stream.Stream.<String>empty() : stage.agents().stream())
                .map(agentRegistryService::getDefinition)
                .anyMatch(definition -> definition.isEmpty() || AgentCapabilityApprovalPolicy.requiresApproval(definition.get()));
    }
}
