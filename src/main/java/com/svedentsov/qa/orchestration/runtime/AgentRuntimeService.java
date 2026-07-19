package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.context.AgentWorkflowContextEnricher;
import com.svedentsov.qa.orchestration.dto.MessageDto;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.memory.AgentExperienceRuntimeMemoryBlock;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalogRequest;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalogService;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketScopeLimiter;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.execution.CapabilityExecutionEngine;
import com.svedentsov.qa.orchestration.loop.AgentRuntimeLoopPort;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeSpec;
import com.svedentsov.qa.orchestration.observability.OrchestrationTelemetry;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.bootstrap.AgentRuntimeBootstrapState;
import com.svedentsov.qa.orchestration.runtime.bootstrap.AgentRuntimeBudgetFactory;
import com.svedentsov.qa.orchestration.runtime.bootstrap.AgentRuntimeCapabilitySnapshotProvider;
import com.svedentsov.qa.orchestration.runtime.bootstrap.AgentRuntimeStateFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Фасад запуска агентской среды для одного пользовательского хода.
 *
 * <p>Сервис собирает актуальный каталог возможностей, рассчитывает бюджет,
 * добавляет метаданные агентской среды в {@link AgentContext} и передает управление
 * итеративному циклу {@link AgentRuntimeLoopPort}. Здесь не должно появляться
 * детальное планирование или исполнение инструментов: этот класс отвечает за
 * входные границы, стартовую трассу и безопасный контролируемый ответ, если вход уже превышает бюджет.</p>
 */
@Service
public class AgentRuntimeService {

    private static final String TOKEN_BUDGET_EXCEEDED_ANSWER = "Оценочный токен-бюджет агентского режима превышен до вызова планировщика. "
        + "Сократите запрос, историю или выбранный контекст и повторите.";

    private final AgentRuntimeStateFactory stateFactory;
    private final AgentRuntimeLoopPort conversationLoop;
    private final AgentWorkflowProperties workflowProperties;
    private final AgentRuntimeTurnMetrics turnMetrics;
    private final OrchestrationTelemetry telemetry;

    @Autowired
    AgentRuntimeService(
            AgentRuntimeStateFactory stateFactory,
            AgentRuntimeLoopPort conversationLoop,
            AgentWorkflowProperties workflowProperties,
            AgentRuntimeTurnMetrics turnMetrics,
            OrchestrationTelemetry telemetry
    ) {
        this.stateFactory = Objects.requireNonNull(stateFactory, "stateFactory");
        this.conversationLoop = Objects.requireNonNull(conversationLoop, "conversationLoop");
        this.workflowProperties = Objects.requireNonNull(workflowProperties, "workflowProperties");
        this.turnMetrics = Objects.requireNonNull(turnMetrics, "turnMetrics");
        this.telemetry = Objects.requireNonNull(telemetry, "telemetry");
    }

    public AgentRuntimeService(
            AgentCapabilityCatalogService catalogService,
            AgentRuntimeLoopPort conversationLoop,
            AgentWorkflowProperties workflowProperties,
            AgentRuntimeTurnMetrics turnMetrics,
            OrchestrationTelemetry telemetry
    ) {
        this(
                new AgentRuntimeStateFactory(
                        new AgentRuntimeBudgetFactory(workflowProperties),
                        new AgentRuntimeCapabilitySnapshotProvider(catalogService),
                        new SystemOrchestrationTimeSource()),
                conversationLoop,
                workflowProperties,
                turnMetrics,
                telemetry
        );
    }

    /**
     * Запускает агентский режим для одного сообщения.
     *
     * <p>Метод возвращает полный результат цикла агентской среды: финальный ответ,
     * признак резервного сценария, наблюдения и трассу. Побочные эффекты ограничены
     * построением каталога, расчетом бюджета и передачей трассы в цикл; сами
     * вызовы возможностей выполняются ниже, в {@link CapabilityExecutionEngine}.</p>
     */
    public Mono<AgentRuntimeResult> run(UniversalRequest request, AgentContext context, UUID taskId) {
        return telemetry.observeMono(
                OrchestrationTelemetry.Operation.INBOUND_TURN,
                correlation(request, context, taskId),
                Mono.defer(() -> measuredRun(request, context, taskId))
        );
    }

    private String correlation(UniversalRequest request, AgentContext context, UUID taskId) {
        if (context != null && context.traceId() != null && !context.traceId().isBlank()) return context.traceId();
        if (taskId != null) return taskId.toString();
        return request == null || request.sessionId() == null ? null : request.sessionId().toString();
    }

    private Mono<AgentRuntimeResult> measuredRun(UniversalRequest request, AgentContext context, UUID taskId) {
        long startedNanos = System.nanoTime();
        boolean explicitSource = hasExplicitSource(request);
        AtomicBoolean recorded = new AtomicBoolean();
        return Mono.defer(() -> runInternal(request, context, taskId))
            .doOnSuccess(result -> recordOnce(
                recorded,
                result == null ? AgentRuntimeStatus.FAILED : result.status(),
                explicitSource,
                startedNanos
            ))
            .doOnError(error -> recordOnce(
                recorded,
                AgentRuntimeStatus.FAILED,
                explicitSource,
                startedNanos
            ))
            .doOnCancel(() -> recordOnce(
                recorded,
                AgentRuntimeStatus.CANCELLED,
                explicitSource,
                startedNanos
            ));
    }

    private Mono<AgentRuntimeResult> runInternal(UniversalRequest request, AgentContext context, UUID taskId) {
        AgentRuntimeBootstrapState bootstrap = stateFactory.create(request, context);
        AgentRuntimeBudget budget = bootstrap.budget();
        AgentRuntimeState state = bootstrap.state();
        AgentContext runtimeContext = state.context();
        AgentCapabilityCatalog catalog = state.catalog();
        List<Map<String, Object>> trace = new ArrayList<>();
        addTrace(trace, AgentRuntimeTraceEvent.AGENT_RUNTIME_STARTED, "Цикл агентского режима запущен.", startDetails(taskId, catalog, runtimeContext));
        addExperienceMemoryTrace(trace, runtimeContext);
        if (budget.inputOverTokenBudget()) {
            addTrace(
                trace,
                AgentRuntimeTraceEvent.AGENT_RUNTIME_FINAL_ANSWER,
                "Оценочный токен-бюджет превышен до вызова планировщика; возвращен контролируемый ответ runtime.",
                correlatedDetails(AgentRuntimeBudgetFallbackDetails.exceeded(budget).toMap(), runtimeContext)
            );
            return Mono.just(AgentRuntimeResult.budgetExhaustedAnswer(
                TOKEN_BUDGET_EXCEEDED_ANSWER,
                traceSnapshot(trace)
            ));
        }

        return conversationLoop.run(state, taskId, trace);
    }

    private boolean hasExplicitSource(UniversalRequest request) {
        return request != null && (
            request.fileIds() != null && !request.fileIds().isEmpty()
                || request.knowledgePageIds() != null && !request.knowledgePageIds().isEmpty()
        );
    }

    private void recordOnce(
        AtomicBoolean recorded,
        AgentRuntimeStatus status,
        boolean explicitSource,
        long startedNanos
    ) {
        if (recorded.compareAndSet(false, true)) {
            turnMetrics.record(status, explicitSource, System.nanoTime() - startedNanos);
        }
    }

    private CapabilityProfile capabilityProfile(UniversalRequest request, AgentContext context) {
        if (context != null) {
            Object raw = context.payload().get(AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY);
            if (raw instanceof CapabilityProfile profile) {
                return profile;
            }
            if (raw instanceof String string && !string.isBlank()) {
                try {
                    return CapabilityProfile.valueOf(string.trim());
                } catch (IllegalArgumentException ignored) {
                    return CapabilityProfile.from(request);
                }
            }
        }
        return CapabilityProfile.from(request);
    }

    private AgentRuntimeIsolationEnvelope isolationEnvelope(AgentContext context) {
        if (context == null) {
            return null;
        }
        Object raw = context.payload().get(AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY);
        return raw instanceof AgentRuntimeIsolationEnvelope envelope ? envelope : null;
    }

    private AgentRuntimeModeSpec runtimeMode(AgentContext context) {
        if (context == null || context.payload() == null) {
            return null;
        }
        Object raw = context.payload().get(AgentTurnContextBuilder.RUNTIME_MODE_KEY);
        return raw instanceof AgentRuntimeModeSpec mode ? mode : null;
    }

    private Map<String, Object> startDetails(UUID taskId, AgentCapabilityCatalog catalog, AgentContext context) {
        Map<String, Object> details = new LinkedHashMap<>(AgentRuntimeStartTraceDetails.from(
            taskId,
            catalog,
            promptBoundaryPolicy(context),
            projectInstructionBoundary(context),
            runtimeBudget(context),
            contextReferences(context),
            verificationEvidence(context)
        ).toMap());
        AgentRuntimeDeadline.from(context).ifPresent(deadline -> {
            details.put("absoluteDeadline", true);
            details.put("deadlineAt", deadline.expiresAt().toString());
            details.put("remainingDurationMs", deadline.remainingMillis(Instant.now()));
        });
        return correlatedDetails(details, context);
    }

    private AgentContext contextWithBudget(AgentContext context, AgentRuntimeBudget budget) {
        Map<String, Object> payload = new LinkedHashMap<>(context == null ? Map.of() : context.payload());
        payload.put(AgentTurnContextBuilder.RUNTIME_BUDGET_KEY, budget);
        if (context == null) {
            return new AgentContext(payload);
        }
        return new AgentContext(context.sessionId(), context.traceId(), payload);
    }

    private AgentRuntimeBudget runtimeBudget(UniversalRequest request, AgentContext context) {
        AgentRuntimeCostProfile costProfile = runtimeCostProfile(request, context);
        return new AgentRuntimeBudget(
            workflowProperties.getRuntimeMaxIterations(),
            workflowProperties.getRuntimeMaxAgentCalls(),
            workflowProperties.getRuntimeMaxDurationSeconds(),
            workflowProperties.getRuntimeMaxEstimatedTokens(),
            estimatedInputTokens(request, context),
            costProfile.provider(),
            costProfile.modelName(),
            costProfile.currency(),
            costProfile.inputCostPer1kTokens(),
            costProfile.outputCostPer1kTokens(),
            costProfile.maxEstimatedCost()
        );
    }

    private AgentRuntimeBudget limitBudgetToDeadline(
        AgentRuntimeBudget budget,
        AgentRuntimeDeadline deadline,
        Instant now
    ) {
        long remainingMillis = deadline.remainingMillis(now);
        int remainingSeconds = remainingMillis <= 0L
            ? 0
            : Math.toIntExact(Math.min(Integer.MAX_VALUE, (remainingMillis + 999L) / 1_000L));
        return new AgentRuntimeBudget(
            budget.maxIterations(),
            budget.maxCapabilityCalls(),
            Math.min(budget.maxDurationSeconds(), remainingSeconds),
            budget.maxEstimatedTokens(),
            budget.estimatedInputTokens(),
            budget.costProvider(),
            budget.costModelName(),
            budget.costCurrency(),
            budget.inputCostPer1kTokens(),
            budget.outputCostPer1kTokens(),
            budget.maxEstimatedCost()
        );
    }

    private AgentRuntimeBudget limitDurationToDelegatedBudget(
        AgentRuntimeBudget budget,
        AgentContext context
    ) {
        Object raw = contextValue(context, "subagentBudget");
        if (!(raw instanceof Map<?, ?> delegatedBudget)) {
            return budget;
        }
        long maxDurationMs = longValue(delegatedBudget.get("maxDurationMs"));
        if (maxDurationMs <= 0L) {
            return budget;
        }
        long roundedSeconds = maxDurationMs / 1_000L + (maxDurationMs % 1_000L == 0L ? 0L : 1L);
        int maxDurationSeconds = Math.toIntExact(Math.min(Integer.MAX_VALUE, roundedSeconds));
        return new AgentRuntimeBudget(
            budget.maxIterations(),
            budget.maxCapabilityCalls(),
            Math.min(budget.maxDurationSeconds(), maxDurationSeconds),
            budget.maxEstimatedTokens(),
            budget.estimatedInputTokens(),
            budget.costProvider(),
            budget.costModelName(),
            budget.costCurrency(),
            budget.inputCostPer1kTokens(),
            budget.outputCostPer1kTokens(),
            budget.maxEstimatedCost()
        );
    }

    private AgentRuntimeCostProfile runtimeCostProfile(UniversalRequest request, AgentContext context) {
        String requestedModel = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
            request == null ? null : request.modelName(),
            AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(contextValue(context, "modelName")),
            "runtime-estimate"
        );
        AgentWorkflowProperties.RuntimeModelPricing modelPricing = modelPricing(requestedModel);
        String provider = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
            modelPricing == null ? null : modelPricing.getProvider(),
            workflowProperties.getRuntimeCostProvider()
        );
        String modelName = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
            modelPricing == null ? null : modelPricing.getModelName(),
            requestedModel
        );
        String currency = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
            modelPricing == null ? null : modelPricing.getCurrency(),
            workflowProperties.getRuntimeCostCurrency()
        );
        double inputCost = overrideOrDefault(
            modelPricing == null ? -1.0 : modelPricing.getInputCostPer1kTokens(),
            workflowProperties.getRuntimeInputCostPer1kTokens()
        );
        double outputCost = overrideOrDefault(
            modelPricing == null ? -1.0 : modelPricing.getOutputCostPer1kTokens(),
            workflowProperties.getRuntimeOutputCostPer1kTokens()
        );
        double maxEstimatedCost = overrideOrDefault(
            modelPricing == null ? -1.0 : modelPricing.getMaxEstimatedCost(),
            workflowProperties.getRuntimeMaxEstimatedCost()
        );
        return new AgentRuntimeCostProfile(provider, modelName, currency, inputCost, outputCost, maxEstimatedCost);
    }

    private AgentWorkflowProperties.RuntimeModelPricing modelPricing(String modelName) {
        if (modelName == null || modelName.isBlank()
            || workflowProperties.getRuntimeModelPricing() == null
            || workflowProperties.getRuntimeModelPricing().isEmpty()) {
            return null;
        }
        AgentWorkflowProperties.RuntimeModelPricing exact = workflowProperties.getRuntimeModelPricing().get(modelName);
        if (exact != null) {
            return exact;
        }
        return workflowProperties.getRuntimeModelPricing().entrySet().stream()
            .filter(entry -> entry.getKey() != null && entry.getKey().equalsIgnoreCase(modelName))
            .map(Map.Entry::getValue)
            .findFirst()
            .orElse(null);
    }

    private AgentRuntimeBudget runtimeBudget(AgentContext context) {
        if (context == null || context.payload() == null) {
            return null;
        }
        Object raw = context.payload().get(AgentTurnContextBuilder.RUNTIME_BUDGET_KEY);
        return raw instanceof AgentRuntimeBudget budget ? budget : null;
    }

    private AgentContextReferences contextReferences(AgentContext context) {
        if (context == null || context.payload() == null) {
            return null;
        }
        Object raw = context.payload().get(AgentTurnContextBuilder.CONTEXT_REFERENCES_KEY);
        return raw instanceof AgentContextReferences references ? references : null;
    }

    private AgentVerificationEvidence verificationEvidence(AgentContext context) {
        if (context == null || context.payload() == null) {
            return null;
        }
        Object raw = context.payload().get(AgentTurnContextBuilder.VERIFICATION_EVIDENCE_KEY);
        return raw instanceof AgentVerificationEvidence evidence ? evidence : null;
    }

    private int estimatedInputTokens(UniversalRequest request, AgentContext context) {
        int tokens = 0;
        if (request != null) {
            tokens += roughTokenCount(request.query());
            tokens += roughTokenCount(request.context());
            if (request.history() != null) {
                for (MessageDto message : request.history()) {
                    tokens += roughTokenCount(message == null ? null : message.content());
                }
            }
        }
        if (context != null && context.payload() != null) {
            tokens += estimatedKnowledgeContextTokens(context.payload().get(AgentWorkflowContextEnricher.KNOWLEDGE_CONTEXT_KEY));
            tokens += roughTokenCount(context.payload().get(AgentTurnContextBuilder.MEMORY_SNAPSHOT_KEY));
            tokens += roughTokenCount(context.payload().get(AgentTurnContextBuilder.EXPERIENCE_MEMORY_KEY));
            tokens += roughTokenCount(context.payload().get(AgentTurnContextBuilder.CONTEXT_COMPRESSION_KEY));
            tokens += roughTokenCount(context.payload().get(AgentTurnContextBuilder.SKILL_INDEX_KEY));
        }
        return tokens;
    }

    private int estimatedKnowledgeContextTokens(Object value) {
        if (value instanceof Map<?, ?> map) {
            long originalContentChars = longValue(map.get("originalContentChars"));
            if (originalContentChars > 0L) {
                int metadataTokens = roughTokenCount(map.get("policy"))
                    + roughTokenCount(map.get("sources"));
                return saturatedAdd(roughTokenCountChars(originalContentChars), metadataTokens);
            }
        }
        return roughTokenCount(value);
    }

    private int roughTokenCount(Object value) {
        if (value == null) {
            return 0;
        }
        if (value instanceof Iterable<?> iterable) {
            int tokens = 0;
            for (Object item : iterable) {
                tokens += roughTokenCount(item);
            }
            return tokens;
        }
        if (value instanceof Map<?, ?> map) {
            int tokens = 0;
            for (Object item : map.values()) {
                tokens += roughTokenCount(item);
            }
            return tokens;
        }
        int chars = value.toString().length();
        return chars <= 0 ? 0 : Math.max(1, (int) Math.ceil(chars / 4.0));
    }

    private int roughTokenCountChars(long chars) {
        if (chars <= 0L) {
            return 0;
        }
        long tokens = (chars + 3L) / 4L;
        return tokens > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) tokens;
    }

    private int saturatedAdd(int left, int right) {
        long result = (long) left + right;
        return result > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) result;
    }

    private long longValue(Object value) {
        if (value instanceof Number number) {
            return Math.max(0L, number.longValue());
        }
        if (value instanceof String string && !string.isBlank()) {
            try {
                return Math.max(0L, Long.parseLong(string.trim()));
            } catch (NumberFormatException ignored) {
                return 0L;
            }
        }
        return 0L;
    }

    private Object contextValue(AgentContext context, String key) {
        if (context == null || context.payload() == null || key == null) {
            return null;
        }
        return context.payload().get(key);
    }

    private double overrideOrDefault(double override, double fallback) {
        return override >= 0.0 ? override : fallback;
    }

    private AgentRuntimePromptBoundaryPolicy promptBoundaryPolicy(AgentContext context) {
        if (context == null || context.payload() == null) {
            return null;
        }
        Object raw = context.payload().get(AgentTurnContextBuilder.PROMPT_BOUNDARY_POLICY_KEY);
        return raw instanceof AgentRuntimePromptBoundaryPolicy policy ? policy : null;
    }

    private AgentProjectInstructionBoundaryService.ProjectInstructionBoundary projectInstructionBoundary(AgentContext context) {
        if (context == null || context.payload() == null) {
            return null;
        }
        Object raw = context.payload().get(AgentTurnContextBuilder.PROJECT_INSTRUCTION_BOUNDARY_KEY);
        return raw instanceof AgentProjectInstructionBoundaryService.ProjectInstructionBoundary boundary ? boundary : null;
    }

    private void addTrace(List<Map<String, Object>> trace, String event, String message, Map<String, Object> details) {
        if (!workflowProperties.isEmitTrace() || !workflowProperties.isTrajectoryEnabled()) {
            return;
        }
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("event", event);
        item.put("message", message);
        item.put("timestamp", Instant.now().toString());
        item.put("details", details == null ? Map.of() : details);
        trace.add(item);
    }

    private List<Map<String, Object>> traceSnapshot(List<Map<String, Object>> trace) {
        if (trace == null || trace.isEmpty()) {
            return List.of();
        }
        return trace.stream()
            .map(AgentRuntimeImmutableMaps::copyNestedNullableValues)
            .toList();
    }

    private void addExperienceMemoryTrace(List<Map<String, Object>> trace, AgentContext context) {
        Map<String, Object> details = experienceMemoryTraceDetails(context);
        if (details.isEmpty()) {
            return;
        }
        addTrace(
            trace,
            AgentRuntimeTraceEvent.AGENT_EXPERIENCE_MEMORY_RETRIEVED,
            "Подобран scoped блок experience memory для агентского режима.",
            details
        );
    }

    private Map<String, Object> experienceMemoryTraceDetails(AgentContext context) {
        Object raw = contextValue(context, AgentTurnContextBuilder.EXPERIENCE_MEMORY_KEY);
        if (!(raw instanceof AgentExperienceRuntimeMemoryBlock block)) {
            return Map.of();
        }
        Map<String, Object> details = new LinkedHashMap<>();
        List<String> recordIds = block.records().stream()
            .filter(record -> record != null && record.recordId() != null)
            .map(record -> record.recordId().toString())
            .toList();
        List<String> omittedReasons = omittedReasons(block);
        details.put("retrievalEnabled", block.retrievalEnabled());
        details.put("recordCount", block.records().size());
        details.put("recordIds", recordIds);
        details.put("tokenEstimate", block.tokenEstimate());
        details.put("omittedCount", block.omitted().size());
        details.put("omittedReasons", omittedReasons);
        if (!block.retrievalEnabled()) {
            details.put("reason", omittedReasons.isEmpty() ? "disabled" : omittedReasons.getFirst());
        }
        Object runtimeModeId = contextValue(context, AgentTurnContextBuilder.RUNTIME_MODE_ID_KEY);
        if (runtimeModeId != null && !runtimeModeId.toString().isBlank()) {
            details.put("runtimeModeId", runtimeModeId.toString());
        }
        return correlatedDetails(details, context);
    }

    private Map<String, Object> correlatedDetails(Map<String, Object> details, AgentContext context) {
        AgentRuntimeCorrelationIds correlationIds = AgentRuntimeCorrelationIds.from(context);
        return correlationIds == null
            ? AgentRuntimeImmutableMaps.copyNestedNullableValues(details == null ? Map.of() : details)
            : correlationIds.withoutToolCallId().enrichTraceDetails(details);
    }

    private List<String> omittedReasons(AgentExperienceRuntimeMemoryBlock block) {
        return block.omitted().stream()
            .map(omitted -> omitted == null ? null : omitted.get("reason"))
            .map(value -> value == null ? "" : value.toString().trim())
            .filter(value -> !value.isBlank())
            .distinct()
            .toList();
    }

    /**
     * Хранит компактный набор данных Agent Runtime Cost Profile, передаваемый внутри контура agent runtime.
     */
    private record AgentRuntimeCostProfile(
        String provider,
        String modelName,
        String currency,
        double inputCostPer1kTokens,
        double outputCostPer1kTokens,
        double maxEstimatedCost
    ) {
    }
}
