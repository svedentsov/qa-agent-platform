package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Разрешает явные цели резервного планировщика из упоминаний, текста запроса и метаданных каталога.
 */
final class DefaultAgentRuntimeTargetResolver {

    private static final Pattern EXPLICIT_TARGETS_PATTERN = Pattern.compile(
            "\\btargets?\\s*[:=]?\\s*([^.;\\n]+)",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern SKILL_REF_PATTERN = Pattern.compile(
            "\\bskill:[A-Za-z0-9_.:-]+\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern SKILL_TARGET_PATTERN = Pattern.compile(
            "\\b(?:target|skill(?!_)|id)\\s*[:=]?\\s*(skill:[A-Za-z0-9_.:-]+|[A-Za-z0-9_.:-]+)\\b",
            Pattern.CASE_INSENSITIVE
    );

    List<String> explicitAgentTargets(AgentRuntimeState state) {
        if (state == null || state.request() == null) {
            return List.of();
        }
        List<AgentInvocationDto> mentions = state.request().agentMentions() == null
                ? List.of()
                : state.request().agentMentions();
        List<String> targets = new ArrayList<>(mentions.stream()
                .filter(mention -> mention != null)
                .map(this::targetName)
                .filter(target -> target != null && executableAgent(state.catalog(), target))
                .toList());
        targets.addAll(explicitAgentTargetsFromQuery(state.request().query(), state.catalog()));
        return targets;
    }

    Optional<String> explicitSkillTarget(AgentRuntimeState state, String query) {
        String requestedTarget = explicitSkillViewTarget(query);
        if (!hasText(requestedTarget) || state == null || state.catalog() == null) {
            return Optional.empty();
        }
        return java.util.stream.Stream.concat(
                        state.catalog().visible().stream(),
                        state.catalog().deferrable().stream()
                )
                .filter(capability -> matchesSkillCapability(capability, requestedTarget))
                .map(AgentCapability::name)
                .findFirst();
    }

    String explicitSkillViewTarget(String query) {
        if (!hasText(query)) {
            return "";
        }
        Matcher skillRefMatcher = SKILL_REF_PATTERN.matcher(query);
        if (skillRefMatcher.find()) {
            return skillRefMatcher.group().trim();
        }
        Matcher targetMatcher = SKILL_TARGET_PATTERN.matcher(query);
        if (targetMatcher.find()) {
            return targetMatcher.group(1).trim();
        }
        String normalized = query.replaceFirst("(?is).*?\\b(?:skill_view|skill view|просмотр навыка)\\b", "").trim();
        normalized = normalized.replaceFirst("(?i)^(?:target|for|id|skill|цель|для|идентификатор|навык)\\s*[:=]?\\s*", "").trim();
        int whitespace = normalized.indexOf(' ');
        return whitespace >= 0 ? normalized.substring(0, whitespace).trim() : normalized;
    }

    private List<String> explicitAgentTargetsFromQuery(String query, AgentCapabilityCatalog catalog) {
        Matcher matcher = EXPLICIT_TARGETS_PATTERN.matcher(query == null ? "" : query);
        if (matcher.find()) {
            String rawTargets = matcher.group(1);
            return Arrays.stream(rawTargets.split("\\s*(?:,|\\||\\band\\b)\\s*"))
                    .map(String::trim)
                    .filter(this::hasText)
                    .map(target -> target.replaceFirst("\\s+.*$", ""))
                    .filter(target -> executableAgent(catalog, target))
                    .toList();
        }
        if (!isExplicitAgentCallRequest(query) || catalog == null) {
            return List.of();
        }
        String normalizedQuery = query.toLowerCase(Locale.ROOT);
        return java.util.stream.Stream.concat(catalog.visible().stream(), catalog.deferrable().stream())
                .filter(capability -> capability != null
                        && normalizedQuery.contains(capability.name().toLowerCase(Locale.ROOT))
                        && matchesExecutableAgent(capability, capability.name()))
                .sorted((left, right) -> Integer.compare(right.name().length(), left.name().length()))
                .map(AgentCapability::name)
                .distinct()
                .toList();
    }

    private String targetName(AgentInvocationDto mention) {
        if (hasText(mention.id())) {
            return mention.id().trim();
        }
        if (hasText(mention.name())) {
            return mention.name().trim();
        }
        return null;
    }

    private boolean executableAgent(AgentCapabilityCatalog catalog, String target) {
        if (catalog == null || !hasText(target)) {
            return false;
        }
        return catalog.visible().stream().anyMatch(capability -> matchesExecutableAgent(capability, target))
                || catalog.deferrable().stream().anyMatch(capability -> matchesExecutableAgent(capability, target));
    }

    private boolean matchesExecutableAgent(AgentCapability capability, String target) {
        return capability != null
                && target.equals(capability.name())
                && (capability.type() == AgentCapabilityType.SYSTEM_AGENT
                || capability.type() == AgentCapabilityType.TOOL_AGENT
                || capability.type() == AgentCapabilityType.CUSTOM_AGENT)
                && !capability.requiresApproval()
                && capability.availability().isAvailable();
    }

    private boolean matchesSkillCapability(AgentCapability capability, String target) {
        if (capability == null || !hasText(target)) {
            return false;
        }
        if (capability.type() != AgentCapabilityType.SKILL || !capability.availability().isAvailable()) {
            return false;
        }
        String normalizedTarget = target.trim();
        String id = normalizedMetadataText(capability.metadata().get("id"));
        String name = normalizedMetadataText(capability.metadata().get("name"));
        return normalizedTarget.equals(capability.name())
                || capability.name().equals("skill:" + normalizedTarget)
                || normalizedTarget.equals(id)
                || normalizedTarget.equals(name);
    }

    private String normalizedMetadataText(Object value) {
        String text = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value);
        return hasText(text) ? text.trim() : null;
    }

    boolean isExplicitAgentCallRequest(String query) {
        if (!hasText(query)) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return normalized.contains("call_agent")
                || normalized.contains("call agent")
                || normalized.contains("use call agent")
                || normalized.contains("вызов целевого агента")
                || normalized.contains("вызов агента")
                || normalized.contains("вызвать целевого агента")
                || normalized.contains("вызови агента")
                || (normalized.contains("используй вызов") && normalized.contains("агент"));
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
