package com.svedentsov.qa.orchestration.runtime.capability;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeSpec;
import com.svedentsov.qa.orchestration.runtime.mode.ModeCapabilityPolicy;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Применяет mode policy к каталогу до передачи capabilities planner.
 *
 * <p>Фильтр является первой защитной линией: запрещенные режимом возможности не должны
 * попадать ни в visible, ни в deferrable catalog. Executor-слой все равно обязан повторить
 * проверку перед реальным действием, но модель уже не должна видеть запрещенные targets.</p>
 */
final class AgentCapabilityModeFilter {

    List<AgentCapability> apply(List<AgentCapability> capabilities, AgentRuntimeModeSpec mode) {
        if (capabilities == null || capabilities.isEmpty() || mode == null) {
            return capabilities == null ? List.of() : capabilities;
        }
        return capabilities.stream()
                .filter(capability -> allows(mode, capability))
                .toList();
    }

    private boolean allows(AgentRuntimeModeSpec mode, AgentCapability capability) {
        if (capability == null) {
            return false;
        }
        ModeCapabilityPolicy policy = mode.capabilities();
        if (!allowsRuntimeAction(mode, capability)) {
            return false;
        }
        if (!policy.allowedTypes().isEmpty() && !policy.allowedTypes().contains(capability.type().name())) {
            return false;
        }
        if (capability.type() == AgentCapabilityType.CUSTOM_AGENT && !policy.allowCustomAgents()) {
            return false;
        }
        if (capability.type() == AgentCapabilityType.PIPELINE && !policy.allowPipelines()) {
            return false;
        }
        if (matches(policy.deniedNames(), capability.name())) {
            return false;
        }
        if (!policy.deniedTags().isEmpty() && capability.tags().stream().anyMatch(tag -> matches(policy.deniedTags(), tag))) {
            return false;
        }
        if (!policy.allowedTags().isEmpty() && capability.tags().stream().noneMatch(tag -> matches(policy.allowedTags(), tag))) {
            return false;
        }
        if (!policy.allowedLevels().isEmpty() && !matches(policy.allowedLevels(), text(capability.metadata(), "level"))) {
            return false;
        }
        if (!policy.allowedCategories().isEmpty() && !matches(policy.allowedCategories(), text(capability.metadata(), "category"))) {
            return false;
        }
        if (!policy.allowWriteScopes() && number(capability.metadata(), "writeScopeCount") > 0) {
            return false;
        }
        if (!policy.allowExternalIntegrations() && number(capability.metadata(), "externalIntegrationCount") > 0) {
            return false;
        }
        return policy.allowAdminRisk() || !adminRisk(text(capability.metadata(), "riskLevel"));
    }

    private boolean allowsRuntimeAction(AgentRuntimeModeSpec mode, AgentCapability capability) {
        if (capability.type() != AgentCapabilityType.RUNTIME_ACTION) {
            return true;
        }
        if (capability.name().startsWith("TASK_BOARD_")) {
            return switch (capability.name()) {
                case "TASK_BOARD_HEARTBEAT" -> mode.taskBoard().allowHeartbeat();
                case "TASK_BOARD_COMPLETE" -> mode.taskBoard().allowComplete();
                case "TASK_BOARD_FAIL" -> mode.taskBoard().allowFail();
                case "TASK_BOARD_LINK_RESULT" -> mode.taskBoard().allowLinkResult();
                default -> false;
            };
        }
        AgentRuntimeDecisionType decisionType = decisionType(capability.name());
        return decisionType == null || mode.decisions().allows(decisionType);
    }

    private static AgentRuntimeDecisionType decisionType(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        try {
            return AgentRuntimeDecisionType.valueOf(name.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static boolean matches(java.util.Set<String> values, String candidate) {
        if (values == null || values.isEmpty() || candidate == null || candidate.isBlank()) {
            return false;
        }
        String normalized = candidate.trim().toUpperCase(Locale.ROOT);
        return values.stream()
                .filter(value -> value != null)
                .map(value -> value.trim().toUpperCase(Locale.ROOT))
                .anyMatch(normalized::equals);
    }

    private static String text(Map<String, Object> metadata, String key) {
        if (metadata == null || key == null) {
            return "";
        }
        Object value = metadata.get(key);
        return value == null ? "" : value.toString();
    }

    private static long number(Map<String, Object> metadata, String key) {
        if (metadata == null || key == null) {
            return 0L;
        }
        Object value = metadata.get(key);
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null || value.toString().isBlank()) {
            return 0L;
        }
        try {
            return Long.parseLong(value.toString().trim());
        } catch (NumberFormatException ignored) {
            return 0L;
        }
    }

    private static boolean adminRisk(String riskLevel) {
        if (riskLevel == null || riskLevel.isBlank()) {
            return false;
        }
        String normalized = riskLevel.toUpperCase(Locale.ROOT);
        return normalized.contains("ADMIN")
                || normalized.contains("CRITICAL")
                || normalized.contains("HIGH");
    }
}
