package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Разбирает явные пользовательские команды агентской среды без обращения к языковой модели.
 */
final class AgentRuntimeExplicitCommandParser {

    private static final Pattern APPROVAL_TTL_SECONDS_PATTERN = Pattern.compile(
            "(?:approval(?:\\s|-|_)*(?:ttl|timeout)(?:\\s|-|_)*(?:seconds?|secs?|sec)?\\s*[:=]?\\s*(\\d{1,6}))"
                    + "|(?:approvalTtlSeconds\\s*[:=]?\\s*(\\d{1,6}))",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern APPROVER_PATTERN = Pattern.compile(
            "(?:approver(?:\\s|-|_)*(?:user(?:\\s|-|_)*id)?|approverUserId|reviewer)\\s*[:=]?\\s*([A-Za-z0-9._@:-]{2,128})",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern RUNTIME_HOLD_MS_PATTERN = Pattern.compile(
            "(?:runtime(?:\\s|-|_)*hold(?:\\s|-|_)*(?:ms|millis|milliseconds)?|runtimeHoldMs)\\s*[:=]?\\s*(\\d{1,5})",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern EXPLICIT_SESSION_SEARCH_QUERY_PATTERN = Pattern.compile(
            "(?:\\b(?:session_search|session search)\\b|поиск по сессии)(?:\\s+(?:query|for|запрос|для|q))?\\s*[:=]?\\s*(.+)$",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL
    );
    private static final Pattern SESSION_SEARCH_LIMIT_PATTERN = Pattern.compile(
            "\\blimit\\s*[:=]?\\s*(\\d{1,2})\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern SKILL_REF_PATTERN = Pattern.compile(
            "\\bskill:[A-Za-z0-9_.:-]+\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern SKILL_TARGET_PATTERN = Pattern.compile(
            "\\b(?:target|skill|id)\\s*[:=]?\\s*(skill:[A-Za-z0-9_.:-]+|[A-Za-z0-9_.:-]+)\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern PARALLEL_TARGETS_PATTERN = Pattern.compile(
            "\\btargets?\\s*[:=]?\\s*([^.;\\n]+)",
            Pattern.CASE_INSENSITIVE
    );

    private final AgentRuntimePlannerCapabilityLookup capabilityLookup;

    AgentRuntimeExplicitCommandParser(AgentRuntimePlannerCapabilityLookup capabilityLookup) {
        this.capabilityLookup = capabilityLookup == null ? new AgentRuntimePlannerCapabilityLookup() : capabilityLookup;
    }

    AgentRuntimeDecision explicitTargetDecision(AgentRuntimeState state) {
        if (state == null
                || state.request() == null
                || state.iteration() != 0
                || !state.observations().isEmpty()) {
            return null;
        }
        String query = state.request().query();
        if (query == null || query.isBlank()) {
            return null;
        }
        String normalizedQuery = query.toLowerCase(Locale.ROOT);
        if (!looksLikeExplicitRuntimeCall(normalizedQuery)) {
            return null;
        }
        boolean explicitAgentCall = isExplicitAgentCallRequest(normalizedQuery);
        if (!explicitAgentCall) {
            AgentRuntimeDecision sessionSearchDecision = explicitSessionSearchDecision(query, normalizedQuery);
            if (sessionSearchDecision != null) {
                return sessionSearchDecision;
            }
        }
        if (state.catalog() == null) {
            return explicitSessionSearchDecision(query, normalizedQuery);
        }
        AgentRuntimeDecision skillViewDecision = explicitSkillViewDecision(query, normalizedQuery, state.catalog());
        if (skillViewDecision != null) {
            return skillViewDecision;
        }
        AgentRuntimeDecision parallelDelegationDecision = explicitParallelDelegationDecision(query, normalizedQuery, state.catalog());
        if (parallelDelegationDecision != null) {
            return parallelDelegationDecision;
        }
        List<AgentCapability> matches = java.util.stream.Stream.concat(
                        state.catalog().visible().stream(),
                        state.catalog().deferrable().stream()
                )
                .filter(capability -> capability != null && normalizedQuery.contains(capability.name().toLowerCase(Locale.ROOT)))
                .sorted((left, right) -> Integer.compare(right.name().length(), left.name().length()))
                .toList();
        boolean explicitDelegation = isExplicitDelegationRequest(normalizedQuery) && !explicitAgentCall;
        for (AgentCapability capability : matches) {
            if (capability.type() == AgentCapabilityType.PIPELINE
                        && normalizedQuery.contains("pipeline")
                        && capabilityLookup.executablePipeline(state.catalog(), capability.name())) {
                return AgentRuntimeDecision.callPipeline(
                        capability.name(),
                        explicitCapabilityArguments(query),
                        "В запросе пользователя явно указана цель-конвейер."
                );
            }
            if ((capability.type() == AgentCapabilityType.SYSTEM_AGENT
                    || capability.type() == AgentCapabilityType.TOOL_AGENT
                    || capability.type() == AgentCapabilityType.CUSTOM_AGENT)
                    && capabilityLookup.executableAgent(state.catalog(), capability.name())) {
                if (explicitDelegation && capability.type() != AgentCapabilityType.CUSTOM_AGENT) {
                    return AgentRuntimeDecision.delegateTask(
                            capability.name(),
                            explicitDelegationArguments(query),
                            "В запросе пользователя явно указана цель для делегирования подагенту."
                    );
                }
                if (!(explicitAgentCall || normalizedQuery.contains("agent") || normalizedQuery.contains("call"))) {
                    continue;
                }
                return AgentRuntimeDecision.callAgent(
                        capability.name(),
                        explicitCapabilityArguments(query),
                        "В запросе пользователя явно указан агент."
                );
            }
        }
        return explicitSessionSearchDecision(query, normalizedQuery);
    }

    boolean isExplicitDelegationRequest(String query) {
        if (query == null || query.isBlank()) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return normalized.contains("delegate_task")
                || normalized.contains("delegate task")
                || normalized.contains("delegation")
                || normalized.contains("delegated subagent")
                || normalized.contains("subagent");
    }

    boolean isExplicitAgentCallRequest(String query) {
        if (query == null || query.isBlank()) {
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

    boolean isExplicitSessionSearchRequest(String query) {
        if (query == null || query.isBlank()) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return normalized.contains("session_search")
                || normalized.contains("session search")
                || normalized.contains("поиск по сессии");
    }

    boolean isExplicitSkillViewRequest(String query) {
        if (query == null || query.isBlank()) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return normalized.contains("skill_view")
                || normalized.contains("skill view")
                || normalized.contains("просмотр навыка");
    }

    private AgentRuntimeDecision explicitSessionSearchDecision(String query, String normalizedQuery) {
        if (!isExplicitSessionSearchRequest(normalizedQuery)) {
            return null;
        }
        return AgentRuntimeDecision.sessionSearch(
                new AgentRuntimeExplicitSessionSearchArguments(
                        explicitSessionSearchQuery(query),
                        explicitSessionSearchLimit(query)
                ).toMap(),
                "Пользователь явно запросил поиск по сессии."
        );
    }

    private AgentRuntimeDecision explicitSkillViewDecision(
            String query,
            String normalizedQuery,
            AgentCapabilityCatalog catalog
    ) {
        if (!isExplicitSkillViewRequest(normalizedQuery)) {
            return null;
        }
        String requestedTarget = explicitSkillViewTarget(query);
        String skillTarget = capabilityLookup.knownSkillCapabilityName(catalog, requestedTarget);
        if (skillTarget == null) {
            throw repair(
                    "Пользователь запросил недоступный навык агентского режима: " + nullToEmpty(requestedTarget),
                    AgentRuntimePlannerDecisionRepairDetails
                            .unknownTarget("SKILL_VIEW", requestedTarget, capabilityLookup.knownSkillNames(catalog))
                            .toMap()
            );
        }
        return AgentRuntimeDecision.skillView(
                skillTarget,
                new AgentRuntimeExplicitSkillViewArguments(requestedTarget).toMap(),
                "Пользователь явно запросил просмотр навыка."
        );
    }

    private AgentRuntimeDecision explicitParallelDelegationDecision(
            String query,
            String normalizedQuery,
            AgentCapabilityCatalog catalog
    ) {
        if (catalog == null || !isExplicitParallelDelegationRequest(normalizedQuery)) {
            return null;
        }
        List<String> targets = explicitParallelTargets(query, catalog);
        if (targets.size() < 2) {
            return null;
        }
        return AgentRuntimeDecision.delegateTask(
                targets.getFirst(),
                explicitDelegationArguments(query, true, targets),
                "В запросе пользователя явно указаны цели для параллельного делегирования подагентам."
        );
    }

    private boolean isExplicitParallelDelegationRequest(String normalizedQuery) {
        if (!hasText(normalizedQuery) || !isExplicitDelegationRequest(normalizedQuery)) {
            return false;
        }
        return normalizedQuery.contains("parallel delegate")
                || normalizedQuery.contains("parallel delegation")
                || normalizedQuery.contains("parallel subagent")
                || normalizedQuery.contains("parallel children")
                || normalizedQuery.contains("fan out")
                || normalizedQuery.contains("fan-out");
    }

    private List<String> explicitParallelTargets(String query, AgentCapabilityCatalog catalog) {
        Matcher matcher = PARALLEL_TARGETS_PATTERN.matcher(query == null ? "" : query);
        if (!matcher.find()) {
            return List.of();
        }
        String rawTargets = matcher.group(1);
        return Arrays.stream(rawTargets.split("\\s*(?:,|\\||\\band\\b)\\s*"))
                .map(String::trim)
                .filter(this::hasText)
                .filter(target -> capabilityLookup.executableAgent(catalog, target))
                .toList();
    }

    private Map<String, Object> explicitCapabilityArguments(String query) {
        return new AgentRuntimeExplicitCapabilityArguments(
                query,
                approvalTtlSeconds(query),
                approver(query),
                runtimeHoldMs(query),
                backgroundDelegationRequested(query)
        ).toMap();
    }

    private Map<String, Object> explicitDelegationArguments(String query) {
        return explicitDelegationArguments(query, false, List.of());
    }

    private Map<String, Object> explicitDelegationArguments(String query, boolean parallel, List<String> targets) {
        return new AgentRuntimeExplicitDelegationArguments(
                query,
                approvalTtlSeconds(query),
                approver(query),
                runtimeHoldMs(query),
                backgroundDelegationRequested(query),
                parallel,
                targets
        ).toMap();
    }

    private boolean backgroundDelegationRequested(String query) {
        if (query == null || query.isBlank()) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return normalized.contains("background child")
                || normalized.contains("background result")
                || normalized.contains("late background")
                || normalized.contains("late result")
                || normalized.contains("result reentry")
                || normalized.contains("result re-entry")
                || normalized.contains("async delegate")
                || normalized.contains("async subagent");
    }

    private Integer approvalTtlSeconds(String query) {
        if (query == null || query.isBlank()) {
            return null;
        }
        Matcher matcher = APPROVAL_TTL_SECONDS_PATTERN.matcher(query);
        if (!matcher.find()) {
            return null;
        }
        String value = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(matcher.group(1), matcher.group(2));
        if (value == null) {
            return null;
        }
        try {
            int seconds = Integer.parseInt(value);
            return seconds > 0 ? seconds : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private String approver(String query) {
        if (query == null || query.isBlank()) {
            return null;
        }
        Matcher matcher = APPROVER_PATTERN.matcher(query);
        if (!matcher.find()) {
            return null;
        }
        String value = matcher.group(1);
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.replaceAll("[,;]+$", "").trim();
        return normalized.isBlank() ? null : normalized;
    }

    private Integer runtimeHoldMs(String query) {
        if (query == null || query.isBlank()) {
            return null;
        }
        Matcher matcher = RUNTIME_HOLD_MS_PATTERN.matcher(query);
        if (!matcher.find()) {
            return null;
        }
        try {
            int parsed = Integer.parseInt(matcher.group(1));
            return Math.max(0, Math.min(parsed, 5_000));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private boolean looksLikeExplicitRuntimeCall(String normalizedQuery) {
        return normalizedQuery.contains("target ")
                || normalizedQuery.contains("pipeline")
                || normalizedQuery.contains("call pipeline")
                || normalizedQuery.contains("call_pipeline")
                || isExplicitAgentCallRequest(normalizedQuery)
                || isExplicitDelegationRequest(normalizedQuery)
                || normalizedQuery.contains("use call")
                || normalizedQuery.contains("invoke")
                || isExplicitSessionSearchRequest(normalizedQuery)
                || isExplicitSkillViewRequest(normalizedQuery);
    }

    private String explicitSkillViewTarget(String query) {
        if (query == null || query.isBlank()) {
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

    private String explicitSessionSearchQuery(String query) {
        if (query == null || query.isBlank()) {
            return "";
        }
        Matcher matcher = EXPLICIT_SESSION_SEARCH_QUERY_PATTERN.matcher(query);
        String value = matcher.find() ? matcher.group(1) : query;
        value = SESSION_SEARCH_LIMIT_PATTERN.matcher(value).replaceAll("").trim();
        value = value.replaceFirst("(?i)^(?:query|запрос)\\s*[:=]?\\s*", "").trim();
        return value.isBlank() ? query.trim() : value;
    }

    private Integer explicitSessionSearchLimit(String query) {
        if (query == null || query.isBlank()) {
            return null;
        }
        Matcher matcher = SESSION_SEARCH_LIMIT_PATTERN.matcher(query);
        if (!matcher.find()) {
            return null;
        }
        try {
            int parsed = Integer.parseInt(matcher.group(1));
            return Math.max(1, Math.min(parsed, 10));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private AgentRuntimePlannerRepairException repair(String summary, Map<String, Object> details) {
        return new AgentRuntimePlannerRepairException(summary, details);
    }
}
