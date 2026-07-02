package com.svedentsov.qa.orchestration.runtime;

import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Детерминированный резервный планировщик агентской среды.
 *
 * <p>Класс нужен как обязательная страховка, когда нативный для модели планировщик
 * выключен, недоступен или не смог вернуть валидное решение. Он распознает
 * только ограниченный набор явных пользовательских команд: поиск по сессии,
 * просмотр навыка, прямой вызов агента, делегирование и RAG. Новые сложные
 * сценарии должны добавляться в нативный для модели планировщик или отдельные политики разбора,
 * а не раздувать этот резервный планировщик.</p>
 */
@Service
public class DefaultAgentRuntimePlanner implements AgentRuntimePlanner {

    private static final Pattern EXPLICIT_SESSION_SEARCH_QUERY_PATTERN = Pattern.compile(
            "(?:\\b(?:session_search|session search)\\b|поиск по сессии)(?:\\s+(?:query|for|запрос|для|q))?\\s*[:=]?\\s*(.+)$",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL
    );
    private static final Pattern SESSION_SEARCH_LIMIT_PATTERN = Pattern.compile(
            "\\blimit\\s*[:=]?\\s*(\\d{1,2})\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern IDENTIFIER_TOKEN_PATTERN = Pattern.compile("\\b[A-Za-z][A-Za-z0-9]+(?:[-_][A-Za-z0-9]+)+\\b");

    private final DefaultAgentRuntimeTargetResolver targetResolver;

    public DefaultAgentRuntimePlanner() {
        this(new DefaultAgentRuntimeTargetResolver());
    }

    DefaultAgentRuntimePlanner(DefaultAgentRuntimeTargetResolver targetResolver) {
        this.targetResolver = targetResolver;
    }

    @Override
    public Mono<AgentRuntimeDecision> decide(AgentRuntimeState state) {
        if (state == null || state.request() == null) {
            return Mono.just(AgentRuntimeDecision.fallback("Состояние агентского режима неполное."));
        }
        String query = state.request().query();
        if (!state.observations().isEmpty()) {
            AgentRuntimeObservation observation = state.observations().getLast();
            if (isExplicitSessionSearchRequest(query)
                    && AgentRuntimeObservationAnswerFormatter.isSessionSearchObservation(observation)) {
                AgentRuntimeDecision answer = AgentRuntimeObservationAnswerFormatter.explicitSessionSearchAnswer(observation);
                if (answer != null) {
                    return Mono.just(answer);
                }
            }
            if (isExplicitSkillViewRequest(query)
                    && AgentRuntimeObservationAnswerFormatter.isSkillViewObservation(observation)) {
                AgentRuntimeDecision answer = AgentRuntimeObservationAnswerFormatter.explicitSkillViewAnswer(observation);
                if (answer != null) {
                    return Mono.just(answer);
                }
            }
            return Mono.just(AgentRuntimeObservationAnswerFormatter.finalAnswer(observation));
        }

        if (isExplicitSessionSearchRequest(query) && !targetResolver.isExplicitAgentCallRequest(query)) {
            return Mono.just(AgentRuntimeDecision.sessionSearch(
                    explicitSessionSearchArguments(query),
                    "Пользователь явно запросил поиск по сессии."
            ));
        }

        if (isExplicitSkillViewRequest(query)) {
            Optional<String> skillTarget = targetResolver.explicitSkillTarget(state, query);
            if (skillTarget.isPresent()) {
                return Mono.just(AgentRuntimeDecision.skillView(
                        skillTarget.get(),
                        explicitSkillViewArguments(query),
                        "Пользователь явно запросил просмотр навыка."
                ));
            }
        }

        List<String> explicitAgents = targetResolver.explicitAgentTargets(state);
        if (isExplicitParallelDelegationRequest(query) && explicitAgents.size() > 1) {
            return Mono.just(AgentRuntimeDecision.delegateTask(
                    explicitAgents.getFirst(),
                    new AgentRuntimeExplicitDelegationArguments(
                            safeQuery(state),
                            null,
                            null,
                            null,
                            false,
                            true,
                            explicitAgents
                    ).toMap(),
                    "Пользователь явно выбрал параллельное делегирование подагентам."
            ));
        }

        Optional<String> explicitAgent = explicitAgents.stream().findFirst();
        if (explicitAgent.isPresent()) {
            if (isExplicitDelegationRequest(query)
                    && !targetResolver.isExplicitAgentCallRequest(query)) {
                return Mono.just(AgentRuntimeDecision.delegateTask(
                        explicitAgent.get(),
                        new AgentRuntimeExplicitDelegationArguments(
                                safeQuery(state),
                                null,
                                null,
                                null,
                                backgroundDelegationRequested(query),
                                false,
                                List.of()
                        ).toMap(),
                        "Пользователь явно выбрал делегирование подагенту."
                ));
            }
            return Mono.just(AgentRuntimeDecision.callAgent(
                    explicitAgent.get(),
                    AgentRuntimeQueryArguments.fromQuery(safeQuery(state)).toMap(),
                    "Пользователь явно выбрал вызов агента."
            ));
        }

        if (isExplicitSessionSearchRequest(query)) {
            return Mono.just(AgentRuntimeDecision.sessionSearch(
                    explicitSessionSearchArguments(query),
                    "Пользователь явно запросил поиск по сессии."
            ));
        }

        if (isKnowledgeLookupRequest(query)) {
            return Mono.just(AgentRuntimeDecision.callRag(
                    AgentRuntimeRagRequestArguments.queryOnly(safeQuery(state)).toMap(),
                    "Запрос пользователя требует извлечения доказательств из базы знаний или индексированных источников."
            ));
        }

        return Mono.just(AgentRuntimeDecision.fallback(
                "Явный исполняемый агент платформы не выбран; используется существующий планировщик сценариев."
        ));
    }

    private String safeQuery(AgentRuntimeState state) {
        String query = state.request().query();
        return query == null ? "" : query;
    }

    private boolean isExplicitSessionSearchRequest(String query) {
        if (!hasText(query)) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return normalized.contains("session_search")
                || normalized.contains("session search")
                || normalized.contains("поиск по сессии");
    }

    private boolean isExplicitSkillViewRequest(String query) {
        if (!hasText(query)) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return normalized.contains("skill_view")
                || normalized.contains("skill view")
                || normalized.contains("просмотр навыка");
    }

    private boolean isExplicitDelegationRequest(String query) {
        if (!hasText(query)) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return normalized.contains("delegate_task")
                || normalized.contains("delegate task")
                || normalized.contains("delegation")
                || normalized.contains("delegated subagent")
                || normalized.contains("subagent");
    }

    private boolean backgroundDelegationRequested(String query) {
        if (!hasText(query)) {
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

    private boolean isExplicitParallelDelegationRequest(String query) {
        if (!hasText(query) || !isExplicitDelegationRequest(query)) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return normalized.contains("parallel delegate")
                || normalized.contains("parallel delegation")
                || normalized.contains("parallel subagent")
                || normalized.contains("parallel children")
                || normalized.contains("fan out")
                || normalized.contains("fan-out");
    }

    private Map<String, Object> explicitSkillViewArguments(String query) {
        return new AgentRuntimeExplicitSkillViewArguments(targetResolver.explicitSkillViewTarget(query)).toMap();
    }

    private Map<String, Object> explicitSessionSearchArguments(String query) {
        return new AgentRuntimeExplicitSessionSearchArguments(
                explicitSessionSearchQuery(query),
                explicitSessionSearchLimit(query)
        ).toMap();
    }

    private String explicitSessionSearchQuery(String query) {
        if (!hasText(query)) {
            return "";
        }
        Matcher matcher = EXPLICIT_SESSION_SEARCH_QUERY_PATTERN.matcher(query);
        String value = matcher.find() ? matcher.group(1) : query;
        value = SESSION_SEARCH_LIMIT_PATTERN.matcher(value).replaceAll("").trim();
        value = value.replaceFirst("(?i)^(?:query|запрос)\\s*[:=]?\\s*", "").trim();
        return value.isBlank() ? query.trim() : value;
    }

    private Integer explicitSessionSearchLimit(String query) {
        if (!hasText(query)) {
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

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private boolean isKnowledgeLookupRequest(String query) {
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
}
