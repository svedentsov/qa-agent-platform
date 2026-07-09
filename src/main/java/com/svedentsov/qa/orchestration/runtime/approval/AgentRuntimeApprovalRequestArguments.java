package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import java.time.Duration;

/**
 * Нормализованные arguments запроса подтверждения агентского runtime.
 *
 * <p>Изолирует псевдонимы планировщика для назначенного согласующего и TTL от
 * {@link AgentRuntimeApprovalService}: сервис получает уже типизированные
 * значения и применяет только свою policy-рамку default/min/max.</p>
 */
record AgentRuntimeApprovalRequestArguments(
        String approver,
        Long ttlSeconds
) {

    static AgentRuntimeApprovalRequestArguments from(AgentRuntimeDecision decision) {
        AgentRuntimeDecisionArgumentsSnapshot arguments = AgentRuntimeDecisionArgumentsSnapshot.from(decision);
        return new AgentRuntimeApprovalRequestArguments(
                AgentRuntimeApprovalContextValues.firstNonBlank(
                        arguments.stringValue("approver"),
                        arguments.stringValue("approverUserId"),
                        arguments.stringValue("reviewer")
                ),
                firstPositiveLong(
                        arguments.value("approvalTtlSeconds"),
                        arguments.value("approvalTimeoutSeconds"),
                        arguments.value("ttlSeconds")
                )
        );
    }

    Duration approvalTtl(Duration defaultTtl, Duration minTtl, Duration maxTtl) {
        if (ttlSeconds == null) {
            return defaultTtl;
        }
        Duration requested = Duration.ofSeconds(ttlSeconds);
        if (requested.compareTo(minTtl) < 0) {
            return minTtl;
        }
        if (requested.compareTo(maxTtl) > 0) {
            return maxTtl;
        }
        return requested;
    }

    private static Long firstPositiveLong(Object... values) {
        if (values == null) {
            return null;
        }
        for (Object value : values) {
            Long parsed = positiveLongValue(value);
            if (parsed != null) {
                return parsed;
            }
        }
        return null;
    }

    private static Long positiveLongValue(Object value) {
        if (value instanceof Number number) {
            long longValue = number.longValue();
            return longValue > 0 ? longValue : null;
        }
        if (value instanceof String stringValue && !stringValue.isBlank()) {
            try {
                long longValue = Long.parseLong(stringValue.trim());
                return longValue > 0 ? longValue : null;
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}
