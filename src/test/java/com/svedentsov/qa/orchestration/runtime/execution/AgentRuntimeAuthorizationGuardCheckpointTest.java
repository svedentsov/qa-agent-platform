package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAuthorizationService;
import com.svedentsov.qa.agent.pipelines.core.PipelineRegistryService;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.model.AgentContract;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agent.registry.model.AgentLifecycleStatus;
import com.svedentsov.qa.agent.registry.model.AgentPolicy;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCheckpoint;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentRuntimeAuthorizationGuardCheckpointTest {

    @Mock
    private AgentRegistryService agentRegistryService;

    @Mock
    private WorkflowAuthorizationService authorizationService;

    @Mock
    private PipelineRegistryService pipelineRegistryService;

    private AgentRuntimeAuthorizationGuard guard;

    @BeforeEach
    void setUp() {
        guard = new AgentRuntimeAuthorizationGuard(
                agentRegistryService,
                authorizationService,
                pipelineRegistryService
        );
    }

    @Test
    void acceptsOnlyCompleteCurrentAgentCheckpoint() {
        AgentDefinition definition = definition("1.0.0", "MaskingAgent", "2020-12", "string", "HIGH");
        when(agentRegistryService.getDefinition(definition.name())).thenReturn(Optional.of(definition));

        assertThat(guard.denyAgent(definition.name(), new AgentContext(Map.of()), capability(definition)))
                .isEmpty();

        Map<String, Object> incomplete = metadata(definition);
        incomplete.remove(AgentCapabilityCheckpoint.AGENT_FINGERPRINT_KEY);
        assertThat(guard.denyAgent(
                definition.name(),
                new AgentContext(Map.of()),
                capability(definition, incomplete)
        )).hasValueSatisfying(reason -> assertThat(reason).contains("checkpoint"));
    }

    @Test
    void rejectsAnyContractPolicyVersionOrImplementationDrift() {
        AgentDefinition approved = definition("1.0.0", "MaskingAgent", "2020-12", "string", "HIGH");
        AgentCapability checkpoint = capability(approved);

        List<AgentDefinition> changedDefinitions = List.of(
                definition("2.0.0", "MaskingAgent", "2020-12", "string", "HIGH"),
                definition("1.0.0", "MaskingAgentV2", "2020-12", "string", "HIGH"),
                definition("1.0.0", "MaskingAgent", "draft-07", "string", "HIGH"),
                definition("1.0.0", "MaskingAgent", "2020-12", "integer", "HIGH"),
                definition("1.0.0", "MaskingAgent", "2020-12", "string", "CRITICAL")
        );

        for (AgentDefinition current : changedDefinitions) {
            when(agentRegistryService.getDefinition(current.name())).thenReturn(Optional.of(current));
            assertThat(guard.denyAgent(current.name(), new AgentContext(Map.of()), checkpoint))
                    .as("drift must be denied for %s", current)
                    .isPresent();
        }
    }

    @Test
    void pipelineCheckpointBindsEveryStageAgentFingerprint() {
        AgentDefinition approvedAgent = definition("1.0.0", "MaskingAgent", "2020-12", "string", "HIGH");
        PipelineRegistryService.PipelineDefinition pipeline = new PipelineRegistryService.PipelineDefinition(
                "masking-pipeline",
                "Mask data",
                List.of(new PipelineRegistryService.PipelineStage(List.of(approvedAgent.name()), false)),
                false
        );
        Map<String, Object> metadata = new LinkedHashMap<>();
        AgentCapabilityCheckpoint.addPipelineMetadata(
                metadata,
                pipeline,
                true,
                name -> Optional.of(approvedAgent)
        );
        AgentCapability checkpoint = new AgentCapability(
                pipeline.name(),
                AgentCapabilityType.PIPELINE,
                pipeline.description(),
                CapabilityProfile.AGENT,
                false,
                true,
                true,
                CapabilityAvailability.available(),
                metadata,
                List.of("pipeline")
        );

        AgentDefinition currentAgent = definition("2.0.0", "MaskingAgent", "2020-12", "string", "HIGH");
        when(pipelineRegistryService.getAllPipelines()).thenReturn(List.of(pipeline));
        when(agentRegistryService.getDefinition(approvedAgent.name())).thenReturn(Optional.of(currentAgent));

        assertThat(guard.denyPipeline(pipeline.name(), new AgentContext(Map.of()), checkpoint))
                .hasValueSatisfying(reason -> assertThat(reason).contains("changed"));
    }

    private AgentCapability capability(AgentDefinition definition) {
        return capability(definition, metadata(definition));
    }

    private AgentCapability capability(AgentDefinition definition, Map<String, Object> metadata) {
        return new AgentCapability(
                definition.name(),
                AgentCapabilityType.TOOL_AGENT,
                definition.description(),
                CapabilityProfile.AGENT,
                false,
                true,
                AgentCapabilityCheckpoint.requiresApproval(definition),
                CapabilityAvailability.available(),
                metadata,
                List.of("agent")
        );
    }

    private Map<String, Object> metadata(AgentDefinition definition) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        AgentCapabilityCheckpoint.addAgentMetadata(metadata, definition);
        return metadata;
    }

    private AgentDefinition definition(
            String version,
            String implementationClass,
            String schemaVersion,
            String outputType,
            String riskLevel
    ) {
        return new AgentDefinition(
                "data-subset-masker",
                "Mask selected data",
                implementationClass,
                AgentLevel.L2,
                AgentCategory.DATA,
                List.of("data"),
                null,
                version,
                "platform",
                AgentLifecycleStatus.ACTIVE,
                new AgentContract(
                        "data-subset-masker@v1",
                        schemaVersion,
                        Map.of(
                                "type", "object",
                                "required", List.of("tableSchema"),
                                "properties", Map.of("tableSchema", Map.of("type", "string"))
                        ),
                        Map.of("type", "object", "properties", Map.of("result", Map.of("type", outputType)))
                ),
                new AgentPolicy(
                        true,
                        riskLevel,
                        List.of("DATABASE:READ"),
                        List.of("DATABASE:SAMPLE"),
                        List.of("DATABASE:EXPORT"),
                        List.of("postgres")
                ),
                List.of(),
                List.of("AGENT:CALL"),
                true,
                null,
                null,
                null,
                null
        );
    }
}
