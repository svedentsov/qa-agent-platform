package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.MessageDto;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.memory.AgentExperienceRetrievedRecord;
import com.svedentsov.qa.orchestration.memory.AgentExperienceRuntimeMemoryBlock;
import com.svedentsov.qa.orchestration.observability.OrchestrationTelemetry;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalogService;
import com.svedentsov.qa.orchestration.loop.AgentRuntimeLoopPort;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeSpec;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class AgentRuntimeServiceBoundaryTest {

    private final AgentWorkflowProperties properties = new AgentWorkflowProperties();
    private final AgentRuntimeService service = new AgentRuntimeService(
            mock(AgentCapabilityCatalogService.class),
            mock(AgentRuntimeLoopPort.class),
            properties,
            AgentRuntimeTurnMetrics.noop(),
            OrchestrationTelemetry.noop()
    );

    @Test
    void correlationExplicitSourcesAndCapabilityProfilesCoverFallbackOrder() {
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UniversalRequest agentRequest = request("query", sessionId, null, null, null, InteractionMode.AGENT, null);

        assertThat((String) invoke(service, "correlation",
                new Class<?>[]{UniversalRequest.class, AgentContext.class, UUID.class},
                agentRequest, new AgentContext(sessionId, " trace-id ", Map.of()), taskId))
                .isEqualTo(" trace-id ");
        assertThat((String) invoke(service, "correlation",
                new Class<?>[]{UniversalRequest.class, AgentContext.class, UUID.class},
                agentRequest, new AgentContext(sessionId, " ", Map.of()), taskId))
                .isEqualTo(taskId.toString());
        assertThat((String) invoke(service, "correlation",
                new Class<?>[]{UniversalRequest.class, AgentContext.class, UUID.class},
                agentRequest, null, null))
                .isEqualTo(sessionId.toString());
        assertThat((String) invoke(service, "correlation",
                new Class<?>[]{UniversalRequest.class, AgentContext.class, UUID.class},
                null, null, null)).isNull();
        assertThat((String) invoke(service, "correlation",
                new Class<?>[]{UniversalRequest.class, AgentContext.class, UUID.class},
                request("query", null, null, null, null, null, null), null, null)).isNull();

        assertThat(hasExplicitSource(null)).isFalse();
        assertThat(hasExplicitSource(agentRequest)).isFalse();
        assertThat(hasExplicitSource(request("query", sessionId, List.of(UUID.randomUUID()), null, null,
                InteractionMode.AGENT, null))).isTrue();
        assertThat(hasExplicitSource(request("query", sessionId, null, List.of(UUID.randomUUID()), null,
                InteractionMode.AGENT, null))).isTrue();

        assertThat(capabilityProfile(agentRequest, null)).isEqualTo(CapabilityProfile.AGENT);
        assertThat(capabilityProfile(agentRequest, new AgentContext(Map.of(
                AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, CapabilityProfile.ADMIN
        )))).isEqualTo(CapabilityProfile.ADMIN);
        assertThat(capabilityProfile(agentRequest, new AgentContext(Map.of(
                AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, " TMS "
        )))).isEqualTo(CapabilityProfile.TMS);
        assertThat(capabilityProfile(agentRequest, new AgentContext(Map.of(
                AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, "UNKNOWN"
        )))).isEqualTo(CapabilityProfile.AGENT);
        assertThat(capabilityProfile(agentRequest, new AgentContext(Map.of(
                AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, " "
        )))).isEqualTo(CapabilityProfile.AGENT);
        assertThat(capabilityProfile(agentRequest, new AgentContext(Map.of(
                AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, 42
        )))).isEqualTo(CapabilityProfile.AGENT);
    }

    @Test
    void typedContextAccessorsRejectWrongValuesAndAcceptContracts() {
        UniversalRequest request = request("query", UUID.randomUUID(), null, null, null, InteractionMode.AGENT, null);
        AgentRuntimeIsolationEnvelope envelope = AgentRuntimeIsolationEnvelope.from(request, null);
        AgentRuntimeModeSpec mode = new AgentRuntimeModeSpec(
                "test", null, null, null, null, null, null, null, null, null, null, null, null
        );
        AgentRuntimeBudget budget = budget(120);
        AgentContextReferences references = AgentContextReferences.empty();
        AgentVerificationEvidence evidence = new AgentVerificationEvidence(
                null, null, null, null, null, null, null, null, null, null, null
        );
        AgentRuntimePromptBoundaryPolicy promptBoundary = AgentRuntimePromptBoundaryPolicy.empty();
        AgentProjectInstructionBoundaryService.ProjectInstructionBoundary projectBoundary =
                new AgentProjectInstructionBoundaryService.ProjectInstructionBoundary(".", ".", true, null, null);

        assertThat((Object) invoke(service, "isolationEnvelope", new Class<?>[]{AgentContext.class}, (Object) null)).isNull();
        assertThat((Object) invoke(service, "runtimeMode", new Class<?>[]{AgentContext.class}, (Object) null)).isNull();
        assertThat((Object) invoke(service, "runtimeBudget", new Class<?>[]{AgentContext.class}, (Object) null)).isNull();
        assertThat((Object) invoke(service, "contextReferences", new Class<?>[]{AgentContext.class}, (Object) null)).isNull();
        assertThat((Object) invoke(service, "verificationEvidence", new Class<?>[]{AgentContext.class}, (Object) null)).isNull();
        assertThat((Object) invoke(service, "promptBoundaryPolicy", new Class<?>[]{AgentContext.class}, (Object) null)).isNull();
        assertThat((Object) invoke(service, "projectInstructionBoundary", new Class<?>[]{AgentContext.class}, (Object) null)).isNull();

        AgentContext wrong = new AgentContext(Map.of(
                AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY, "wrong",
                AgentTurnContextBuilder.RUNTIME_MODE_KEY, "wrong",
                AgentTurnContextBuilder.RUNTIME_BUDGET_KEY, "wrong",
                AgentTurnContextBuilder.CONTEXT_REFERENCES_KEY, "wrong",
                AgentTurnContextBuilder.VERIFICATION_EVIDENCE_KEY, "wrong",
                AgentTurnContextBuilder.PROMPT_BOUNDARY_POLICY_KEY, "wrong",
                AgentTurnContextBuilder.PROJECT_INSTRUCTION_BOUNDARY_KEY, "wrong"
        ));
        assertThat((Object) invoke(service, "isolationEnvelope", new Class<?>[]{AgentContext.class}, wrong)).isNull();
        assertThat((Object) invoke(service, "runtimeMode", new Class<?>[]{AgentContext.class}, wrong)).isNull();
        assertThat((Object) invoke(service, "runtimeBudget", new Class<?>[]{AgentContext.class}, wrong)).isNull();
        assertThat((Object) invoke(service, "contextReferences", new Class<?>[]{AgentContext.class}, wrong)).isNull();
        assertThat((Object) invoke(service, "verificationEvidence", new Class<?>[]{AgentContext.class}, wrong)).isNull();
        assertThat((Object) invoke(service, "promptBoundaryPolicy", new Class<?>[]{AgentContext.class}, wrong)).isNull();
        assertThat((Object) invoke(service, "projectInstructionBoundary", new Class<?>[]{AgentContext.class}, wrong)).isNull();

        AgentContext typed = new AgentContext(Map.of(
                AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY, envelope,
                AgentTurnContextBuilder.RUNTIME_MODE_KEY, mode,
                AgentTurnContextBuilder.RUNTIME_BUDGET_KEY, budget,
                AgentTurnContextBuilder.CONTEXT_REFERENCES_KEY, references,
                AgentTurnContextBuilder.VERIFICATION_EVIDENCE_KEY, evidence,
                AgentTurnContextBuilder.PROMPT_BOUNDARY_POLICY_KEY, promptBoundary,
                AgentTurnContextBuilder.PROJECT_INSTRUCTION_BOUNDARY_KEY, projectBoundary
        ));
        assertThat((Object) invoke(service, "isolationEnvelope", new Class<?>[]{AgentContext.class}, typed)).isSameAs(envelope);
        assertThat((Object) invoke(service, "runtimeMode", new Class<?>[]{AgentContext.class}, typed)).isSameAs(mode);
        assertThat((Object) invoke(service, "runtimeBudget", new Class<?>[]{AgentContext.class}, typed)).isSameAs(budget);
        assertThat((Object) invoke(service, "contextReferences", new Class<?>[]{AgentContext.class}, typed)).isSameAs(references);
        assertThat((Object) invoke(service, "verificationEvidence", new Class<?>[]{AgentContext.class}, typed)).isSameAs(evidence);
        assertThat((Object) invoke(service, "promptBoundaryPolicy", new Class<?>[]{AgentContext.class}, typed)).isSameAs(promptBoundary);
        assertThat((Object) invoke(service, "projectInstructionBoundary", new Class<?>[]{AgentContext.class}, typed)).isSameAs(projectBoundary);
    }

    @Test
    void tokenEstimationCoversNullScalarsCollectionsMapsAndSaturation() {
        assertThat(integer("roughTokenCount", null)).isZero();
        assertThat(integer("roughTokenCount", "")).isZero();
        assertThat(integer("roughTokenCount", "a")).isEqualTo(1);
        assertThat(integer("roughTokenCount", "12345")).isEqualTo(2);
        assertThat(integer("roughTokenCount", List.of("1234", "12345678"))).isEqualTo(3);
        assertThat(integer("roughTokenCount", Map.of("ignored-key", "1234", "second", "12345678")))
                .isEqualTo(3);

        assertThat(integer("roughTokenCountChars", -1L)).isZero();
        assertThat(integer("roughTokenCountChars", 1L)).isEqualTo(1);
        assertThat(integer("roughTokenCountChars", 5L)).isEqualTo(2);
        assertThat(integer("roughTokenCountChars", ((long) Integer.MAX_VALUE * 4L) + 100L))
                .isEqualTo(Integer.MAX_VALUE);
        assertThat(integer("saturatedAdd", 10, 20)).isEqualTo(30);
        assertThat(integer("saturatedAdd", Integer.MAX_VALUE, 1)).isEqualTo(Integer.MAX_VALUE);

        assertThat(longValue(null)).isZero();
        assertThat(longValue(15)).isEqualTo(15L);
        assertThat(longValue(-15)).isZero();
        assertThat(longValue(" 17 ")).isEqualTo(17L);
        assertThat(longValue("-17")).isZero();
        assertThat(longValue(" ")).isZero();
        assertThat(longValue("invalid")).isZero();
        assertThat(longValue(new Object())).isZero();

        assertThat(integer("estimatedKnowledgeContextTokens", Map.of(
                "originalContentChars", 40,
                "policy", "1234",
                "sources", List.of("1234")
        ))).isEqualTo(12);
        assertThat(integer("estimatedKnowledgeContextTokens", Map.of("originalContentChars", 0, "value", "1234")))
                .isEqualTo(2);
        assertThat(integer("estimatedKnowledgeContextTokens", "12345678")).isEqualTo(2);

        List<MessageDto> history = new ArrayList<>(Arrays.asList(new MessageDto("user", "1234"), null));
        UniversalRequest request = request("1234", UUID.randomUUID(), null, null, history, InteractionMode.AGENT, "1234");
        AgentContext context = new AgentContext(Map.of(
                com.svedentsov.qa.orchestration.context.AgentWorkflowContextEnricher.KNOWLEDGE_CONTEXT_KEY,
                Map.of("originalContentChars", 8),
                AgentTurnContextBuilder.MEMORY_SNAPSHOT_KEY, "1234",
                AgentTurnContextBuilder.EXPERIENCE_MEMORY_KEY, List.of("1234"),
                AgentTurnContextBuilder.CONTEXT_COMPRESSION_KEY, Map.of("value", "1234"),
                AgentTurnContextBuilder.SKILL_INDEX_KEY, "1234"
        ));
        assertThat((Integer) invoke(service, "estimatedInputTokens",
                new Class<?>[]{UniversalRequest.class, AgentContext.class}, request, context)).isEqualTo(9);
        assertThat((Integer) invoke(service, "estimatedInputTokens",
                new Class<?>[]{UniversalRequest.class, AgentContext.class}, null, null)).isZero();
    }

    @Test
    void durationAndPricingLimitsCoverMissingExactCaseInsensitiveAndOverridePaths() {
        AgentRuntimeBudget original = budget(120);
        Instant now = Instant.parse("2026-01-01T00:00:00Z");

        AgentRuntimeBudget expired = invoke(service, "limitBudgetToDeadline",
                new Class<?>[]{AgentRuntimeBudget.class, AgentRuntimeDeadline.class, Instant.class},
                original, new AgentRuntimeDeadline(now), now);
        AgentRuntimeBudget rounded = invoke(service, "limitBudgetToDeadline",
                new Class<?>[]{AgentRuntimeBudget.class, AgentRuntimeDeadline.class, Instant.class},
                original, new AgentRuntimeDeadline(now.plusMillis(1_501)), now);
        AgentRuntimeBudget capped = invoke(service, "limitBudgetToDeadline",
                new Class<?>[]{AgentRuntimeBudget.class, AgentRuntimeDeadline.class, Instant.class},
                original, new AgentRuntimeDeadline(now.plusSeconds((long) Integer.MAX_VALUE + 100L)), now);
        assertThat(expired.maxDurationSeconds()).isZero();
        assertThat(rounded.maxDurationSeconds()).isEqualTo(2);
        assertThat(capped.maxDurationSeconds()).isEqualTo(120);

        assertThat(limitDelegated(original, null)).isSameAs(original);
        assertThat(limitDelegated(original, new AgentContext(Map.of("subagentBudget", "wrong")))).isSameAs(original);
        assertThat(limitDelegated(original, new AgentContext(Map.of("subagentBudget", Map.of())))).isSameAs(original);
        assertThat(limitDelegated(original, new AgentContext(Map.of("subagentBudget", Map.of("maxDurationMs", -1))))).isSameAs(original);
        assertThat(limitDelegated(original, new AgentContext(Map.of("subagentBudget", Map.of("maxDurationMs", 1_000))))
                .maxDurationSeconds()).isEqualTo(1);
        assertThat(limitDelegated(original, new AgentContext(Map.of("subagentBudget", Map.of("maxDurationMs", 1_001))))
                .maxDurationSeconds()).isEqualTo(2);
        assertThat(limitDelegated(original, new AgentContext(Map.of("subagentBudget", Map.of("maxDurationMs", Long.MAX_VALUE))))
                .maxDurationSeconds()).isEqualTo(120);

        assertThat((Double) invoke(service, "overrideOrDefault",
                new Class<?>[]{double.class, double.class}, 0.0, 3.0)).isZero();
        assertThat((Double) invoke(service, "overrideOrDefault",
                new Class<?>[]{double.class, double.class}, -1.0, 3.0)).isEqualTo(3.0);
        assertThat((Object) invoke(service, "modelPricing", new Class<?>[]{String.class}, (Object) null)).isNull();
        assertThat((Object) invoke(service, "modelPricing", new Class<?>[]{String.class}, " ")).isNull();
        assertThat((Object) invoke(service, "modelPricing", new Class<?>[]{String.class}, "missing")).isNull();

        AgentWorkflowProperties.RuntimeModelPricing pricing = new AgentWorkflowProperties.RuntimeModelPricing();
        pricing.setProvider("provider");
        pricing.setModelName("canonical");
        pricing.setCurrency("EUR");
        pricing.setInputCostPer1kTokens(1.5);
        pricing.setOutputCostPer1kTokens(-1.0);
        pricing.setMaxEstimatedCost(9.0);
        Map<String, AgentWorkflowProperties.RuntimeModelPricing> pricingMap = new LinkedHashMap<>();
        pricingMap.put(null, new AgentWorkflowProperties.RuntimeModelPricing());
        pricingMap.put("Model-A", pricing);
        properties.setRuntimeModelPricing(pricingMap);
        properties.setRuntimeOutputCostPer1kTokens(2.5);

        assertThat((Object) invoke(service, "modelPricing", new Class<?>[]{String.class}, "Model-A")).isSameAs(pricing);
        assertThat((Object) invoke(service, "modelPricing", new Class<?>[]{String.class}, "model-a")).isSameAs(pricing);
        AgentRuntimeBudget priced = invoke(service, "runtimeBudget",
                new Class<?>[]{UniversalRequest.class, AgentContext.class},
                request("query", UUID.randomUUID(), null, null, null, InteractionMode.AGENT, "MODEL-A"),
                new AgentContext(Map.of()));
        assertThat(priced.costProvider()).isEqualTo("provider");
        assertThat(priced.costModelName()).isEqualTo("canonical");
        assertThat(priced.costCurrency()).isEqualTo("EUR");
        assertThat(priced.inputCostPer1kTokens()).isEqualTo(1.5);
        assertThat(priced.outputCostPer1kTokens()).isEqualTo(2.5);
        assertThat(priced.maxEstimatedCost()).isEqualTo(9.0);
    }

    @Test
    void traceAndExperienceMemoryHelpersCoverDisabledEnabledAndSanitizedMetadata() {
        List<Map<String, Object>> trace = new ArrayList<>();
        properties.setEmitTrace(false);
        invoke(service, "addTrace", new Class<?>[]{List.class, String.class, String.class, Map.class},
                trace, "event", "message", null);
        assertThat(trace).isEmpty();
        properties.setEmitTrace(true);
        properties.setTrajectoryEnabled(false);
        invoke(service, "addTrace", new Class<?>[]{List.class, String.class, String.class, Map.class},
                trace, "event", "message", null);
        assertThat(trace).isEmpty();
        properties.setTrajectoryEnabled(true);
        invoke(service, "addTrace", new Class<?>[]{List.class, String.class, String.class, Map.class},
                trace, "event", "message", null);
        assertThat(trace).singleElement().satisfies(item -> assertThat(item)
                .containsEntry("event", "event")
                .containsEntry("details", Map.of()));

        assertThat(this.<List<Map<String, Object>>>invoke(service, "traceSnapshot", new Class<?>[]{List.class}, (Object) null))
                .isEmpty();
        assertThat(this.<List<Map<String, Object>>>invoke(service, "traceSnapshot", new Class<?>[]{List.class}, List.of()))
                .isEmpty();
        assertThat(this.<List<Map<String, Object>>>invoke(service, "traceSnapshot", new Class<?>[]{List.class}, trace))
                .hasSize(1).isNotSameAs(trace);

        assertThat(this.<Map<String, Object>>invoke(service, "experienceMemoryTraceDetails",
                new Class<?>[]{AgentContext.class}, new AgentContext(Map.of()))).isEmpty();
        List<Map<String, Object>> omitted = new ArrayList<>();
        omitted.add(new LinkedHashMap<>());
        omitted.add(Map.of("reason", " "));
        omitted.add(Map.of("reason", " duplicate "));
        omitted.add(Map.of("reason", "duplicate"));
        omitted.add(Map.of("reason", 7));
        AgentExperienceRuntimeMemoryBlock block = new AgentExperienceRuntimeMemoryBlock(
                false,
                List.of(new AgentExperienceRetrievedRecord(null, "secret", "secret", "secret",
                        1.0, 1.0, null, null)),
                10,
                omitted,
                "secret"
        );
        AgentContext memoryContext = new AgentContext(Map.of(
                AgentTurnContextBuilder.EXPERIENCE_MEMORY_KEY, block,
                AgentTurnContextBuilder.RUNTIME_MODE_ID_KEY, " "
        ));
        Map<String, Object> details = invoke(service, "experienceMemoryTraceDetails",
                new Class<?>[]{AgentContext.class}, memoryContext);
        assertThat(details)
                .containsEntry("retrievalEnabled", false)
                .containsEntry("recordCount", 1)
                .containsEntry("omittedCount", 5)
                .containsEntry("reason", "duplicate")
                .doesNotContainKey("runtimeModeId");
        assertThat(details.get("recordIds")).isEqualTo(List.of());
        assertThat(details.get("omittedReasons")).isEqualTo(List.of("duplicate", "7"));

        AgentContext modeContext = new AgentContext(Map.of(
                AgentTurnContextBuilder.EXPERIENCE_MEMORY_KEY, AgentExperienceRuntimeMemoryBlock.disabled(null),
                AgentTurnContextBuilder.RUNTIME_MODE_ID_KEY, "TMS_WORKER"
        ));
        Map<String, Object> modeDetails = invoke(service, "experienceMemoryTraceDetails",
                new Class<?>[]{AgentContext.class}, modeContext);
        assertThat(modeDetails)
                .containsEntry("reason", "disabled")
                .containsEntry("runtimeModeId", "TMS_WORKER");

        List<Map<String, Object>> memoryTrace = new ArrayList<>();
        invoke(service, "addExperienceMemoryTrace", new Class<?>[]{List.class, AgentContext.class},
                memoryTrace, new AgentContext(Map.of()));
        assertThat(memoryTrace).isEmpty();
        invoke(service, "addExperienceMemoryTrace", new Class<?>[]{List.class, AgentContext.class},
                memoryTrace, modeContext);
        assertThat(memoryTrace).hasSize(1);

        assertThat(this.<Map<String, Object>>invoke(service, "correlatedDetails",
                new Class<?>[]{Map.class, AgentContext.class}, null, null)).isEmpty();
        assertThat(this.<Map<String, Object>>invoke(service, "correlatedDetails",
                new Class<?>[]{Map.class, AgentContext.class}, Map.of("key", "value"), new AgentContext(Map.of())))
                .containsEntry("key", "value");
    }

    @Test
    void residualFallbacksPreserveContextBudgetDefaultsAndMemoryReasoning() {
        UUID sessionId = UUID.randomUUID();
        UniversalRequest request = request("query", sessionId, List.of(), List.of(), null, InteractionMode.AGENT, null);
        assertThat((String) invoke(service, "correlation",
                new Class<?>[]{UniversalRequest.class, AgentContext.class, UUID.class},
                request, new AgentContext(sessionId, null, Map.of()), null)).isEqualTo(sessionId.toString());
        assertThat(hasExplicitSource(request)).isFalse();

        AgentRuntimeBudget budget = budget(120);
        AgentContext fromNull = invoke(service, "contextWithBudget",
                new Class<?>[]{AgentContext.class, AgentRuntimeBudget.class}, null, budget);
        assertThat(fromNull.payload()).containsEntry(AgentTurnContextBuilder.RUNTIME_BUDGET_KEY, budget);
        AgentContext original = new AgentContext(sessionId, "trace", Map.of("key", "value"));
        AgentContext copied = invoke(service, "contextWithBudget",
                new Class<?>[]{AgentContext.class, AgentRuntimeBudget.class}, original, budget);
        assertThat(copied.sessionId()).isEqualTo(sessionId);
        assertThat(copied.traceId()).isEqualTo("trace");
        assertThat(copied.payload())
                .containsEntry("key", "value")
                .containsEntry(AgentTurnContextBuilder.RUNTIME_BUDGET_KEY, budget);

        AtomicBoolean recorded = new AtomicBoolean();
        invoke(service, "recordOnce",
                new Class<?>[]{AtomicBoolean.class, AgentRuntimeStatus.class, boolean.class, long.class},
                recorded, AgentRuntimeStatus.COMPLETED, false, System.nanoTime());
        invoke(service, "recordOnce",
                new Class<?>[]{AtomicBoolean.class, AgentRuntimeStatus.class, boolean.class, long.class},
                recorded, AgentRuntimeStatus.FAILED, true, System.nanoTime());
        assertThat(recorded.get()).isTrue();

        properties.setRuntimeModelPricing(null);
        AgentRuntimeBudget defaults = invoke(service, "runtimeBudget",
                new Class<?>[]{UniversalRequest.class, AgentContext.class}, null,
                new AgentContext(Map.of("modelName", "context-model")));
        assertThat(defaults.costModelName()).isEqualTo("context-model");
        properties.setRuntimeModelPricing(new LinkedHashMap<>());
        assertThat((Object) invoke(service, "modelPricing", new Class<?>[]{String.class}, "missing")).isNull();

        AgentWorkflowProperties.RuntimeModelPricing pricing = new AgentWorkflowProperties.RuntimeModelPricing();
        properties.setRuntimeModelPricing(new LinkedHashMap<>(Map.of("known", pricing)));
        assertThat((Object) invoke(service, "modelPricing", new Class<?>[]{String.class}, "other")).isNull();

        UUID recordId = UUID.randomUUID();
        AgentExperienceRuntimeMemoryBlock enabled = new AgentExperienceRuntimeMemoryBlock(
                true,
                List.of(new AgentExperienceRetrievedRecord(recordId, "title", "summary", "lesson",
                        1.0, 1.0, null, null)),
                1,
                List.of(),
                null
        );
        Map<String, Object> enabledDetails = invoke(service, "experienceMemoryTraceDetails",
                new Class<?>[]{AgentContext.class}, new AgentContext(Map.of(
                        AgentTurnContextBuilder.EXPERIENCE_MEMORY_KEY, enabled
                )));
        assertThat(enabledDetails)
                .containsEntry("retrievalEnabled", true)
                .doesNotContainKey("reason");
        assertThat(enabledDetails.get("recordIds")).isEqualTo(List.of(recordId.toString()));

        AgentExperienceRuntimeMemoryBlock disabledWithoutReason = new AgentExperienceRuntimeMemoryBlock(
                false, List.of(), 0, List.of(), null
        );
        Map<String, Object> disabledDetails = invoke(service, "experienceMemoryTraceDetails",
                new Class<?>[]{AgentContext.class}, new AgentContext(Map.of(
                        AgentTurnContextBuilder.EXPERIENCE_MEMORY_KEY, disabledWithoutReason
                )));
        assertThat(disabledDetails).containsEntry("reason", "disabled");

        assertThat((Object) invoke(service, "contextValue", new Class<?>[]{AgentContext.class, String.class}, original, null))
                .isNull();
    }

    private boolean hasExplicitSource(UniversalRequest request) {
        return invoke(service, "hasExplicitSource", new Class<?>[]{UniversalRequest.class}, request);
    }

    private CapabilityProfile capabilityProfile(UniversalRequest request, AgentContext context) {
        return invoke(service, "capabilityProfile",
                new Class<?>[]{UniversalRequest.class, AgentContext.class}, request, context);
    }

    private int integer(String method, Object argument) {
        return invoke(service, method, new Class<?>[]{argument instanceof Long ? long.class : Object.class}, argument);
    }

    private int integer(String method, int left, int right) {
        return invoke(service, method, new Class<?>[]{int.class, int.class}, left, right);
    }

    private long longValue(Object value) {
        return invoke(service, "longValue", new Class<?>[]{Object.class}, value);
    }

    private AgentRuntimeBudget limitDelegated(AgentRuntimeBudget budget, AgentContext context) {
        return invoke(service, "limitDurationToDelegatedBudget",
                new Class<?>[]{AgentRuntimeBudget.class, AgentContext.class}, budget, context);
    }

    private AgentRuntimeBudget budget(int durationSeconds) {
        return new AgentRuntimeBudget(10, 10, durationSeconds, 1_000, 10);
    }

    private UniversalRequest request(
            String query,
            UUID sessionId,
            List<UUID> fileIds,
            List<UUID> knowledgePageIds,
            List<MessageDto> history,
            InteractionMode mode,
            String modelName
    ) {
        return new UniversalRequest(
                query,
                sessionId,
                null,
                modelName == null ? null : "1234",
                history,
                null,
                null,
                fileIds,
                knowledgePageIds,
                null,
                null,
                modelName,
                mode,
                UUID.randomUUID()
        );
    }

    @SuppressWarnings("unchecked")
    private <T> T invoke(Object target, String methodName, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = AgentRuntimeService.class.getDeclaredMethod(methodName, parameterTypes);
            method.setAccessible(true);
            return (T) method.invoke(target, arguments);
        } catch (InvocationTargetException exception) {
            throw new AssertionError(exception.getCause());
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }
}
