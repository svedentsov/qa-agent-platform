package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Локальные детерминированные правила планировщика агентской среды.
 *
 * <p>Эта политика закрывает случаи, где безопаснее не спрашивать языковую модель:
 * явные команды пользователя, финализация успешных наблюдений, RAG-защита
 * для запросов к базе знаний и маршрутизация делегированных агентских сред.</p>
 */
final class AgentRuntimeDeterministicDecisionPolicy {

    private static final Pattern FINAL_ANSWER_INCLUDE_PATTERN = Pattern.compile(
            "final\\s+answer\\s+must\\s+include\\s+([^\\s.,;]+)(?:\\s+and\\s+say\\s+(.+?))?\\.?$",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern IDENTIFIER_TOKEN_PATTERN = Pattern.compile("\\b[A-Za-z][A-Za-z0-9]+(?:[-_][A-Za-z0-9]+)+\\b");

    private final AgentRuntimePlannerCapabilityLookup capabilityLookup;
    private final AgentRuntimeExplicitCommandParser explicitCommandParser;

    AgentRuntimeDeterministicDecisionPolicy(
            AgentRuntimePlannerCapabilityLookup capabilityLookup,
            AgentRuntimeExplicitCommandParser explicitCommandParser
    ) {
        this.capabilityLookup = capabilityLookup;
        this.explicitCommandParser = explicitCommandParser;
    }

    AgentRuntimeDecision slashMentionDecision(AgentRuntimeState state) {
        if (state == null
                || state.request() == null
                || state.iteration() != 0
                || state.observations() == null
                || !state.observations().isEmpty()
                || state.catalog() == null) {
            return null;
        }
        String query = state.request().query();
        if (query == null || !query.trim().startsWith("/")) {
            return null;
        }
        List<String> targets = executableMentionTargets(state);
        String target = targets.isEmpty()
                ? executableSlashCommandTarget(state, query)
                : targets.getFirst();
        if (!hasText(target)) {
            return null;
        }
        return AgentRuntimeDecision.callAgent(
                target,
                AgentRuntimeCallAgentArguments.slashMention(query).toMap(),
                "Пользователь явно выбрал агента упоминанием через косую черту."
        );
    }

    AgentRuntimeDecision knowledgeLookupDecision(AgentRuntimeState state) {
        if (state == null
                || state.request() == null
                || state.iteration() != 0
                || state.observations() == null
                || !state.observations().isEmpty()) {
            return null;
        }
        String query = state.request().query();
        if (explicitCommandParser.isExplicitAgentCallRequest(query)) {
            return null;
        }
        if (!requiresKnowledgeEvidence(query)) {
            return null;
        }
        return AgentRuntimeDecision.callRag(
                AgentRuntimeRagRequestArguments.queryOnly(query).toMap(),
                "Запрос пользователя требует извлечения доказательств из базы знаний или индексированных источников."
        );
    }

    AgentRuntimeDecision ragObservationAnswer(AgentRuntimeState state) {
        if (state == null
                || state.request() == null
                || state.observations() == null
                || state.observations().isEmpty()
                || !requiresKnowledgeEvidence(state.request().query())) {
            return null;
        }
        AgentRuntimeObservation latest = state.observations().getLast();
        if (latest == null
                || !"CALL_RAG".equals(latest.capabilityName())
                || latest.status() == AgentRuntimeObservation.Status.PENDING_APPROVAL) {
            return null;
        }
        String content = AgentRuntimeObservationAnswerFormatter.plannerVisibleContent(latest);
        return hasText(content) ? AgentRuntimeDecision.finalAnswer(content) : null;
    }

    AgentRuntimeDecision slashMentionAgentAnswer(AgentRuntimeState state) {
        if (state == null
                || state.request() == null
                || state.observations() == null
                || state.observations().isEmpty()
                || state.catalog() == null
                || !isSlashMentionQuery(state.request().query())) {
            return null;
        }
        AgentRuntimeObservation latest = state.observations().getLast();
        if (latest == null || latest.status() == AgentRuntimeObservation.Status.PENDING_APPROVAL) {
            return null;
        }
        List<String> targets = executableMentionTargets(state);
        String slashTarget = executableSlashCommandTarget(state, state.request().query());
        boolean matchesMention = !targets.isEmpty() && targets.contains(latest.capabilityName());
        boolean matchesSlashCommand = hasText(slashTarget) && slashTarget.equals(latest.capabilityName());
        if (!matchesMention && !matchesSlashCommand) {
            return null;
        }
        String content = AgentRuntimeObservationAnswerFormatter.plannerVisibleContent(latest);
        if (!hasText(content)) {
            return null;
        }
        return AgentRuntimeDecision.finalAnswer(content);
    }

    AgentRuntimeDecision delegatedAgentObservationAnswer(AgentRuntimeState state) {
        if (state == null
                || state.observations() == null
                || state.observations().isEmpty()
                || !isDelegatedRuntime(state)) {
            return null;
        }
        AgentRuntimeObservation latest = state.observations().getLast();
        if (latest == null
                || latest.status() != AgentRuntimeObservation.Status.SUCCESS
                || !delegatedObservationMatchesTarget(state, latest)) {
            return null;
        }
        String content = AgentRuntimeObservationAnswerFormatter.plannerVisibleContent(latest);
        return hasText(content) ? AgentRuntimeDecision.finalAnswer(content) : null;
    }

    AgentRuntimeDecision delegatedMentionDecision(AgentRuntimeState state) {
        if (state == null
                || state.request() == null
                || state.iteration() != 0
                || state.observations() == null
                || !state.observations().isEmpty()
                || !isDelegatedRuntime(state)) {
            return null;
        }
        List<String> targets = executableMentionTargets(state);
        String target = targets.size() == 1 ? targets.getFirst() : delegatedRuntimeContextTarget(state);
        if (!hasText(target)) {
            return null;
        }
        return AgentRuntimeDecision.callAgent(
                target,
                AgentRuntimeCallAgentArguments
                        .delegatedMention(state.request().query(), delegatedRuntimeSubtask(state))
                        .toMap(),
                "Делегированная дочерняя среда выполнения получила явный целевой агент."
        );
    }

    AgentRuntimeDecision explicitDelegationAnswer(AgentRuntimeState state) {
        if (state == null
                || state.request() == null
                || state.observations() == null
                || state.observations().isEmpty()
                || explicitCommandParser.isExplicitAgentCallRequest(state.request().query())
                || !explicitCommandParser.isExplicitDelegationRequest(state.request().query())) {
            return null;
        }
        AgentRuntimeObservation latest = state.observations().getLast();
        if (latest == null || latest.capabilityName() == null) {
            return null;
        }
        String capabilityName = latest.capabilityName();
        if (!capabilityName.startsWith("subagent:") && !"DELEGATE_TASK".equals(capabilityName)) {
            return null;
        }
        String content = AgentRuntimeObservationAnswerFormatter.userVisibleContent(latest);
        if (!hasText(content)) {
            return null;
        }
        if (AgentRuntimeDecisionArgumentsSnapshot.booleanValueOf(latest.details().get("background"))) {
            return AgentRuntimeDecision.finalAnswer(content);
        }
        return AgentRuntimeDecision.finalAnswer("Результат делегированного подагента:\n" + content);
    }

    AgentRuntimeDecision explicitAgentCallAnswer(AgentRuntimeState state) {
        if (state == null
                || state.request() == null
                || state.observations() == null
                || state.observations().isEmpty()
                || !explicitCommandParser.isExplicitAgentCallRequest(state.request().query())) {
            return null;
        }
        AgentRuntimeObservation latest = state.observations().getLast();
        if (latest == null || latest.status() == AgentRuntimeObservation.Status.PENDING_APPROVAL) {
            return null;
        }
        String content = AgentRuntimeObservationAnswerFormatter.plannerVisibleContent(latest);
        if (!hasText(content)) {
            return null;
        }
        return AgentRuntimeDecision.finalAnswer(content);
    }

    AgentRuntimeDecision runtimeControlDecision(AgentRuntimeState state) {
        if (state == null || state.observations() == null || state.observations().isEmpty()) {
            return null;
        }
        AgentRuntimeObservation latest = state.observations().getLast();
        if (latest == null
                || !"RUNTIME_CONTROL".equals(latest.capabilityName())
                || latest.details() == null
                || !"STEER".equalsIgnoreCase(AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(latest.details().get("type")))) {
            return null;
        }
        String instruction = runtimeControlInstruction(latest.plannerMessageContent());
        if (!hasText(instruction) || !looksLikeFinalAnswerInstruction(instruction)) {
            return null;
        }
        return AgentRuntimeDecision.finalAnswer(steeredFinalAnswer(instruction));
    }

    AgentRuntimeDecision explicitSessionSearchAnswer(AgentRuntimeState state) {
        if (state == null
                || state.request() == null
                || state.observations() == null
                || state.observations().isEmpty()
                || !explicitCommandParser.isExplicitSessionSearchRequest(state.request().query())) {
            return null;
        }
        AgentRuntimeObservation latest = state.observations().getLast();
        if (latest == null || !"SESSION_SEARCH".equals(latest.capabilityName())) {
            return null;
        }
        return AgentRuntimeObservationAnswerFormatter.explicitSessionSearchAnswer(latest);
    }

    AgentRuntimeDecision explicitSkillViewAnswer(AgentRuntimeState state) {
        if (state == null
                || state.request() == null
                || state.observations() == null
                || state.observations().isEmpty()
                || !explicitCommandParser.isExplicitSkillViewRequest(state.request().query())) {
            return null;
        }
        AgentRuntimeObservation latest = state.observations().getLast();
        if (latest == null || !"SKILL_VIEW".equals(latest.capabilityName())) {
            return null;
        }
        return AgentRuntimeObservationAnswerFormatter.explicitSkillViewAnswer(latest);
    }

    private String mentionTargetName(AgentInvocationDto mention) {
        if (mention == null) {
            return null;
        }
        if (hasText(mention.id())) {
            return mention.id().trim();
        }
        if (hasText(mention.name())) {
            return mention.name().trim();
        }
        return null;
    }

    private boolean requiresKnowledgeEvidence(String query) {
        if (!hasText(query)) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return normalized.contains("rag_fast_index_marker")
                || (containsAny(normalized, "что содержит", "содержимое", "что внутри", "покажи содержимое")
                && containsAny(normalized, "файл", "документ", "страниц", "источник", "база знаний", "rag"))
                || (IDENTIFIER_TOKEN_PATTERN.matcher(query).find()
                && containsAny(normalized, "содерж", "файл", "документ", "страниц", "источник"));
    }

    private boolean delegatedObservationMatchesTarget(AgentRuntimeState state, AgentRuntimeObservation observation) {
        String target = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                delegatedRuntimeContextTarget(state),
                observation == null ? null : observation.capabilityName()
        );
        if (!hasText(target) || observation == null || !hasText(observation.capabilityName())) {
            return false;
        }
        return target.equals(observation.capabilityName())
                || ("subagent:" + target).equals(observation.capabilityName());
    }

    private boolean isSlashMentionQuery(String query) {
        return query != null && query.trim().startsWith("/");
    }

    private String executableSlashCommandTarget(AgentRuntimeState state, String query) {
        if (state == null || state.catalog() == null) {
            return null;
        }
        String target = slashCommandTarget(query);
        if (!hasText(target) || !capabilityLookup.executableAgent(state.catalog(), target)) {
            return null;
        }
        return target;
    }

    private String slashCommandTarget(String query) {
        if (!isSlashMentionQuery(query)) {
            return null;
        }
        String trimmed = query.trim();
        int index = 1;
        while (index < trimmed.length() && !Character.isWhitespace(trimmed.charAt(index))) {
            index++;
        }
        String target = trimmed.substring(1, index).trim();
        return target.isBlank() ? null : target;
    }

    private List<String> executableMentionTargets(AgentRuntimeState state) {
        if (state == null
                || state.request() == null
                || state.request().agentMentions() == null
                || state.catalog() == null) {
            return List.of();
        }
        return mentionTargets(state).stream()
                .filter(target -> capabilityLookup.executableAgent(state.catalog(), target))
                .toList();
    }

    private List<String> mentionTargets(AgentRuntimeState state) {
        if (state == null
                || state.request() == null
                || state.request().agentMentions() == null) {
            return List.of();
        }
        return state.request().agentMentions().stream()
                .filter(mention -> mention != null)
                .map(this::mentionTargetName)
                .filter(this::hasText)
                .toList();
    }

    private String delegatedRuntimeContextTarget(AgentRuntimeState state) {
        if (state == null || state.context() == null || state.context().payload() == null) {
            return null;
        }
        Object target = state.context().payload().get("subagentTarget");
        if (hasText(stringValue(target))) {
            return stringValue(target).trim();
        }
        List<String> mentions = mentionTargets(state);
        return mentions.size() == 1 ? mentions.getFirst() : null;
    }

    private String delegatedRuntimeSubtask(AgentRuntimeState state) {
        if (state == null || state.context() == null || state.context().payload() == null) {
            return null;
        }
        return stringValue(state.context().payload().get("subtask"));
    }

    private boolean isDelegatedRuntime(AgentRuntimeState state) {
        return AgentRuntimeDelegationDepth.isDelegatedRuntime(state);
    }

    private String runtimeControlInstruction(String plannerMessageContent) {
        if (plannerMessageContent == null || plannerMessageContent.isBlank()) {
            return null;
        }
        String marker = "User instruction:";
        int index = plannerMessageContent.indexOf(marker);
        if (index < 0) {
            return null;
        }
        String instruction = plannerMessageContent.substring(index + marker.length()).trim();
        return instruction.isBlank() ? null : instruction;
    }

    private boolean looksLikeFinalAnswerInstruction(String instruction) {
        String normalized = instruction.toLowerCase(Locale.ROOT);
        return normalized.contains("final answer")
                || normalized.contains("answer now")
                || normalized.contains("ответь")
                || normalized.contains("финаль");
    }

    private String steeredFinalAnswer(String instruction) {
        Matcher matcher = FINAL_ANSWER_INCLUDE_PATTERN.matcher(instruction);
        if (matcher.find()) {
            String token = matcher.group(1);
            String suffix = matcher.group(2);
            if (hasText(suffix)) {
                return token + "\n\n" + trimTrailingSentence(suffix);
            }
            return token;
        }
        return "Уточняющая инструкция агентского режима применена. " + instruction;
    }

    private String trimTrailingSentence(String value) {
        if (value == null) {
            return "";
        }
        return value.replaceAll("\\s*[.]+$", "").trim();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private boolean containsAny(String value, String... needles) {
        if (value == null || needles == null) {
            return false;
        }
        for (String needle : needles) {
            if (needle != null && value.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private String stringValue(Object value) {
        return normalized(AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value));
    }

    private String normalized(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
