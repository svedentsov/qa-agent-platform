package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAuthorizationService;
import com.svedentsov.qa.agent.pipelines.core.PipelineRegistryService;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agent.registry.model.AgentLifecycleStatus;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCheckpoint;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Re-resolves current server policy and authorizes before an approval can be created or consumed. */
@Component
public class AgentRuntimeAuthorizationGuard {

    private final AgentRegistryService agentRegistryService;
    private final WorkflowAuthorizationService authorizationService;
    private final PipelineRegistryService pipelineRegistryService;

    public AgentRuntimeAuthorizationGuard(
            AgentRegistryService agentRegistryService,
            WorkflowAuthorizationService authorizationService
    ) {
        this(agentRegistryService, authorizationService, null);
    }

    @Autowired
    public AgentRuntimeAuthorizationGuard(
            AgentRegistryService agentRegistryService,
            WorkflowAuthorizationService authorizationService,
            PipelineRegistryService pipelineRegistryService
    ) {
        this.agentRegistryService = agentRegistryService;
        this.authorizationService = authorizationService;
        this.pipelineRegistryService = pipelineRegistryService;
    }

    public Optional<String> denyAgent(String agentName, AgentContext context) {
        Optional<AgentDefinition> definition = agentRegistryService.getDefinition(agentName);
        if (definition.isEmpty()) {
            return Optional.of("Agent '" + agentName + "' is absent from the current registry; execution is denied.");
        }
        return authorizationService.denyReason(agentName, definition.get(), context);
    }

    public Optional<String> denyAgent(
            String agentName,
            AgentContext context,
            AgentCapability checkpointCapability
    ) {
        Optional<AgentDefinition> definition = agentRegistryService.getDefinition(agentName);
        if (definition.isEmpty()) {
            return Optional.of("Agent '" + agentName + "' is absent from the current registry; execution is denied.");
        }
        AgentDefinition current = definition.get();
        if (current.lifecycleStatus() != AgentLifecycleStatus.ACTIVE
                || checkpointCapability == null
                || !Objects.equals(checkpointCapability.name(), current.name())
                || checkpointCapability.requiresApproval() != AgentCapabilityCheckpoint.requiresApproval(current)
                || !AgentCapabilityCheckpoint.matchesAgentMetadata(checkpointCapability.metadata(), current)) {
            return Optional.of("Policy, implementation, or contract of agent '" + agentName
                    + "' changed after the approval checkpoint was created.");
        }
        return authorizationService.denyReason(agentName, current, context);
    }

    public Optional<String> denyPipeline(
            String pipelineName,
            AgentContext context,
            AgentCapability checkpointCapability
    ) {
        if (pipelineRegistryService == null) {
            return Optional.of("Current pipeline registry is unavailable.");
        }
        Optional<PipelineRegistryService.PipelineDefinition> current = pipelineRegistryService
                .getAllPipelines()
                .stream()
                .filter(pipeline -> pipeline.name().equals(pipelineName))
                .findFirst();
        if (current.isEmpty()) {
            return Optional.of("Pipeline '" + pipelineName + "' is absent from the current registry.");
        }
        boolean requiresApproval = currentRequiresApproval(current.get());
        if (checkpointCapability == null
                || !Objects.equals(checkpointCapability.name(), pipelineName)
                || checkpointCapability.requiresApproval() != requiresApproval
                || !AgentCapabilityCheckpoint.matchesPipelineMetadata(
                        checkpointCapability.metadata(),
                        current.get(),
                        requiresApproval,
                        agentRegistryService::getDefinition
                )) {
            return Optional.of("Pipeline '" + pipelineName + "' changed after the approval checkpoint was created.");
        }
        List<PipelineRegistryService.PipelineStage> stages = current.get().stages() == null
                ? List.of()
                : current.get().stages();
        for (PipelineRegistryService.PipelineStage stage : stages) {
            List<String> agents = stage == null || stage.agents() == null ? List.of() : stage.agents();
            for (String agentName : agents) {
                Optional<AgentDefinition> definition = agentRegistryService.getDefinition(agentName);
                if (definition.isEmpty()) {
                    return Optional.of("Pipeline agent '" + agentName + "' is absent from the current registry.");
                }
                Optional<String> denied = authorizationService.denyReason(agentName, definition.get(), context);
                if (denied.isPresent()) {
                    return denied;
                }
            }
        }
        return Optional.empty();
    }

    private boolean currentRequiresApproval(PipelineRegistryService.PipelineDefinition pipeline) {
        if (pipeline.requiresApproval()) {
            return true;
        }
        List<PipelineRegistryService.PipelineStage> stages = pipeline.stages() == null
                ? List.of()
                : pipeline.stages();
        return stages.stream()
                .filter(Objects::nonNull)
                .flatMap(stage -> stage.agents() == null
                        ? java.util.stream.Stream.<String>empty()
                        : stage.agents().stream())
                .map(agentRegistryService::getDefinition)
                .anyMatch(definition -> definition.isEmpty()
                        || AgentCapabilityCheckpoint.requiresApproval(definition.get()));
    }
}
