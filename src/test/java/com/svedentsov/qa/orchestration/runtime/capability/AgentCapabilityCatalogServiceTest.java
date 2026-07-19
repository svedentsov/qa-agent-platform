package com.svedentsov.qa.orchestration.runtime.capability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.datageneration.domain.DataSubsetService;
import com.svedentsov.qa.agent.datageneration.impl.DataSubsetMaskerAgent;
import com.svedentsov.qa.agent.jira.domain.JiraTicketCreatorAgent;
import com.svedentsov.qa.agent.pipelines.core.PipelineRegistryService;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.ToolRegistryService;
import com.svedentsov.qa.agent.registry.model.AgentContract;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agent.registry.model.AgentPolicy;
import com.svedentsov.qa.optimization.CurationActionAgent;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.SkillInvocationDto;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.spi.AgentRuntimeCapabilityDefinition;
import com.svedentsov.qa.orchestration.runtime.capability.spi.AgentRuntimeCapabilityPolicyDecision;
import com.svedentsov.qa.orchestration.runtime.capability.spi.TypedAgentRuntimeCapability;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeRegistry;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.prompts.PromptService;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentCapabilityCatalogServiceTest {

    @Test
    void discoversNamedTypedBindingWithoutChangingCatalogKernel() {
        AgentRegistryService agentRegistryService = mock(AgentRegistryService.class);
        PipelineRegistryService pipelineRegistryService = mock(PipelineRegistryService.class);
        when(agentRegistryService.getAllAgents()).thenReturn(List.of());
        when(pipelineRegistryService.getAllPipelines()).thenReturn(List.of());
        AgentCapability descriptor = new AgentCapability(
                "qa-risk-score",
                AgentCapabilityType.TOOL_AGENT,
                "Deterministic QA risk score",
                CapabilityProfile.AGENT,
                true,
                false,
                false,
                CapabilityAvailability.available(),
                Map.of("contract", Map.of("inputSchema", Map.of("type", "object"))),
                List.of("qa", "risk")
        );
        AgentRuntimeCapabilityDefinition definition = new AgentRuntimeCapabilityDefinition(
                descriptor,
                Set.of(AgentRuntimeDecisionType.CALL_AGENT),
                null
        );
        TypedAgentRuntimeCapability<String, String> binding = new TypedAgentRuntimeCapability<>(
                definition,
                context -> "input",
                (input, context) -> AgentRuntimeCapabilityPolicyDecision.allow(),
                (input, context) -> Mono.just("LOW"),
                (output, context) -> new AgentRuntimeObservation(
                        definition.name(), AgentRuntimeObservation.Status.SUCCESS, output, Map.of("risk", output)
                )
        );
        AgentCapabilityCatalogService service = new AgentCapabilityCatalogService(
                agentRegistryService,
                pipelineRegistryService,
                List.of(),
                new AgentWorkflowProperties(),
                null,
                List.of(binding)
        );

        AgentCapabilityCatalog catalog = service.build(new AgentCapabilityCatalogRequest(
                CapabilityProfile.AGENT,
                null
        ));

        assertThat(catalog.allCapabilityNames()).contains("qa-risk-score");
    }

    @Test
    void buildsVisibleCoreAndDeferrableCapabilities() {
        AgentRegistryService agentRegistryService = mock(AgentRegistryService.class);
        PipelineRegistryService pipelineRegistryService = mock(PipelineRegistryService.class);
        AgentDefinition l2Tool = new AgentDefinition("bug-report-summarizer", "Summarize bug", "BugAgent", AgentLevel.L2);
        AgentDefinition l4Orchestrator = new AgentDefinition("root-cause-analyzer", "Find RCA", "RcaAgent", AgentLevel.L4);
        AgentDefinition approvalAgent = approvalAgent();
        PipelineRegistryService.PipelineDefinition pipeline = new PipelineRegistryService.PipelineDefinition(
                "release-readiness-pipeline",
                "Release readiness",
                List.of(new PipelineRegistryService.PipelineStage(List.of("test-quality-gate"), false))
        );
        PipelineRegistryService.PipelineDefinition safePipeline = new PipelineRegistryService.PipelineDefinition(
                "root-cause-pipeline",
                "Root cause workflow",
                List.of(new PipelineRegistryService.PipelineStage(List.of("root-cause-analyzer"), false))
        );

        when(agentRegistryService.getAllAgents()).thenReturn(List.of(l2Tool, l4Orchestrator, approvalAgent));
        when(agentRegistryService.getDefinition("test-quality-gate")).thenReturn(java.util.Optional.empty());
        when(agentRegistryService.getDefinition("root-cause-analyzer")).thenReturn(java.util.Optional.of(l4Orchestrator));
        when(pipelineRegistryService.getAllPipelines()).thenReturn(List.of(pipeline, safePipeline));

        AgentCapabilityCatalogService service = new AgentCapabilityCatalogService(agentRegistryService, pipelineRegistryService);

        AgentCapabilityCatalog catalog = service.build(new AgentCapabilityCatalogRequest(CapabilityProfile.AGENT, null));

        assertThat(catalog.generation()).isZero();
        assertThat(catalog.visible())
                .extracting(AgentCapability::name)
                .contains(
                        "FINAL_ANSWER",
                        "ASK_CLARIFICATION",
                        "CAPABILITY_SEARCH",
                        "CAPABILITY_DESCRIBE",
                        "SESSION_SEARCH",
                        "SKILL_VIEW",
                        "MEMORY_PROPOSE",
                        "SKILL_UPDATE_PROPOSE",
                        "CALL_RAG",
                        "root-cause-analyzer"
                )
                .doesNotContain("bug-report-summarizer", "jira-bug-creator", "release-readiness-pipeline");
        assertThat(catalog.deferrable())
                .extracting(AgentCapability::name)
                .contains("bug-report-summarizer", "jira-bug-creator", "release-readiness-pipeline", "root-cause-pipeline");
        AgentCapability releasePipeline = capability(catalog, "release-readiness-pipeline");
        AgentCapability rootCausePipeline = capability(catalog, "root-cause-pipeline");
        assertThat(releasePipeline.requiresApproval()).isTrue();
        assertThat(rootCausePipeline.requiresApproval()).isFalse();
    }

    @Test
    void addsExplicitCustomAgentWithoutPromptMetadata() {
        AgentRegistryService agentRegistryService = mock(AgentRegistryService.class);
        PipelineRegistryService pipelineRegistryService = mock(PipelineRegistryService.class);
        when(agentRegistryService.getAllAgents()).thenReturn(List.of());
        when(pipelineRegistryService.getAllPipelines()).thenReturn(List.of());
        SkillInvocationDto inlineSkill = new SkillInvocationDto(
                "skill-inline",
                "Boundary reviewer",
                "Use for boundary analysis",
                "SECRET SKILL MD",
                "https://secret.example/skill",
                "v1"
        );
        AgentInvocationDto customAgent = new AgentInvocationDto(
                "custom-qa",
                "QA Reviewer",
                "Review generated tests",
                "SECRET CUSTOM PROMPT",
                "qa-model",
                List.of(inlineSkill),
                List.of("skill-1"),
                true
        );
        AgentCapabilityCatalogService service = new AgentCapabilityCatalogService(agentRegistryService, pipelineRegistryService);

        AgentCapabilityCatalog catalog = service.build(new AgentCapabilityCatalogRequest(CapabilityProfile.AGENT, null, List.of(customAgent)));

        AgentCapability capability = capability(catalog, "custom-qa");
        assertThat(capability.type()).isEqualTo(AgentCapabilityType.CUSTOM_AGENT);
        assertThat(catalog.visible()).extracting(AgentCapability::name).contains("custom-qa");
        assertThat(catalog.deferrable()).extracting(AgentCapability::name).contains("skill:skill-inline", "skill:skill-1");
        assertThat(capability.metadata()).containsEntry("id", "custom-qa");
        assertThat(capability.metadata()).containsEntry("skillIdCount", 1);
        assertThat(capability.metadata().toString()).doesNotContain("SECRET CUSTOM PROMPT");
        AgentCapability inlineSkillCapability = capability(catalog, "skill:skill-inline");
        AgentCapability skillReferenceCapability = capability(catalog, "skill:skill-1");
        assertThat(inlineSkillCapability.type()).isEqualTo(AgentCapabilityType.SKILL);
        assertThat(inlineSkillCapability.metadata())
                .containsEntry("id", "skill-inline")
                .containsEntry("ownerAgent", "custom-qa")
                .containsEntry("fileCount", 0);
        assertThat(inlineSkillCapability.metadata().toString())
                .doesNotContain("SECRET SKILL MD")
                .doesNotContain("https://secret.example/skill");
        assertThat(skillReferenceCapability.metadata())
                .containsEntry("id", "skill-1")
                .containsEntry("resolved", false);
    }

    @Test
    void invalidationIncrementsCatalogGeneration() {
        AgentRegistryService agentRegistryService = mock(AgentRegistryService.class);
        PipelineRegistryService pipelineRegistryService = mock(PipelineRegistryService.class);
        when(agentRegistryService.getAllAgents()).thenReturn(List.of());
        when(pipelineRegistryService.getAllPipelines()).thenReturn(List.of());
        AgentCapabilityCatalogService service = new AgentCapabilityCatalogService(agentRegistryService, pipelineRegistryService);

        assertThat(service.build(new AgentCapabilityCatalogRequest(CapabilityProfile.AGENT, null)).generation()).isZero();

        long generation = service.invalidate();

        assertThat(generation).isEqualTo(1);
        assertThat(service.build(new AgentCapabilityCatalogRequest(CapabilityProfile.AGENT, null)).generation()).isEqualTo(1);
    }

    @Test
    @SuppressWarnings("unchecked")
    void publishesCompleteRegistryCheckpointForToolAgents() {
        AgentRegistryService agentRegistryService = mock(AgentRegistryService.class);
        PipelineRegistryService pipelineRegistryService = mock(PipelineRegistryService.class);
        ToolRegistryService toolRegistryService = mock(ToolRegistryService.class);
        AgentDefinition l2Tool = new AgentDefinition("bug-report-summarizer", "Summarize bug", "BugAgent", AgentLevel.L2);
        Map<String, Object> contract = Map.of("requiredFields", List.of("bugText"));
        Map<String, Object> policy = Map.of("riskLevel", "LOW", "requiresApproval", false);

        when(agentRegistryService.getAllAgents()).thenReturn(List.of(l2Tool));
        when(pipelineRegistryService.getAllPipelines()).thenReturn(List.of());
        when(toolRegistryService.getToolDescriptors()).thenReturn(List.of(Map.of(
                "name", "bug-report-summarizer",
                "contract", contract,
                "policy", policy
        )));
        AgentCapabilityCatalogService service = new AgentCapabilityCatalogService(
                agentRegistryService,
                pipelineRegistryService,
                List.of(),
                new AgentWorkflowProperties(),
                toolRegistryService
        );

        AgentCapabilityCatalog catalog = service.build(new AgentCapabilityCatalogRequest(CapabilityProfile.AGENT, null));

        AgentCapability capability = capability(catalog, "bug-report-summarizer");
        assertThat(capability.type()).isEqualTo(AgentCapabilityType.TOOL_AGENT);
        assertThat(capability.metadata())
                .containsEntry("toolRegistrySource", true)
                .containsEntry("checkpointSchemaVersion", AgentCapabilityCheckpoint.SCHEMA_VERSION)
                .containsKeys(
                        "version",
                        "implementationClass",
                        "contract",
                        "policy",
                        AgentCapabilityCheckpoint.AGENT_CHECKPOINT_KEY,
                        AgentCapabilityCheckpoint.AGENT_FINGERPRINT_KEY
                );
        assertThat((Map<String, Object>) capability.metadata().get("contract"))
                .containsKeys("contractId", "schemaVersion", "inputSchema", "outputSchema");
        assertThat((Map<String, Object>) capability.metadata().get("policy"))
                .containsEntry("riskLevel", "LOW")
                .containsKeys("permissions", "readScopes", "writeScopes", "externalIntegrations");
    }

    @Test
    @SuppressWarnings("unchecked")
    void freezesNestedCapabilityMetadataAtCatalogBoundary() {
        AgentRegistryService agentRegistryService = mock(AgentRegistryService.class);
        PipelineRegistryService pipelineRegistryService = mock(PipelineRegistryService.class);
        ToolRegistryService toolRegistryService = mock(ToolRegistryService.class);
        Map<String, Object> inputSchema = new java.util.LinkedHashMap<>();
        inputSchema.put("type", "object");
        inputSchema.put("required", new java.util.ArrayList<>(List.of("bugText")));
        AgentDefinition defaults = new AgentDefinition(
                "bug-report-summarizer",
                "Summarize bug",
                "BugAgent",
                AgentLevel.L2
        );
        AgentDefinition l2Tool = new AgentDefinition(
                defaults.name(),
                defaults.description(),
                defaults.implementationClass(),
                defaults.level(),
                defaults.category(),
                defaults.tags(),
                defaults.promptTemplateName(),
                defaults.version(),
                defaults.owner(),
                defaults.lifecycleStatus(),
                new AgentContract(
                        "bug-report-summarizer@v1",
                        "https://json-schema.org/draft/2020-12/schema",
                        inputSchema,
                        Map.of("type", "object")
                ),
                defaults.policy(),
                defaults.tools(),
                defaults.permissions(),
                defaults.requiresApproval(),
                defaults.runtime(),
                defaults.lastRunAt(),
                defaults.createdAt(),
                defaults.updatedAt()
        );
        Map<String, Object> descriptorContract = new java.util.LinkedHashMap<>();
        descriptorContract.put("requiredFields", new java.util.ArrayList<>(List.of("descriptorHint")));

        when(agentRegistryService.getAllAgents()).thenReturn(List.of(l2Tool));
        when(pipelineRegistryService.getAllPipelines()).thenReturn(List.of());
        when(toolRegistryService.getToolDescriptors()).thenReturn(List.of(Map.of(
                "name", "bug-report-summarizer",
                "contract", descriptorContract
        )));
        AgentCapabilityCatalogService service = new AgentCapabilityCatalogService(
                agentRegistryService,
                pipelineRegistryService,
                List.of(),
                new AgentWorkflowProperties(),
                toolRegistryService
        );

        AgentCapability capability = capability(
                service.build(new AgentCapabilityCatalogRequest(CapabilityProfile.AGENT, null)),
                "bug-report-summarizer"
        );

        ((List<String>) inputSchema.get("required")).add("mutatedAfterBuild");
        ((List<String>) descriptorContract.get("requiredFields")).add("mutatedDescriptorHint");
        Map<String, Object> frozenContract = (Map<String, Object>) capability.metadata().get("contract");
        assertThat((List<String>) frozenContract.get("requiredFields"))
                .containsExactly("bugText")
                .doesNotContain("mutatedAfterBuild", "descriptorHint", "mutatedDescriptorHint");
        assertThatThrownBy(() -> frozenContract.put("newField", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void honorsAgentsMdApprovalPolicyInRuntimeCatalog() {
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        AgentRegistryService agentRegistryService = new AgentRegistryService();
        agentRegistryService.register(new CurationActionAgent(mock(JiraTicketCreatorAgent.class), objectMapper));
        agentRegistryService.register(new DataSubsetMaskerAgent(
                mock(LlmClient.class),
                mock(PromptService.class),
                mock(DataSubsetService.class)
        ));
        PipelineRegistryService pipelineRegistryService = mock(PipelineRegistryService.class);
        when(pipelineRegistryService.getAllPipelines()).thenReturn(List.of());
        ToolRegistryService toolRegistryService = new ToolRegistryService(agentRegistryService, objectMapper);
        AgentCapabilityCatalogService service = new AgentCapabilityCatalogService(
                agentRegistryService,
                pipelineRegistryService,
                List.of(),
                new AgentWorkflowProperties(),
                toolRegistryService
        );

        AgentCapabilityCatalog catalog = service.build(new AgentCapabilityCatalogRequest(CapabilityProfile.AGENT, null));

        AgentCapability curationAction = capability(catalog, "curation-action");
        AgentCapability dataSubsetMasker = capability(catalog, "data-subset-masker");
        assertThat(curationAction.requiresApproval()).isTrue();
        assertThat(curationAction.coreVisible()).isFalse();
        assertThat(curationAction.deferrable()).isTrue();
        assertThat(curationAction.metadata())
                .containsEntry("level", AgentLevel.L2.name())
                .containsEntry("riskLevel", "HIGH");
        assertThat(policy(curationAction))
                .containsEntry("requiresApproval", true)
                .containsEntry("riskLevel", "HIGH");

        assertThat(dataSubsetMasker.requiresApproval()).isTrue();
        assertThat(dataSubsetMasker.coreVisible()).isFalse();
        assertThat(dataSubsetMasker.deferrable()).isTrue();
        assertThat(dataSubsetMasker.metadata())
                .containsEntry("level", AgentLevel.L2.name())
                .containsEntry("riskLevel", "HIGH");
        assertThat(policy(dataSubsetMasker))
                .containsEntry("requiresApproval", true)
                .containsEntry("riskLevel", "HIGH");
        @SuppressWarnings("unchecked")
        Map<String, Object> maskingContract = (Map<String, Object>) dataSubsetMasker.metadata().get("contract");
        @SuppressWarnings("unchecked")
        List<String> maskingRequiredFields = (List<String>) maskingContract.get("requiredFields");
        assertThat(maskingRequiredFields)
                .containsExactly("tableSchema", "goal");
        AgentCapabilityInputSchema maskingInput = AgentCapabilityInputSchema.from(dataSubsetMasker);
        assertThat(maskingInput.requiredFields()).containsExactly("tableSchema", "goal");
        @SuppressWarnings("unchecked")
        Map<String, Object> maskingProperties = (Map<String, Object>) maskingInput.schema().get("properties");
        assertThat(maskingProperties)
                .containsKeys("tableSchema", "goal", "limit", "dryRun");
    }

    @Test
    void appliesAvailabilityChecksWithIsolationAndCapabilityContext() {
        AgentRegistryService agentRegistryService = mock(AgentRegistryService.class);
        PipelineRegistryService pipelineRegistryService = mock(PipelineRegistryService.class);
        AgentDefinition approvalAgent = approvalAgent();
        AgentRuntimeIsolationEnvelope envelope = new AgentRuntimeIsolationEnvelope(
                UUID.randomUUID(),
                "qa-user",
                "user-1",
                List.of("QA"),
                List.of("jira:read"),
                "tenant-a",
                "project-a",
                List.of("tenant-a"),
                List.of("project-a"),
                InteractionMode.AGENT,
                CapabilityProfile.AGENT,
                "test"
        );
        AtomicReference<CapabilityAvailabilityRequest> capturedRequest = new AtomicReference<>();
        CapabilityAvailabilityCheck availabilityCheck = request -> {
            if ("jira-bug-creator".equals(request.capabilityName())) {
                capturedRequest.set(request);
                return CapabilityAvailability.requiresConfiguration("jira", "missing token");
            }
            return CapabilityAvailability.available();
        };

        when(agentRegistryService.getAllAgents()).thenReturn(List.of(approvalAgent));
        when(pipelineRegistryService.getAllPipelines()).thenReturn(List.of());
        AgentCapabilityCatalogService service = new AgentCapabilityCatalogService(
                agentRegistryService,
                pipelineRegistryService,
                List.of(availabilityCheck)
        );

        AgentCapabilityCatalog catalog = service.build(new AgentCapabilityCatalogRequest(CapabilityProfile.AGENT, envelope));

        AgentCapability capability = capability(catalog, "jira-bug-creator");
        assertThat(capability.availability().status()).isEqualTo(CapabilityAvailabilityStatus.REQUIRES_CONFIGURATION);
        assertThat(capability.availability().requiredIntegration()).isEqualTo("jira");
        assertThat(capturedRequest.get().capabilityProfile()).isEqualTo(CapabilityProfile.AGENT);
        assertThat(capturedRequest.get().isolationEnvelope()).isEqualTo(envelope);
        assertThat(capturedRequest.get().context())
                .containsEntry("type", AgentCapabilityType.SYSTEM_AGENT.name())
                .containsEntry("requiresApproval", true)
                .containsEntry("riskLevel", "HIGH");
    }

    @Test
    void cachesAvailabilityChecksUntilCatalogInvalidation() {
        AgentRegistryService agentRegistryService = mock(AgentRegistryService.class);
        PipelineRegistryService pipelineRegistryService = mock(PipelineRegistryService.class);
        AgentDefinition agent = new AgentDefinition("root-cause-analyzer", "Find RCA", "RcaAgent", AgentLevel.L4);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setAvailabilityCacheTtlSeconds(60);
        AtomicInteger checkCount = new AtomicInteger();
        CapabilityAvailabilityCheck availabilityCheck = request -> {
            if ("root-cause-analyzer".equals(request.capabilityName())) {
                return CapabilityAvailability.unavailable("call-" + checkCount.incrementAndGet());
            }
            return CapabilityAvailability.available();
        };

        when(agentRegistryService.getAllAgents()).thenReturn(List.of(agent));
        when(pipelineRegistryService.getAllPipelines()).thenReturn(List.of());
        AgentCapabilityCatalogService service = new AgentCapabilityCatalogService(
                agentRegistryService,
                pipelineRegistryService,
                List.of(availabilityCheck),
                properties
        );

        AgentCapability first = capability(service.build(new AgentCapabilityCatalogRequest(CapabilityProfile.AGENT, null)), "root-cause-analyzer");
        AgentCapability second = capability(service.build(new AgentCapabilityCatalogRequest(CapabilityProfile.AGENT, null)), "root-cause-analyzer");
        service.invalidate();
        AgentCapability afterInvalidation = capability(
                service.build(new AgentCapabilityCatalogRequest(CapabilityProfile.AGENT, null)),
                "root-cause-analyzer"
        );

        assertThat(first.availability().reason()).isEqualTo("call-1");
        assertThat(second.availability().reason()).isEqualTo("call-1");
        assertThat(afterInvalidation.availability().reason()).isEqualTo("call-2");
        assertThat(checkCount).hasValue(2);
    }

    @Test
    void scopesAvailabilityCacheBySessionAndRecordsToolsetSnapshot() {
        AgentRegistryService agentRegistryService = mock(AgentRegistryService.class);
        PipelineRegistryService pipelineRegistryService = mock(PipelineRegistryService.class);
        AgentDefinition agent = new AgentDefinition("root-cause-analyzer", "Find RCA", "RcaAgent", AgentLevel.L4);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setAvailabilityCacheTtlSeconds(60);
        AtomicInteger checkCount = new AtomicInteger();
        CapabilityAvailabilityCheck availabilityCheck = request -> {
            if ("root-cause-analyzer".equals(request.capabilityName())) {
                return CapabilityAvailability.unavailable("session-call-" + checkCount.incrementAndGet());
            }
            return CapabilityAvailability.available();
        };

        when(agentRegistryService.getAllAgents()).thenReturn(List.of(agent));
        when(pipelineRegistryService.getAllPipelines()).thenReturn(List.of());
        AgentCapabilityCatalogService service = new AgentCapabilityCatalogService(
                agentRegistryService,
                pipelineRegistryService,
                List.of(availabilityCheck),
                properties
        );
        AgentRuntimeIsolationEnvelope firstSession = envelope(UUID.randomUUID());
        AgentRuntimeIsolationEnvelope secondSession = envelope(UUID.randomUUID());

        AgentCapabilityCatalog firstCatalog = service.build(new AgentCapabilityCatalogRequest(CapabilityProfile.AGENT, firstSession));
        AgentCapability firstCached = capability(
                service.build(new AgentCapabilityCatalogRequest(CapabilityProfile.AGENT, firstSession)),
                "root-cause-analyzer"
        );
        AgentCapability secondSessionCapability = capability(
                service.build(new AgentCapabilityCatalogRequest(CapabilityProfile.AGENT, secondSession)),
                "root-cause-analyzer"
        );

        assertThat(capability(firstCatalog, "root-cause-analyzer").availability().reason()).isEqualTo("session-call-1");
        assertThat(firstCached.availability().reason()).isEqualTo("session-call-1");
        assertThat(secondSessionCapability.availability().reason()).isEqualTo("session-call-2");
        assertThat(checkCount).hasValue(2);
        assertThat(firstCatalog.toolsetSnapshot().availabilityCacheTtlSeconds()).isEqualTo(60);
        assertThat(firstCatalog.toolsetSnapshot().toolsets()).contains("runtime-core", "system-agents");
        assertThat(firstCatalog.toolsetSnapshot().scopeHash()).isNotBlank();
        assertThat((Map<String, Object>) firstCatalog.traceSummary().get("toolsetSnapshot"))
                .containsEntry("sessionScoped", true)
                .containsEntry("availabilityCacheTtlSeconds", 60);
    }

    @Test
    void invalidatesAvailabilityCacheWhenIntegrationSettingsChange() {
        AgentRegistryService agentRegistryService = mock(AgentRegistryService.class);
        PipelineRegistryService pipelineRegistryService = mock(PipelineRegistryService.class);
        AgentDefinition approvalAgent = approvalAgent();
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setAvailabilityCacheTtlSeconds(60);
        AtomicInteger checkCount = new AtomicInteger();
        CapabilityAvailabilityCheck availabilityCheck = request -> {
            if ("jira-bug-creator".equals(request.capabilityName())) {
                return CapabilityAvailability.requiresConfiguration("jira", "call-" + checkCount.incrementAndGet());
            }
            return CapabilityAvailability.available();
        };

        when(agentRegistryService.getAllAgents()).thenReturn(List.of(approvalAgent));
        when(pipelineRegistryService.getAllPipelines()).thenReturn(List.of());
        AgentCapabilityCatalogService service = new AgentCapabilityCatalogService(
                agentRegistryService,
                pipelineRegistryService,
                List.of(availabilityCheck),
                properties
        );

        AgentCapability first = capability(service.build(new AgentCapabilityCatalogRequest(CapabilityProfile.AGENT, null)), "jira-bug-creator");
        AgentCapability cached = capability(service.build(new AgentCapabilityCatalogRequest(CapabilityProfile.AGENT, null)), "jira-bug-creator");
        long generation = service.invalidateIntegration("JIRA");
        AgentCapability afterIntegrationChange = capability(
                service.build(new AgentCapabilityCatalogRequest(CapabilityProfile.AGENT, null)),
                "jira-bug-creator"
        );

        assertThat(first.availability().reason()).isEqualTo("call-1");
        assertThat(cached.availability().reason()).isEqualTo("call-1");
        assertThat(generation).isEqualTo(1);
        assertThat(afterIntegrationChange.availability().reason()).isEqualTo("call-2");
        assertThat(checkCount).hasValue(2);
    }

    @Test
    void taskBoardWorkerToolsAreVisibleOnlyForTaskWorkerProfile() {
        AgentRegistryService agentRegistryService = mock(AgentRegistryService.class);
        PipelineRegistryService pipelineRegistryService = mock(PipelineRegistryService.class);
        when(agentRegistryService.getAllAgents()).thenReturn(List.of());
        when(pipelineRegistryService.getAllPipelines()).thenReturn(List.of());
        AgentCapabilityCatalogService service = new AgentCapabilityCatalogService(agentRegistryService, pipelineRegistryService);

        AgentCapabilityCatalog normalCatalog = service.build(new AgentCapabilityCatalogRequest(CapabilityProfile.AGENT, null));
        AgentCapabilityCatalog workerCatalog = service.build(new AgentCapabilityCatalogRequest(CapabilityProfile.TASK_WORKER, null));

        assertThat(normalCatalog.allCapabilityNames())
                .doesNotContain("TASK_BOARD_HEARTBEAT", "TASK_BOARD_COMPLETE", "TASK_BOARD_FAIL", "TASK_BOARD_LINK_RESULT");
        assertThat(workerCatalog.visible())
                .extracting(AgentCapability::name)
                .contains("TASK_BOARD_HEARTBEAT", "TASK_BOARD_COMPLETE", "TASK_BOARD_FAIL", "TASK_BOARD_LINK_RESULT");
        assertThat(workerCatalog.visible().stream()
                .filter(capability -> capability.name().startsWith("TASK_BOARD_"))
                .map(AgentCapability::description)
                .toList())
                .allSatisfy(description -> assertThat(description)
                        .doesNotContain("worker-задач", "trajectory", "artifact", "source handle"));
        assertThat(capability(workerCatalog, "TASK_BOARD_COMPLETE").metadata())
                .containsEntry("workerOnly", true)
                .containsEntry("hiddenFromNormalChat", true)
                .containsEntry("requiresClaimedWorkerLease", true);
    }

    @Test
    void chatReadonlyModeFiltersAgentsPipelinesSkillsAndMutationActions() {
        AgentRegistryService agentRegistryService = mock(AgentRegistryService.class);
        PipelineRegistryService pipelineRegistryService = mock(PipelineRegistryService.class);
        AgentDefinition l4Orchestrator = new AgentDefinition("root-cause-analyzer", "Find RCA", "RcaAgent", AgentLevel.L4);
        PipelineRegistryService.PipelineDefinition pipeline = new PipelineRegistryService.PipelineDefinition(
                "root-cause-pipeline",
                "Root cause workflow",
                List.of(new PipelineRegistryService.PipelineStage(List.of("root-cause-analyzer"), false))
        );
        AgentInvocationDto customAgent = new AgentInvocationDto(
                "custom-qa",
                "QA Reviewer",
                "Review generated tests",
                "custom prompt",
                "qa-model",
                List.of(),
                List.of("skill-1"),
                true
        );
        AgentRuntimeModeRegistry modes = new AgentRuntimeModeRegistry();
        when(agentRegistryService.getAllAgents()).thenReturn(List.of(l4Orchestrator));
        when(agentRegistryService.getDefinition("root-cause-analyzer")).thenReturn(java.util.Optional.of(l4Orchestrator));
        when(pipelineRegistryService.getAllPipelines()).thenReturn(List.of(pipeline));
        AgentCapabilityCatalogService service = new AgentCapabilityCatalogService(agentRegistryService, pipelineRegistryService);

        AgentCapabilityCatalog catalog = service.build(new AgentCapabilityCatalogRequest(
                CapabilityProfile.CHAT,
                null,
                List.of(customAgent),
                modes.required(AgentRuntimeModeRegistry.CHAT_READONLY)
        ));

        assertThat(catalog.visible()).extracting(AgentCapability::name)
                .contains(
                        "FINAL_ANSWER", "ASK_CLARIFICATION", "SESSION_SEARCH", "CALL_RAG",
                        "SOURCE_LIST", "SOURCE_RESOLVE", "SOURCE_READ", "SOURCE_SEARCH"
                )
                .doesNotContain(
                        "CAPABILITY_SEARCH",
                        "CAPABILITY_DESCRIBE",
                        "MEMORY_PROPOSE",
                        "SKILL_UPDATE_PROPOSE",
                        "root-cause-analyzer",
                        "custom-qa"
                );
        assertThat(catalog.deferrable()).extracting(AgentCapability::name)
                .doesNotContain("root-cause-pipeline", "skill:skill-1");
        assertThat(catalog.toolsetSnapshot().runtimeModeId()).isEqualTo(AgentRuntimeModeRegistry.CHAT_READONLY);
    }

    @Test
    void architectPlanModeKeepsHighLevelPlanningAgentsAndHidesToolsPipelinesAndCustomAgents() {
        AgentRegistryService agentRegistryService = mock(AgentRegistryService.class);
        PipelineRegistryService pipelineRegistryService = mock(PipelineRegistryService.class);
        AgentDefinition l2Tool = agent("bug-report-summarizer", AgentLevel.L2, AgentCategory.TESTING, AgentPolicy.none());
        AgentDefinition l4Architect = agent("architecture-review-synthesizer", AgentLevel.L4, AgentCategory.ARCHITECTURE, AgentPolicy.none());
        AgentDefinition highRisk = agent(
                "autonomous-developer",
                AgentLevel.L4,
                AgentCategory.CODE_GENERATION,
                new AgentPolicy(true, "HIGH", List.of("COMMIT"), List.of(), List.of("git:write"), List.of("git"))
        );
        PipelineRegistryService.PipelineDefinition pipeline = new PipelineRegistryService.PipelineDefinition(
                "developer-pipeline",
                "Developer workflow",
                List.of(new PipelineRegistryService.PipelineStage(List.of("autonomous-developer"), false))
        );
        AgentInvocationDto customAgent = new AgentInvocationDto(
                "custom-architect",
                "Custom Architect",
                "Custom planning",
                "custom prompt",
                "qa-model",
                List.of(),
                List.of(),
                true
        );
        AgentRuntimeModeRegistry modes = new AgentRuntimeModeRegistry();
        when(agentRegistryService.getAllAgents()).thenReturn(List.of(l2Tool, l4Architect, highRisk));
        when(agentRegistryService.getDefinition("autonomous-developer")).thenReturn(java.util.Optional.of(highRisk));
        when(pipelineRegistryService.getAllPipelines()).thenReturn(List.of(pipeline));
        AgentCapabilityCatalogService service = new AgentCapabilityCatalogService(agentRegistryService, pipelineRegistryService);

        AgentCapabilityCatalog catalog = service.build(new AgentCapabilityCatalogRequest(
                CapabilityProfile.AGENT,
                null,
                List.of(customAgent),
                modes.required(AgentRuntimeModeRegistry.ARCHITECT_PLAN)
        ));

        assertThat(catalog.allCapabilityNames())
                .contains("architecture-review-synthesizer")
                .doesNotContain(
                        "bug-report-summarizer",
                        "autonomous-developer",
                        "developer-pipeline",
                        "custom-architect",
                        "CALL_PIPELINE"
                );
    }

    @Test
    void webhookSafeModeKeepsOnlyReadOnlyRuntimeActions() {
        AgentRegistryService agentRegistryService = mock(AgentRegistryService.class);
        PipelineRegistryService pipelineRegistryService = mock(PipelineRegistryService.class);
        AgentDefinition l4Orchestrator = new AgentDefinition("root-cause-analyzer", "Find RCA", "RcaAgent", AgentLevel.L4);
        AgentRuntimeModeRegistry modes = new AgentRuntimeModeRegistry();
        when(agentRegistryService.getAllAgents()).thenReturn(List.of(l4Orchestrator));
        when(pipelineRegistryService.getAllPipelines()).thenReturn(List.of());
        AgentCapabilityCatalogService service = new AgentCapabilityCatalogService(agentRegistryService, pipelineRegistryService);

        AgentCapabilityCatalog catalog = service.build(new AgentCapabilityCatalogRequest(
                CapabilityProfile.WEBHOOK_SAFE,
                null,
                List.of(),
                modes.required(AgentRuntimeModeRegistry.WEBHOOK_SAFE)
        ));

        assertThat(catalog.visible()).extracting(AgentCapability::name)
                .contains(
                        "FINAL_ANSWER", "CONTROLLED_STOP", "CAPABILITY_SEARCH",
                        "CAPABILITY_DESCRIBE", "SESSION_SEARCH", "CALL_RAG",
                        "SOURCE_LIST", "SOURCE_RESOLVE", "SOURCE_READ", "SOURCE_SEARCH"
                )
                .doesNotContain("root-cause-analyzer", "MEMORY_PROPOSE", "SKILL_UPDATE_PROPOSE", "CALL_PIPELINE");
        assertThat(catalog.deferrable()).isEmpty();
    }

    @Test
    void disabledRuntimeModesFlagKeepsLegacyCatalogUnfiltered() {
        AgentRegistryService agentRegistryService = mock(AgentRegistryService.class);
        PipelineRegistryService pipelineRegistryService = mock(PipelineRegistryService.class);
        AgentDefinition l4Architect = agent("architecture-review-synthesizer", AgentLevel.L4, AgentCategory.ARCHITECTURE, AgentPolicy.none());
        AgentDefinition highRisk = agent(
                "autonomous-developer",
                AgentLevel.L4,
                AgentCategory.CODE_GENERATION,
                new AgentPolicy(true, "HIGH", List.of("COMMIT"), List.of(), List.of("git:write"), List.of("git"))
        );
        PipelineRegistryService.PipelineDefinition pipeline = new PipelineRegistryService.PipelineDefinition(
                "developer-pipeline",
                "Developer workflow",
                List.of(new PipelineRegistryService.PipelineStage(List.of("autonomous-developer"), false))
        );
        AgentRuntimeModeRegistry modes = new AgentRuntimeModeRegistry();
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModesEnabled(false);
        when(agentRegistryService.getAllAgents()).thenReturn(List.of(l4Architect, highRisk));
        when(agentRegistryService.getDefinition("autonomous-developer")).thenReturn(java.util.Optional.of(highRisk));
        when(pipelineRegistryService.getAllPipelines()).thenReturn(List.of(pipeline));
        AgentCapabilityCatalogService service = new AgentCapabilityCatalogService(
                agentRegistryService,
                pipelineRegistryService,
                List.of(),
                properties
        );

        AgentCapabilityCatalog catalog = service.build(new AgentCapabilityCatalogRequest(
                CapabilityProfile.AGENT,
                null,
                List.of(),
                modes.required(AgentRuntimeModeRegistry.ARCHITECT_PLAN)
        ));

        assertThat(catalog.allCapabilityNames())
                .contains("architecture-review-synthesizer", "autonomous-developer", "developer-pipeline");
        assertThat(catalog.runtimeMode()).isNull();
        assertThat(catalog.toolsetSnapshot().runtimeModeId()).isBlank();
    }

    private AgentDefinition approvalAgent() {
        return new AgentDefinition(
                "jira-bug-creator",
                "Create Jira bug",
                "JiraAgent",
                AgentLevel.L4,
                null,
                List.of("jira"),
                null,
                "1.0.0",
                "platform",
                null,
                null,
                new AgentPolicy(true, "HIGH", List.of("JIRA_WRITE"), List.of(), List.of("jira:issue"), List.of("jira")),
                List.of(),
                List.of("JIRA_WRITE"),
                true,
                null,
                null,
                null,
                null
        );
    }

    private AgentDefinition agent(String name, AgentLevel level, AgentCategory category, AgentPolicy policy) {
        return new AgentDefinition(
                name,
                "Agent " + name,
                name + "Class",
                level,
                category,
                List.of(),
                null,
                "1.0.0",
                "platform",
                null,
                null,
                policy,
                List.of(),
                policy == null ? List.of() : policy.permissions(),
                policy != null && policy.requiresApproval(),
                null,
                null,
                null,
                null
        );
    }

    private AgentRuntimeIsolationEnvelope envelope(UUID sessionId) {
        return new AgentRuntimeIsolationEnvelope(
                sessionId,
                "user@example.test",
                "user-1",
                List.of("USER"),
                List.of("AGENT_RUNTIME"),
                "tenant-1",
                "project-1",
                List.of("tenant-1"),
                List.of("project-1"),
                InteractionMode.AGENT,
                CapabilityProfile.AGENT,
                "chat"
        );
    }

    private AgentCapability capability(AgentCapabilityCatalog catalog, String name) {
        return catalog.visible().stream()
                .filter(capability -> capability.name().equals(name))
                .findFirst()
                .or(() -> catalog.deferrable().stream()
                        .filter(capability -> capability.name().equals(name))
                        .findFirst())
                .orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> policy(AgentCapability capability) {
        return (Map<String, Object>) capability.metadata().get("policy");
    }
}
