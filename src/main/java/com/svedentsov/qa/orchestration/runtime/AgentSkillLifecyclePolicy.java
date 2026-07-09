package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Политика жизненного цикла навыков для агентской среды.
 *
 * <p>Она запрещает прямую запись в protected/pinned/platform-managed навыки и даже для разрешенных
 * целей требует предложения изменения и подтверждения. Класс возвращает решение и детали аудита, но не изменяет
 * skill storage сам.</p>
 */
@Component
public class AgentSkillLifecyclePolicy {

    public SkillWriteDecision evaluateSkillUpdate(String targetRef, Map<String, Object> payload) {
        String reason = blockedReason(targetRef, payload);
        if (!reason.isBlank()) {
            return new SkillWriteDecision(
                    false,
                    reason,
                    AgentSkillLifecyclePolicyDetails.blocked(reason, targetRef).toMap()
            );
        }
        return new SkillWriteDecision(
                true,
                "proposal_required",
                AgentSkillLifecyclePolicyDetails.proposalRequired(targetRef).toMap()
        );
    }

    private String blockedReason(String targetRef, Map<String, Object> payload) {
        Map<String, Object> safePayload = payload == null ? Map.of() : payload;
        if (truthy(safePayload, "protected", "protectedSkill", "systemProtected")
                || containsAny(targetRef, "protected:", "skill:protected", "/protected/")) {
            return "protected_skill";
        }
        if (truthy(safePayload, "pinned", "pinnedSkill", "locked")
                || containsAny(targetRef, "pinned:", "skill:pinned", "/pinned/")) {
            return "pinned_skill";
        }
        if (truthy(safePayload, "disabled", "writeDisabled")
                || falsey(safePayload, "enabled", "writeEnabled")) {
            return "disabled_skill";
        }
        if (truthy(safePayload, "platformManaged", "platformSkill", "environmentManaged")
                || containsAny(targetRef, "platform:", "skill:platform", "/platform/")) {
            return "platform_gate";
        }
        return "";
    }

    private boolean truthy(Map<String, Object> payload, String... keys) {
        for (String key : keys) {
            Object value = payload.get(key);
            if (value instanceof Boolean bool && bool) {
                return true;
            }
            String text = normalizedFlagValue(value);
            if (List.of("true", "yes", "1", "on").contains(text)) {
                return true;
            }
        }
        return false;
    }

    private boolean falsey(Map<String, Object> payload, String... keys) {
        for (String key : keys) {
            Object value = payload.get(key);
            if (value instanceof Boolean bool && !bool) {
                return true;
            }
            String text = normalizedFlagValue(value);
            if (List.of("false", "no", "0", "off").contains(text)) {
                return true;
            }
        }
        return false;
    }

    private String normalizedFlagValue(Object value) {
        String text = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value);
        return text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
    }

    private boolean containsAny(String value, String... needles) {
        String normalized = value == null ? "" : value.toLowerCase(Locale.ROOT);
        for (String needle : needles) {
            if (normalized.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Решение о допустимости предложения изменения навыка.
     *
     * <p>{@code allowed=true} означает только разрешение создать предложение изменения, а не прямую запись в
     * файл/хранилище навыка. Подробности предназначены для трассы и контекста подтверждения.</p>
     */
    public record SkillWriteDecision(
            boolean allowed,
            String reason,
            Map<String, Object> details
    ) {

        public SkillWriteDecision {
            reason = reason == null ? "" : reason.trim();
            details = AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
        }
    }
}
