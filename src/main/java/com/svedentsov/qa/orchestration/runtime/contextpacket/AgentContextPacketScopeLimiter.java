package com.svedentsov.qa.orchestration.runtime.contextpacket;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeBudget;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/** Applies the already verified packet as a monotonic narrowing boundary inside child runtime. */
public final class AgentContextPacketScopeLimiter {

    private AgentContextPacketScopeLimiter() { }

    public static AgentCapabilityCatalog limitCatalog(
            AgentCapabilityCatalog catalog,
            AgentContext context
    ) {
        AgentContextPacket packet = packet(context);
        if (packet == null || catalog == null) {
            return catalog;
        }
        Set<String> allowed = Set.copyOf(packet.capabilityScope());
        List<AgentCapability> visible = catalog.visible().stream()
                .filter(capability -> allowed.contains(capability.name()))
                .toList();
        List<AgentCapability> deferrable = catalog.deferrable().stream()
                .filter(capability -> allowed.contains(capability.name()))
                .toList();
        return new AgentCapabilityCatalog(
                catalog.generation(), catalog.profile(), catalog.builtAt(), visible, deferrable,
                null, catalog.runtimeMode()
        );
    }

    public static AgentRuntimeBudget limitBudget(
            AgentRuntimeBudget budget,
            AgentContext context,
            Instant now
    ) {
        AgentContextPacket packet = packet(context);
        if (packet == null || budget == null) {
            return budget;
        }
        AgentContextPacket.RemainingBudget remaining = packet.remainingBudget();
        if (remaining.tokenLimitEnforced() && remaining.maxEstimatedTokens() == 0) {
            throw new AgentContextPacketException(
                    AgentContextPacketFailureCode.CONTEXT_PACKET_BUDGET_EXHAUSTED,
                    "Signed ContextPacket token budget is exhausted"
            );
        }
        long deadlineSeconds = Math.max(0, Duration.between(now, remaining.deadline()).toSeconds());
        return new AgentRuntimeBudget(
                Math.min(budget.maxIterations(), remaining.maxSteps()),
                Math.min(budget.maxCapabilityCalls(), remaining.maxCapabilityCalls()),
                Math.min(budget.maxDurationSeconds(), Math.toIntExact(Math.min(Integer.MAX_VALUE, deadlineSeconds))),
                remaining.tokenLimitEnforced()
                        ? minPositive(budget.maxEstimatedTokens(), remaining.maxEstimatedTokens())
                        : budget.maxEstimatedTokens(),
                budget.estimatedInputTokens(),
                budget.costProvider(),
                budget.costModelName(),
                budget.costCurrency(),
                budget.inputCostPer1kTokens(),
                budget.outputCostPer1kTokens(),
                budget.maxEstimatedCost()
        );
    }

    private static int minPositive(int parent, int child) {
        if (parent <= 0) {
            return child;
        }
        if (child <= 0) {
            return parent;
        }
        return Math.min(parent, child);
    }

    private static AgentContextPacket packet(AgentContext context) {
        if (context == null || context.payload() == null) {
            return null;
        }
        Object raw = context.payload().get(AgentContextPacketService.CONTEXT_KEY);
        return raw instanceof AgentContextPacket packet ? packet : null;
    }
}
