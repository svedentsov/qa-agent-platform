package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;

import java.util.*;

import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleText.*;

/** Capability and skill target resolution. */
final class AgentCapabilityTargetResolver {

    static Optional<String> resolveAgentCapability(AgentRuntimeState state, String requestedTarget) {
        if (state == null || state.catalog() == null || !hasText(requestedTarget)) {
            return Optional.empty();
        }
        String normalized = requestedTarget.trim();
        return state.catalog().allCapabilities().stream()
            .filter(capability -> isAgentCapability(capability)
                && capability.name() != null
                && capability.name().equalsIgnoreCase(normalized))
            .map(AgentCapability::name)
            .findFirst();
    }

    static Optional<String> resolveSkillCapability(AgentRuntimeState state, String requestedTarget) {
        if (state == null || state.catalog() == null || !hasText(requestedTarget)) {
            return Optional.empty();
        }
        String normalized = normalizeSkillToken(requestedTarget);
        return state.catalog().allCapabilities().stream()
            .filter(AgentCapabilityTargetResolver::isExecutableSkillCapability)
            .filter(capability -> skillCapabilityMatches(capability, normalized))
            .map(AgentCapability::name)
            .findFirst();
    }

    static boolean isAgentCapability(AgentCapability capability) {
        if (capability == null || capability.type() == null) {
            return false;
        }
        return capability.type() == AgentCapabilityType.SYSTEM_AGENT
            || capability.type() == AgentCapabilityType.TOOL_AGENT
            || capability.type() == AgentCapabilityType.CUSTOM_AGENT;
    }

    static boolean isExecutableSkillCapability(AgentCapability capability) {
        return capability != null
            && capability.type() == AgentCapabilityType.SKILL
            && !capability.requiresApproval()
            && capability.availability().isAvailable()
            && hasText(capability.name());
    }

    static boolean skillCapabilityMatches(AgentCapability capability, String requestedTarget) {
        if (capability == null || !hasText(requestedTarget)) {
            return false;
        }
        String normalized = normalizeSkillToken(requestedTarget);
        String skillId = metadataText(capability, "id");
        String skillName = metadataText(capability, "name");
        String capabilityName = capability.name();
        return normalized.equalsIgnoreCase(normalizeSkillToken(capabilityName))
            || normalized.equalsIgnoreCase(normalizeSkillToken(skillId))
            || normalized.equalsIgnoreCase(normalizeSkillToken(skillName));
    }

    static String metadataText(AgentCapability capability, String key) {
        if (capability == null || capability.metadata() == null || key == null) {
            return "";
        }
        Object value = capability.metadata().get(key);
        return value == null ? "" : value.toString().trim();
    }

    static boolean looksLikeExplicitSkillView(String query) {
        if (!hasText(query)) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return normalized.contains("skill_view")
            || normalized.contains("skill view")
            || normalized.contains("view skill")
            || normalized.contains("inspect skill")
            || normalized.contains("show skill")
            || normalized.contains("просмотри skill")
            || normalized.contains("покажи skill");
    }

    static Optional<String> requestedSkillViewTarget(String query) {
        if (!hasText(query)) {
            return Optional.empty();
        }
        String lower = query.toLowerCase(Locale.ROOT);
        int index = lower.indexOf("skill:");
        if (index < 0) {
            return Optional.empty();
        }
        int end = index;
        while (end < query.length() && isSkillTargetCharacter(query.charAt(end))) {
            end++;
        }
        String value = stripSkillTargetTrailingPunctuation(query.substring(index, end));
        return hasText(value) ? Optional.of(value.trim()) : Optional.empty();
    }

    static boolean isSkillTargetCharacter(char value) {
        return Character.isLetterOrDigit(value)
            || value == ':'
            || value == '_'
            || value == '-'
            || value == '.';
    }

    static String stripSkillTargetTrailingPunctuation(String value) {
        if (value == null) {
            return "";
        }
        String normalized = value.trim();
        while (normalized.endsWith(".")
            || normalized.endsWith(",")
            || normalized.endsWith(";")) {
            normalized = normalized.substring(0, normalized.length() - 1).trim();
        }
        return normalized;
    }

    static String normalizeSkillToken(String value) {
        if (value == null) {
            return "";
        }
        String normalized = value.trim();
        while (normalized.startsWith("`") || normalized.startsWith("\"") || normalized.startsWith("'")) {
            normalized = normalized.substring(1).trim();
        }
        while (normalized.endsWith("`")
            || normalized.endsWith("\"")
            || normalized.endsWith("'")
            || normalized.endsWith(".")
            || normalized.endsWith(",")
            || normalized.endsWith(";")
            || normalized.endsWith(":")) {
            normalized = normalized.substring(0, normalized.length() - 1).trim();
        }
        if (normalized.regionMatches(true, 0, "skill:", 0, "skill:".length())) {
            normalized = normalized.substring("skill:".length()).trim();
        }
        return normalized;
    }
}
