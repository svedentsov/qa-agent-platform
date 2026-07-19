package com.svedentsov.qa.orchestration.runtime.capability;

import com.svedentsov.qa.agent.pipelines.core.PipelineRegistryService;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.ToolRegistryService;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.spi.AgentRuntimeCapabilityBinding;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Собирает каталог возможностей агентского режима из независимых источников.
 *
 * <p>Сервис оставляет за собой orchestration-ответственность: выбор профиля,
 * проверку доступности, сортировку, поколение каталога и снимок набора
 * инструментов. Описание runtime-действий, системных агентов, пользовательских
 * агентов, навыков и конвейеров вынесено в отдельные factory-классы.</p>
 */
@Service
public class AgentCapabilityCatalogService {

    private final AgentCapabilityAvailabilityResolver availabilityResolver;
    private final AgentRuntimeCoreCapabilityFactory runtimeCoreCapabilityFactory;
    private final AgentRegisteredCapabilityFactory registeredCapabilityFactory;
    private final AgentCustomCapabilityFactory customCapabilityFactory;
    private final AgentPipelineCapabilityFactory pipelineCapabilityFactory;
    private final AgentCapabilityModeFilter modeFilter;
    private final AgentWorkflowProperties workflowProperties;
    private final List<AgentRuntimeCapabilityBinding> runtimeCapabilityBindings;
    private final AtomicLong generation = new AtomicLong();

    @Autowired
    public AgentCapabilityCatalogService(
            AgentRegistryService agentRegistryService,
            PipelineRegistryService pipelineRegistryService,
            List<CapabilityAvailabilityCheck> availabilityChecks,
            AgentWorkflowProperties workflowProperties,
            ToolRegistryService toolRegistryService,
            List<AgentRuntimeCapabilityBinding> runtimeCapabilityBindings
    ) {
        this.availabilityResolver = new AgentCapabilityAvailabilityResolver(availabilityChecks, workflowProperties);
        this.runtimeCoreCapabilityFactory = new AgentRuntimeCoreCapabilityFactory();
        this.registeredCapabilityFactory = new AgentRegisteredCapabilityFactory(agentRegistryService, toolRegistryService);
        this.customCapabilityFactory = new AgentCustomCapabilityFactory();
        this.pipelineCapabilityFactory = new AgentPipelineCapabilityFactory(agentRegistryService, pipelineRegistryService);
        this.modeFilter = new AgentCapabilityModeFilter();
        this.workflowProperties = workflowProperties == null ? new AgentWorkflowProperties() : workflowProperties;
        this.runtimeCapabilityBindings = List.copyOf(
                Objects.requireNonNull(runtimeCapabilityBindings, "runtimeCapabilityBindings")
        );
    }

    public AgentCapabilityCatalogService(
            AgentRegistryService agentRegistryService,
            PipelineRegistryService pipelineRegistryService,
            List<CapabilityAvailabilityCheck> availabilityChecks,
            AgentWorkflowProperties workflowProperties,
            ToolRegistryService toolRegistryService
    ) {
        this(agentRegistryService, pipelineRegistryService, availabilityChecks, workflowProperties,
                toolRegistryService, List.of());
    }

    public AgentCapabilityCatalogService(
            AgentRegistryService agentRegistryService,
            PipelineRegistryService pipelineRegistryService,
            List<CapabilityAvailabilityCheck> availabilityChecks,
            AgentWorkflowProperties workflowProperties
    ) {
        this(agentRegistryService, pipelineRegistryService, availabilityChecks, workflowProperties, null);
    }

    public AgentCapabilityCatalogService(
            AgentRegistryService agentRegistryService,
            PipelineRegistryService pipelineRegistryService,
            List<CapabilityAvailabilityCheck> availabilityChecks
    ) {
        this(agentRegistryService, pipelineRegistryService, availabilityChecks, new AgentWorkflowProperties());
    }

    public AgentCapabilityCatalogService(
            AgentRegistryService agentRegistryService,
            PipelineRegistryService pipelineRegistryService
    ) {
        this(agentRegistryService, pipelineRegistryService, List.of());
    }

    public AgentCapabilityCatalog build(AgentCapabilityCatalogRequest request) {
        AgentCapabilityCatalogRequest effectiveRequest = effectiveRequest(request);
        CapabilityProfile profile = request == null ? CapabilityProfile.AGENT : request.profile();
        List<AgentInvocationDto> agentMentions = request == null ? List.of() : request.agentMentions();

        List<AgentCapability> capabilities = new ArrayList<>();
        capabilities.addAll(runtimeCoreCapabilityFactory.build(profile));
        capabilities.addAll(registeredCapabilityFactory.build(profile));
        capabilities.addAll(customCapabilityFactory.buildCustomAgents(agentMentions, profile));
        capabilities.addAll(customCapabilityFactory.buildSkills(agentMentions, profile));
        capabilities.addAll(pipelineCapabilityFactory.build(profile));
        addNamedRuntimeBindings(capabilities, profile);
        capabilities = new ArrayList<>(modeFilter.apply(capabilities, effectiveRequest == null ? null : effectiveRequest.runtimeMode()));

        long currentGeneration = generation.get();
        List<AgentCapability> checkedCapabilities = capabilities.stream()
                .map(capability -> availabilityResolver.apply(capability, effectiveRequest, currentGeneration))
                .toList();

        List<AgentCapability> visible = checkedCapabilities.stream()
                .filter(AgentCapability::coreVisible)
                .sorted(Comparator.comparing(AgentCapability::name))
                .toList();
        List<AgentCapability> deferrable = checkedCapabilities.stream()
                .filter(AgentCapability::deferrable)
                .sorted(Comparator.comparing(AgentCapability::name))
                .toList();

        return new AgentCapabilityCatalog(
                currentGeneration,
                profile,
                Instant.now(),
                visible,
                deferrable,
                AgentToolsetRuntimeSnapshot.from(
                        currentGeneration,
                        profile,
                        effectiveRequest,
                        visible,
                        deferrable,
                        availabilityResolver.cacheTtlSeconds()
                ),
                effectiveRequest == null ? null : effectiveRequest.runtimeMode()
        );
    }

    private void addNamedRuntimeBindings(
            List<AgentCapability> capabilities,
            CapabilityProfile profile
    ) {
        for (AgentRuntimeCapabilityBinding binding : runtimeCapabilityBindings) {
            if (binding.decisionTypeFallback()) {
                continue;
            }
            AgentCapability capability = binding.definition().capability();
            if (capability.profile() != profile) {
                continue;
            }
            boolean duplicate = capabilities.stream()
                    .anyMatch(existing -> existing.name().equalsIgnoreCase(capability.name()));
            if (duplicate) {
                throw new IllegalStateException(
                        "Duplicate catalog capability from runtime binding: " + capability.name()
                );
            }
            capabilities.add(capability);
        }
    }

    private AgentCapabilityCatalogRequest effectiveRequest(AgentCapabilityCatalogRequest request) {
        if (request == null || workflowProperties.isRuntimeModesEnabled()) {
            return request;
        }
        return new AgentCapabilityCatalogRequest(
                request.profile(),
                request.isolationEnvelope(),
                request.agentMentions(),
                null
        );
    }

    public long invalidate() {
        availabilityResolver.clear();
        return generation.incrementAndGet();
    }

    public long invalidateIntegration(String integration) {
        String normalized = integration == null ? "" : integration.trim().toLowerCase();
        if (normalized.isBlank()) {
            return invalidate();
        }
        availabilityResolver.invalidateIntegration(normalized);
        return generation.incrementAndGet();
    }

    public long generation() {
        return generation.get();
    }
}
