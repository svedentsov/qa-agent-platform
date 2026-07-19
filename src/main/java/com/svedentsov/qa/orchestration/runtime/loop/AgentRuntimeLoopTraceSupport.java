package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource;

import com.svedentsov.qa.orchestration.runtime.*;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityDiscovery;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Централизует события трассы и детали бюджета/использования провайдера в цикле агентской среды.
 */
@Component
class AgentRuntimeLoopTraceSupport {

    private static final String EVENT_DECISION = AgentRuntimeTraceEvent.AGENT_RUNTIME_DECISION;
    private static final String EVENT_OBSERVATION = AgentRuntimeTraceEvent.AGENT_RUNTIME_OBSERVATION;
    private static final String EVENT_APPROVAL_REQUIRED = AgentRuntimeTraceEvent.APPROVAL_REQUIRED;

    private final AgentWorkflowProperties workflowProperties;
    private final OrchestrationTimeSource timeSource;

    AgentRuntimeLoopTraceSupport(AgentWorkflowProperties workflowProperties) {
        this(workflowProperties, new SystemOrchestrationTimeSource());
    }

    @Autowired
    AgentRuntimeLoopTraceSupport(
            AgentWorkflowProperties workflowProperties,
            OrchestrationTimeSource timeSource
    ) {
        this.workflowProperties = workflowProperties;
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
    }

    void addTrace(List<Map<String, Object>> trace, String event, String message, Map<String, Object> details) {
        addTrace(trace, event, message, details, null);
    }

    void addTrace(
            List<Map<String, Object>> trace,
            String event,
            String message,
            Map<String, Object> details,
            AgentRuntimeCorrelationIds correlationIds
    ) {
        if (!workflowProperties.isEmitTrace() || !workflowProperties.isTrajectoryEnabled()) {
            return;
        }
        Map<String, Object> correlatedDetails = correlationIds == null
                ? details
                : correlationIds.enrichTraceDetails(details);
        trace.add(AgentRuntimeLoopTraceItem.from(event, message, correlatedDetails, timeSource.now()).toMap());
    }

    Map<String, Object> withBudgetDetails(
            Map<String, Object> details,
            AgentRuntimeState state,
            int agentCalls
    ) {
        return withBudgetDetails(null, details, state, agentCalls, null);
    }

    Map<String, Object> withBudgetDetails(
            Map<String, Object> details,
            AgentRuntimeState state,
            int agentCalls,
            AgentRuntimeProviderUsage providerUsage
    ) {
        return withBudgetDetails(null, details, state, agentCalls, providerUsage);
    }

    Map<String, Object> withBudgetDetails(
            List<Map<String, Object>> trace,
            Map<String, Object> details,
            AgentRuntimeState state,
            int agentCalls
    ) {
        return withBudgetDetails(trace, details, state, agentCalls, null);
    }

    Map<String, Object> withBudgetDetails(
            List<Map<String, Object>> trace,
            Map<String, Object> details,
            AgentRuntimeState state,
            int agentCalls,
            AgentRuntimeProviderUsage providerUsage
    ) {
        Map<String, Object> safeDetails = new LinkedHashMap<>(details == null ? Map.of() : details);
        AgentRuntimeBudget budget = runtimeBudget(state);
        AgentRuntimeProviderUsageLedger providerUsageLedger = providerUsageLedger(trace, providerUsage);
        if (budget != null) {
            safeDetails.put("budget", budget.usageSummary(
                    state == null ? 0 : state.iteration(),
                    agentCalls,
                    estimatedObservationTokens(state == null ? null : state.observations()),
                    providerUsage,
                    providerUsageLedger
            ));
        }
        if (providerUsage != null) {
            safeDetails.put("providerUsage", providerUsage.traceSummary());
        }
        if (providerUsageLedger.hasEntries()) {
            safeDetails.put("providerUsageLedger", providerUsageLedger.traceSummary(
                    budget == null ? 0.0 : budget.inputCostPer1kTokens(),
                    budget == null ? 0.0 : budget.outputCostPer1kTokens()
            ));
        }
        Map<String, Object> immutableDetails = AgentRuntimeImmutableMaps.copyNestedNullableValues(safeDetails);
        AgentRuntimeCorrelationIds correlationIds = correlation(state);
        return correlationIds == null
                ? immutableDetails
                : correlationIds.withoutToolCallId().enrichTraceDetails(immutableDetails);
    }

    String observationEvent(AgentRuntimeObservation observation) {
        return observation != null && observation.status() == AgentRuntimeObservation.Status.PENDING_APPROVAL
                ? EVENT_APPROVAL_REQUIRED
                : EVENT_OBSERVATION;
    }

    String observationTraceMessage(AgentRuntimeObservation observation) {
        return observation != null && observation.status() == AgentRuntimeObservation.Status.PENDING_APPROVAL
                ? "Агентский режим ожидает подтверждения перед выполнением действия с побочным эффектом."
                : "Агентский режим получил наблюдение.";
    }

    Map<String, Object> decisionDetails(AgentRuntimeDecision decision) {
        return AgentRuntimeDecisionTraceDetails.from(decision).toMap();
    }

    Map<String, Object> decisionDetails(AgentRuntimeDecision decision, AgentRuntimeState state) {
        Map<String, Object> details = new LinkedHashMap<>(decisionDetails(decision));
        details.put("capabilityDisclosure", AgentCapabilityDiscovery.disclose(state).traceSummary());
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    Map<String, Object> observationDetails(AgentRuntimeObservation observation) {
        return AgentRuntimeObservationTraceDetails.from(observation).toMap();
    }

    List<Map<String, Object>> traceSnapshot(List<Map<String, Object>> trace) {
        return trace == null || trace.isEmpty()
                ? List.of()
                : trace.stream()
                .map(AgentRuntimeImmutableMaps::copyNestedNullableValues)
                .toList();
    }

    AgentRuntimeCorrelationIds correlation(AgentRuntimeState state) {
        return state == null ? null : AgentRuntimeCorrelationIds.from(state.context());
    }

    private AgentRuntimeProviderUsageLedger providerUsageLedger(
            List<Map<String, Object>> trace,
            AgentRuntimeProviderUsage providerUsage
    ) {
        List<AgentRuntimeProviderUsage> entries = new ArrayList<>();
        if (trace != null) {
            for (Map<String, Object> item : trace) {
                AgentRuntimeProviderUsage usage = AgentRuntimeProviderUsageTraceReader.fromTraceItem(item);
                if (usage != null) {
                    entries.add(usage);
                }
            }
        }
        if (providerUsage != null && !latestDecisionAlreadyRecordedUsage(trace, providerUsage)) {
            entries.add(providerUsage);
        }
        return new AgentRuntimeProviderUsageLedger(entries);
    }

    private boolean latestDecisionAlreadyRecordedUsage(
            List<Map<String, Object>> trace,
            AgentRuntimeProviderUsage providerUsage
    ) {
        if (trace == null || trace.isEmpty() || providerUsage == null) {
            return false;
        }
        Map<String, Object> latest = trace.get(trace.size() - 1);
        if (!EVENT_DECISION.equals(latest.get("event"))) {
            return false;
        }
        AgentRuntimeProviderUsage latestUsage = AgentRuntimeProviderUsageTraceReader.fromTraceItem(latest);
        return latestUsage != null
                && latestUsage.promptTokens() == providerUsage.promptTokens()
                && latestUsage.completionTokens() == providerUsage.completionTokens()
                && Objects.equals(latestUsage.source(), providerUsage.source());
    }

    private AgentRuntimeBudget runtimeBudget(AgentRuntimeState state) {
        if (state == null || state.context() == null || state.context().payload() == null) {
            return null;
        }
        Object raw = state.context().payload().get(AgentTurnContextBuilder.RUNTIME_BUDGET_KEY);
        return raw instanceof AgentRuntimeBudget budget ? budget : null;
    }

    private int estimatedObservationTokens(List<AgentRuntimeObservation> observations) {
        if (observations == null || observations.isEmpty()) {
            return 0;
        }
        int tokens = 0;
        for (AgentRuntimeObservation observation : observations) {
            if (observation == null) {
                continue;
            }
            tokens += roughTokenCount(observation.capabilityName());
            tokens += roughTokenCount(observation.summary());
            tokens += roughTokenCount(observation.messageContent());
            tokens += roughTokenCount(observation.details().keySet().toString());
        }
        return tokens;
    }

    private int roughTokenCount(String value) {
        if (value == null || value.isBlank()) {
            return 0;
        }
        return Math.max(1, (int) Math.ceil(value.length() / 4.0));
    }
}
