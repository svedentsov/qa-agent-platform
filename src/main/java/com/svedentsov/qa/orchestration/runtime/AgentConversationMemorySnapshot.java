package com.svedentsov.qa.orchestration.runtime;

import java.util.List;

/**
 * Снимок недавней разговорной памяти только для чтения в рамках одного агентского хода.
 *
 * <p>Снимок содержит локальную сводку, короткие предпросмотры недавних сообщений и открытые цели,
 * но не является долговременной памятью и не должен записываться обратно без отдельного предложения изменения.</p>
 */
public record AgentConversationMemorySnapshot(
        String summary,
        int messageCount,
        boolean truncated,
        List<AgentRuntimeMessageSummary> recentMessages,
        List<String> openGoals
) {

    public AgentConversationMemorySnapshot {
        summary = summary == null ? "" : summary.trim();
        recentMessages = List.copyOf(recentMessages == null ? List.of() : recentMessages);
        openGoals = List.copyOf(openGoals == null ? List.of() : openGoals);
    }

    public static AgentConversationMemorySnapshot empty() {
        return new AgentConversationMemorySnapshot("", 0, false, List.of(), List.of());
    }
}
