package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.dto.MessageDto;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Формирует краткий снимок памяти текущего диалога из последних сообщений.
 *
 * <p>Сервис не пишет долговременную память и не делает семантический поиск; он только готовит
 * локальный снимок сводки и открытых целей только для чтения для одного хода агентского режима.</p>
 */
@Component
public class AgentConversationMemoryService {

    private static final int MAX_RECENT_MESSAGES = 8;
    private static final int MAX_MESSAGE_CHARS = 280;
    private static final int MAX_SUMMARY_CHARS = 1_400;

    public AgentConversationMemorySnapshot snapshot(UniversalRequest request) {
        if (request == null || request.history() == null || request.history().isEmpty()) {
            return AgentConversationMemorySnapshot.empty();
        }
        List<MessageDto> history = request.history();
        int skip = Math.max(0, history.size() - MAX_RECENT_MESSAGES);
        List<AgentRuntimeMessageSummary> recentMessages = history.stream()
                .skip(skip)
                .filter(message -> message != null && hasText(message.content()))
                .map(message -> AgentRuntimeMessageSummary.from(message, MAX_MESSAGE_CHARS))
                .toList();
        String summary = truncate(String.join("\n", recentMessages.stream()
                .map(AgentRuntimeMessageSummary::summaryLine)
                .toList()), MAX_SUMMARY_CHARS);
        return new AgentConversationMemorySnapshot(
                summary,
                history.size(),
                skip > 0 || recentMessages.stream().anyMatch(AgentRuntimeMessageSummary::truncated),
                recentMessages,
                openGoals(history)
        );
    }

    private List<String> openGoals(List<MessageDto> history) {
        return history.stream()
                .filter(message -> message != null && hasText(message.content()))
                .filter(message -> message.type() != null && message.type().equalsIgnoreCase("USER"))
                .map(message -> truncate(message.content(), MAX_MESSAGE_CHARS))
                .skip(Math.max(0, userMessageCount(history) - 3))
                .toList();
    }

    private long userMessageCount(List<MessageDto> history) {
        return history.stream()
                .filter(message -> message != null && message.type() != null && message.type().equalsIgnoreCase("USER"))
                .count();
    }

    private String truncate(String value, int maxChars) {
        if (value == null || value.length() <= maxChars) {
            return value == null ? "" : value;
        }
        return value.substring(0, Math.max(0, maxChars - 1)).trim() + "...";
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
