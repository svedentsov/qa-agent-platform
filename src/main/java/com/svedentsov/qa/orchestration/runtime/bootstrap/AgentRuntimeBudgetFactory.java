package com.svedentsov.qa.orchestration.runtime.bootstrap;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.context.AgentWorkflowContextEnricher;
import com.svedentsov.qa.orchestration.dto.MessageDto;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeBudget;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeDeadline;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketScopeLimiter;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;

@Component
public class AgentRuntimeBudgetFactory {
    private final AgentWorkflowProperties properties;

    public AgentRuntimeBudgetFactory(AgentWorkflowProperties properties) {
        this.properties = properties;
    }

    public AgentRuntimeBudget create(UniversalRequest request, AgentContext context, Instant now) {
        AgentRuntimeCostProfile cost = costProfile(request, context);
        AgentRuntimeBudget budget = new AgentRuntimeBudget(
                properties.getRuntimeMaxIterations(), properties.getRuntimeMaxAgentCalls(),
                properties.getRuntimeMaxDurationSeconds(), properties.getRuntimeMaxEstimatedTokens(),
                estimatedInputTokens(request, context), cost.provider(), cost.modelName(), cost.currency(),
                cost.inputCostPer1kTokens(), cost.outputCostPer1kTokens(), cost.maxEstimatedCost());
        budget = delegatedLimit(budget, context);
        budget = AgentContextPacketScopeLimiter.limitBudget(budget, context, now);
        AgentRuntimeDeadline deadline = AgentRuntimeDeadline.resolve(context, budget.maxDurationSeconds(), now);
        return deadlineLimit(budget, deadline, now);
    }

    private AgentRuntimeBudget delegatedLimit(AgentRuntimeBudget budget, AgentContext context) {
        Object raw = contextValue(context, "subagentBudget");
        if (!(raw instanceof Map<?, ?> delegated)) return budget;
        long milliseconds = longValue(delegated.get("maxDurationMs"));
        if (milliseconds <= 0) return budget;
        int seconds = Math.toIntExact(Math.min(Integer.MAX_VALUE, (milliseconds + 999L) / 1000L));
        return copyWithDuration(budget, Math.min(budget.maxDurationSeconds(), seconds));
    }

    private AgentRuntimeBudget deadlineLimit(AgentRuntimeBudget budget, AgentRuntimeDeadline deadline, Instant now) {
        long milliseconds = deadline.remainingMillis(now);
        int seconds = milliseconds <= 0 ? 0
                : Math.toIntExact(Math.min(Integer.MAX_VALUE, (milliseconds + 999L) / 1000L));
        return copyWithDuration(budget, Math.min(budget.maxDurationSeconds(), seconds));
    }

    private AgentRuntimeBudget copyWithDuration(AgentRuntimeBudget budget, int seconds) {
        return new AgentRuntimeBudget(
                budget.maxIterations(), budget.maxCapabilityCalls(), seconds, budget.maxEstimatedTokens(),
                budget.estimatedInputTokens(), budget.costProvider(), budget.costModelName(), budget.costCurrency(),
                budget.inputCostPer1kTokens(), budget.outputCostPer1kTokens(), budget.maxEstimatedCost());
    }

    private AgentRuntimeCostProfile costProfile(UniversalRequest request, AgentContext context) {
        String requestedModel = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                request == null ? null : request.modelName(),
                AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(contextValue(context, "modelName")),
                "runtime-estimate");
        AgentWorkflowProperties.RuntimeModelPricing pricing = modelPricing(requestedModel);
        return new AgentRuntimeCostProfile(
                AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                        pricing == null ? null : pricing.getProvider(), properties.getRuntimeCostProvider()),
                AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                        pricing == null ? null : pricing.getModelName(), requestedModel),
                AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                        pricing == null ? null : pricing.getCurrency(), properties.getRuntimeCostCurrency()),
                override(pricing == null ? -1 : pricing.getInputCostPer1kTokens(), properties.getRuntimeInputCostPer1kTokens()),
                override(pricing == null ? -1 : pricing.getOutputCostPer1kTokens(), properties.getRuntimeOutputCostPer1kTokens()),
                override(pricing == null ? -1 : pricing.getMaxEstimatedCost(), properties.getRuntimeMaxEstimatedCost()));
    }

    private AgentWorkflowProperties.RuntimeModelPricing modelPricing(String model) {
        if (model == null || model.isBlank() || properties.getRuntimeModelPricing() == null) return null;
        AgentWorkflowProperties.RuntimeModelPricing exact = properties.getRuntimeModelPricing().get(model);
        if (exact != null) return exact;
        return properties.getRuntimeModelPricing().entrySet().stream()
                .filter(entry -> entry.getKey() != null && entry.getKey().equalsIgnoreCase(model))
                .map(Map.Entry::getValue).findFirst().orElse(null);
    }

    private int estimatedInputTokens(UniversalRequest request, AgentContext context) {
        int tokens = 0;
        if (request != null) {
            tokens += roughTokens(request.query()) + roughTokens(request.context());
            if (request.history() != null) for (MessageDto message : request.history()) {
                tokens += roughTokens(message == null ? null : message.content());
            }
        }
        if (context != null && context.payload() != null) {
            tokens += knowledgeTokens(context.payload().get(AgentWorkflowContextEnricher.KNOWLEDGE_CONTEXT_KEY));
            tokens += roughTokens(context.payload().get(AgentTurnContextBuilder.MEMORY_SNAPSHOT_KEY));
            tokens += roughTokens(context.payload().get(AgentTurnContextBuilder.EXPERIENCE_MEMORY_KEY));
            tokens += roughTokens(context.payload().get(AgentTurnContextBuilder.CONTEXT_COMPRESSION_KEY));
            tokens += roughTokens(context.payload().get(AgentTurnContextBuilder.SKILL_INDEX_KEY));
        }
        return tokens;
    }

    private int knowledgeTokens(Object value) {
        if (value instanceof Map<?, ?> map) {
            long chars = longValue(map.get("originalContentChars"));
            if (chars > 0) return saturatedAdd(charsToTokens(chars),
                    roughTokens(map.get("policy")) + roughTokens(map.get("sources")));
        }
        return roughTokens(value);
    }

    private int roughTokens(Object value) {
        if (value == null) return 0;
        if (value instanceof Iterable<?> iterable) {
            int result = 0; for (Object item : iterable) result = saturatedAdd(result, roughTokens(item)); return result;
        }
        if (value instanceof Map<?, ?> map) {
            int result = 0; for (Object item : map.values()) result = saturatedAdd(result, roughTokens(item)); return result;
        }
        return charsToTokens(value.toString().length());
    }

    private int charsToTokens(long chars) {
        if (chars <= 0) return 0;
        long tokens = (chars + 3) / 4;
        return tokens > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) tokens;
    }

    private int saturatedAdd(int left, int right) {
        long result = (long) left + right; return result > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) result;
    }

    private Object contextValue(AgentContext context, String key) {
        return context == null || context.payload() == null ? null : context.payload().get(key);
    }

    private long longValue(Object value) {
        if (value instanceof Number number) return Math.max(0, number.longValue());
        try { return value == null ? 0 : Math.max(0, Long.parseLong(value.toString().trim())); }
        catch (NumberFormatException ignored) { return 0; }
    }

    private double override(double value, double fallback) {
        return value >= 0 ? value : fallback;
    }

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
