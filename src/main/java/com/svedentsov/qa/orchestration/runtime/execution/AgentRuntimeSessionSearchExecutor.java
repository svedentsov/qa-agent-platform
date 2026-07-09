package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentSessionMemoryVectorService;

import com.svedentsov.qa.orchestration.runtime.AgentSessionMemoryVectorMatch;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeSessionSearchArguments;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.orchestration.dto.MessageDto;
import reactor.core.publisher.Mono;

import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

/**
 * Исполняет возможность {@code SESSION_SEARCH}.
 *
 * <p>Класс инкапсулирует порядок поиска по истории сессии: сначала векторная
 * память, затем сохраненный семантический поиск, затем резервный поиск по последней истории и
 * только после этого request-local history. Это уменьшает ответственность
 * {@link CapabilityExecutionEngine} и оставляет контракт наблюдений прежним.</p>
 */
final class AgentRuntimeSessionSearchExecutor {

    private static final int MAX_SESSION_SEARCH_MATCH_CHARS = 700;
    private static final int MAX_PERSISTED_SESSION_SEARCH_MESSAGES = 100;

    private final ChatMessageRepository chatMessageRepository;
    private final AgentSessionMemoryVectorService sessionMemoryVectorService;

    AgentRuntimeSessionSearchExecutor(
            ChatMessageRepository chatMessageRepository,
            AgentSessionMemoryVectorService sessionMemoryVectorService
    ) {
        this.chatMessageRepository = chatMessageRepository;
        this.sessionMemoryVectorService = sessionMemoryVectorService;
    }

    Mono<AgentRuntimeObservation> execute(AgentRuntimeDecision decision, AgentRuntimeState state) {
        AgentRuntimeSessionSearchArguments arguments = AgentRuntimeSessionSearchArguments.from(
                decision,
                state == null || state.request() == null ? null : state.request().query()
        );
        String query = arguments.query();
        String role = arguments.role();
        int limit = arguments.limit();
        List<MessageDto> requestHistory = requestHistory(state);
        UUID sessionId = state == null || state.request() == null ? null : state.request().sessionId();
        if (chatMessageRepository != null && sessionId != null) {
            return executePersistedSessionSearch(query, role, limit, requestHistory, sessionId);
        }
        return Mono.just(executeSessionSearchInMemory(query, role, limit, requestHistory, "requestHistory", false));
    }

    private Mono<AgentRuntimeObservation> executePersistedSessionSearch(
            String query,
            String role,
            int limit,
            List<MessageDto> requestHistory,
            UUID sessionId
    ) {
        if (!hasText(query)) {
            return executeLatestPersistedSessionSearch(query, role, limit, requestHistory, sessionId, null);
        }
        return executeVectorSessionSearch(query, role, limit, sessionId)
                .flatMap(vectorMatches -> {
                    if (!vectorMatches.isEmpty()) {
                        return Mono.just(executeVectorSessionSearchObservation(query, role, limit, vectorMatches, null));
                    }
                    return executePersistedSemanticSessionSearch(query, role, limit, requestHistory, sessionId, null);
                })
                .onErrorResume(error -> executePersistedSemanticSessionSearch(
                        query,
                        role,
                        limit,
                        requestHistory,
                        sessionId,
                        "vector:" + error.getClass().getSimpleName()
                ));
    }

    private Mono<List<AgentSessionMemoryVectorMatch>> executeVectorSessionSearch(
            String query,
            String role,
            int limit,
            UUID sessionId
    ) {
        if (sessionMemoryVectorService == null) {
            return Mono.just(List.of());
        }
        return sessionMemoryVectorService.search(sessionId, query, role, limit);
    }

    private Mono<AgentRuntimeObservation> executePersistedSemanticSessionSearch(
            String query,
            String role,
            int limit,
            List<MessageDto> requestHistory,
            UUID sessionId,
            String fallbackReason
    ) {
        return chatMessageRepository.searchBySessionId(sessionId, query, MAX_PERSISTED_SESSION_SEARCH_MESSAGES)
                .map(this::persistedMessage)
                .filter(message -> message != null)
                .collectList()
                .flatMap(semanticHistory -> {
                    if (!semanticHistory.isEmpty()) {
                        return Mono.just(executeSessionSearchInMemory(
                                query,
                                role,
                                limit,
                                semanticHistory,
                                "databaseSemantic",
                                true,
                                fallbackReason
                        ));
                    }
                    return executeLatestPersistedSessionSearch(query, role, limit, requestHistory, sessionId, fallbackReason);
                })
                .onErrorResume(error -> executeLatestPersistedSessionSearch(
                        query,
                        role,
                        limit,
                        requestHistory,
                        sessionId,
                        appendFallbackReason(fallbackReason, "semantic:" + error.getClass().getSimpleName())
                ));
    }

    private Mono<AgentRuntimeObservation> executeLatestPersistedSessionSearch(
            String query,
            String role,
            int limit,
            List<MessageDto> requestHistory,
            UUID sessionId,
            String fallbackReason
    ) {
        return chatMessageRepository.findLatestBySessionId(sessionId, MAX_PERSISTED_SESSION_SEARCH_MESSAGES)
                .map(this::persistedMessage)
                .collectList()
                .map(this::chronological)
                .map(history -> history.isEmpty()
                        ? executeSessionSearchInMemory(query, role, limit, requestHistory, "requestHistory", false, fallbackReason)
                        : executeSessionSearchInMemory(query, role, limit, history, "database", true, fallbackReason))
                .onErrorResume(error -> Mono.just(executeSessionSearchInMemory(
                        query,
                        role,
                        limit,
                        requestHistory,
                        "requestHistory",
                        false,
                        AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                                fallbackReason,
                                "latest:" + error.getClass().getSimpleName()
                        )
                )));
    }

    private AgentRuntimeObservation executeSessionSearchInMemory(
            String query,
            String role,
            int limit,
            List<MessageDto> history,
            String source,
            boolean dbBacked
    ) {
        return executeSessionSearchInMemory(query, role, limit, history, source, dbBacked, null);
    }

    private AgentRuntimeObservation executeSessionSearchInMemory(
            String query,
            String role,
            int limit,
            List<MessageDto> history,
            String source,
            boolean dbBacked,
            String fallbackReason
    ) {
        if (history.isEmpty()) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("query", nullToEmpty(query));
            details.put("count", 0);
            details.put("totalMessages", 0);
            details.put("contentRedacted", true);
            details.put("source", source);
            details.put("dbBacked", dbBacked);
            putIfPresent(details, "fallbackReason", fallbackReason);
            return new AgentRuntimeObservation(
                    "SESSION_SEARCH",
                    AgentRuntimeObservation.Status.SUCCESS,
                    "Поиск по сессии не нашел сообщений: история пуста.",
                    details,
                    "tool",
                    "SESSION_SEARCH",
                    "Поиск по сессии нашел 0 совпадений. Содержимое скрыто из трассы.",
                    "Поиск по сессии не нашел сообщений, потому что история пуста."
            );
        }

        List<SessionSearchMatch> matches = sessionSearchMatches(history, query, role, limit);
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "query", emptyToNull(query));
        putIfPresent(details, "role", emptyToNull(role));
        details.put("limit", limit);
        details.put("count", matches.size());
        details.put("totalMessages", history.size());
        details.put("source", source);
        details.put("dbBacked", dbBacked);
        details.put("contentRedacted", true);
        putIfPresent(details, "fallbackReason", fallbackReason);
        details.put("matches", matches.stream().map(this::sessionSearchMatchDetails).toList());
        return new AgentRuntimeObservation(
                "SESSION_SEARCH",
                AgentRuntimeObservation.Status.SUCCESS,
                "Поиск по сессии нашел совпадений: " + matches.size() + ".",
                details,
                "tool",
                "SESSION_SEARCH",
                "Поиск по сессии нашел совпадений: " + matches.size() + ". Содержимое скрыто из трассы.",
                renderSessionSearchForPlanner(query, role, history.size(), matches)
        );
    }

    private AgentRuntimeObservation executeVectorSessionSearchObservation(
            String query,
            String role,
            int limit,
            List<AgentSessionMemoryVectorMatch> vectorMatches,
            String fallbackReason
    ) {
        List<SessionSearchMatch> matches = IntStream.range(0, vectorMatches.size())
                .mapToObj(index -> vectorSessionSearchMatch(index, vectorMatches.get(index)))
                .filter(match -> match != null)
                .limit(limit)
                .toList();
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "query", emptyToNull(query));
        putIfPresent(details, "role", emptyToNull(role));
        details.put("limit", limit);
        details.put("count", matches.size());
        details.put("totalMessages", vectorMatches.size());
        details.put("source", "databaseVector");
        details.put("dbBacked", true);
        details.put("vectorBacked", true);
        details.put("contentRedacted", true);
        putIfPresent(details, "fallbackReason", fallbackReason);
        details.put("matches", matches.stream().map(this::sessionSearchMatchDetails).toList());
        return new AgentRuntimeObservation(
                "SESSION_SEARCH",
                AgentRuntimeObservation.Status.SUCCESS,
                "Векторный поиск по сессии нашел совпадений: " + matches.size() + ".",
                details,
                "tool",
                "SESSION_SEARCH",
                "Векторный поиск по сессии нашел совпадений: " + matches.size() + ". Содержимое скрыто из трассы.",
                renderSessionSearchForPlanner(query, role, vectorMatches.size(), matches)
        );
    }

    private List<MessageDto> requestHistory(AgentRuntimeState state) {
        return state == null || state.request() == null || state.request().history() == null
                ? List.of()
                : state.request().history();
    }

    private MessageDto persistedMessage(ChatMessage message) {
        if (message == null) {
            return null;
        }
        String role = message.getRole() == null ? "UNKNOWN" : message.getRole().name();
        return new MessageDto(role, message.getContent());
    }

    private List<MessageDto> chronological(List<MessageDto> latestFirst) {
        if (latestFirst == null || latestFirst.isEmpty()) {
            return List.of();
        }
        List<MessageDto> chronological = new java.util.ArrayList<>(latestFirst.stream()
                .filter(message -> message != null)
                .toList());
        java.util.Collections.reverse(chronological);
        return chronological;
    }

    private List<SessionSearchMatch> sessionSearchMatches(
            List<MessageDto> history,
            String query,
            String role,
            int limit
    ) {
        List<String> tokens = sessionSearchTokens(query);
        boolean hasQuery = hasText(query);
        String normalizedRole = normalizeForSearch(role);
        return IntStream.range(0, history.size())
                .mapToObj(index -> sessionSearchMatch(index, history.get(index), tokens, hasQuery, normalizedRole))
                .filter(match -> match != null)
                .sorted(Comparator
                        .comparingInt(SessionSearchMatch::score)
                        .reversed()
                        .thenComparing(Comparator.comparingInt(SessionSearchMatch::index).reversed()))
                .limit(limit)
                .toList();
    }

    private SessionSearchMatch sessionSearchMatch(
            int index,
            MessageDto message,
            List<String> tokens,
            boolean hasQuery,
            String normalizedRole
    ) {
        if (message == null || !hasText(message.content())) {
            return null;
        }
        String role = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(message.type(), "UNKNOWN");
        if (hasText(normalizedRole) && !normalizeForSearch(role).equals(normalizedRole)) {
            return null;
        }
        int score = hasQuery ? sessionSearchScore(message.content(), tokens, normalizeForSearch(message.content())) : 1;
        if (score <= 0) {
            return null;
        }
        String content = message.content().trim();
        return new SessionSearchMatch(
                index,
                role,
                truncateText(content, MAX_SESSION_SEARCH_MATCH_CHARS),
                score,
                content.length() > MAX_SESSION_SEARCH_MATCH_CHARS
        );
    }

    private SessionSearchMatch vectorSessionSearchMatch(int rank, AgentSessionMemoryVectorMatch match) {
        if (match == null || !hasText(match.content())) {
            return null;
        }
        String content = match.content().trim();
        double semanticScore = Math.max(0.0d, match.score());
        return new SessionSearchMatch(
                rank,
                AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(match.role(), "UNKNOWN"),
                truncateText(content, MAX_SESSION_SEARCH_MATCH_CHARS),
                Math.max(1, (int) Math.round(semanticScore * 1000)),
                content.length() > MAX_SESSION_SEARCH_MATCH_CHARS,
                emptyToNull(match.messageId()),
                emptyToNull(match.documentId()),
                semanticScore
        );
    }

    private List<String> sessionSearchTokens(String query) {
        if (!hasText(query)) {
            return List.of();
        }
        return Arrays.stream(normalizeForSearch(query).split("[^\\p{L}\\p{N}_-]+"))
                .filter(this::hasText)
                .filter(token -> token.length() >= 2)
                .distinct()
                .limit(12)
                .toList();
    }

    private int sessionSearchScore(String content, List<String> tokens, String normalizedContent) {
        if (!hasText(content)) {
            return 0;
        }
        if (tokens == null || tokens.isEmpty()) {
            return 1;
        }
        int score = 0;
        for (String token : tokens) {
            if (normalizedContent.contains(token)) {
                score += Math.max(1, Math.min(5, token.length()));
            }
        }
        return score;
    }

    private Map<String, Object> sessionSearchMatchDetails(SessionSearchMatch match) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("index", match.index());
        details.put("role", match.role());
        details.put("score", match.score());
        details.put("contentChars", length(match.content()));
        details.put("contentRedacted", true);
        details.put("truncated", match.truncated());
        putIfPresent(details, "messageId", match.messageId());
        putIfPresent(details, "documentId", match.documentId());
        if (match.semanticScore() != null) {
            details.put("semanticScore", round3(match.semanticScore()));
        }
        return details;
    }

    private String renderSessionSearchForPlanner(
            String query,
            String role,
            int totalMessages,
            List<SessionSearchMatch> matches
    ) {
        StringBuilder builder = new StringBuilder();
        builder.append("Результаты поиска по сессии - дополнительный контекст, а не источник истины.\n");
        appendLine(builder, "Запрос", query);
        appendLine(builder, "Фильтр роли", role);
        builder.append("Проверено сообщений: ").append(totalMessages).append('\n');
        builder.append("Совпадений: ").append(matches.size()).append("\n\n");
        if (matches.isEmpty()) {
            builder.append("Совпадающие сообщения сессии не найдены.");
            return builder.toString().trim();
        }
        for (int index = 0; index < matches.size(); index++) {
            SessionSearchMatch match = matches.get(index);
            builder.append(index + 1)
                    .append(". [")
                    .append(match.semanticScore() == null ? "индекс истории " : "векторный ранг ")
                    .append(match.index())
                    .append(", ")
                    .append(match.role())
                    .append(", оценка ")
                    .append(match.score());
            if (match.semanticScore() != null) {
                builder.append(", семантическая оценка ").append(round3(match.semanticScore()));
            }
            builder.append("]\n")
                    .append(match.content());
            if (match.truncated()) {
                builder.append("\n[содержимое обрезано]");
            }
            if (index < matches.size() - 1) {
                builder.append("\n\n");
            }
        }
        return builder.toString().trim();
    }

    private void appendLine(StringBuilder builder, String label, String value) {
        if (hasText(value)) {
            builder.append(label).append(": ").append(value.trim()).append('\n');
        }
    }

    private int length(String value) {
        return value == null ? 0 : value.length();
    }

    private String truncateText(String value, int maxChars) {
        if (value == null) {
            return "";
        }
        if (value.length() <= maxChars) {
            return value;
        }
        return value.substring(0, Math.max(0, maxChars - 1)).trim() + "...";
    }

    private void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }

    private String appendFallbackReason(String existing, String next) {
        if (!hasText(existing)) {
            return next;
        }
        if (!hasText(next)) {
            return existing;
        }
        return existing + "," + next;
    }

    private String emptyToNull(String value) {
        return hasText(value) ? value : null;
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private String normalizeForSearch(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).trim();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private double round3(double value) {
        return Math.round(value * 1000.0d) / 1000.0d;
    }

    /**
     * Хранит компактный набор данных Session Search Match, передаваемый внутри контура исполнения возможностей agent runtime.
     */
    private record SessionSearchMatch(
            int index,
            String role,
            String content,
            int score,
            boolean truncated,
            String messageId,
            String documentId,
            Double semanticScore
    ) {
        private SessionSearchMatch(
                int index,
                String role,
                String content,
                int score,
                boolean truncated
        ) {
            this(index, role, content, score, truncated, null, null, null);
        }
    }
}
