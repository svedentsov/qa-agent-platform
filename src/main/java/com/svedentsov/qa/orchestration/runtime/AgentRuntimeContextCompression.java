package com.svedentsov.qa.orchestration.runtime;

import java.util.List;

/**
 * Детерминированный результат локального сжатия истории для контекста агентского режима.
 *
 * <p>Запись показывает, сколько сообщений сохранено или опущено, общий размер и сводку, но не
 * заменяет исходную историю: планировщик получает ее как вспомогательный снимок только для чтения.</p>
 */
public record AgentRuntimeContextCompression(
        boolean compressed,
        int originalMessageCount,
        int retainedMessageCount,
        int omittedMessageCount,
        int originalCharCount,
        int summaryCharCount,
        String summary,
        List<AgentRuntimeMessageSummary> retainedMessages
) {

    public AgentRuntimeContextCompression {
        summary = summary == null ? "" : summary.trim();
        retainedMessages = List.copyOf(retainedMessages == null ? List.of() : retainedMessages);
    }

    public static AgentRuntimeContextCompression empty() {
        return new AgentRuntimeContextCompression(false, 0, 0, 0, 0, 0, "", List.of());
    }
}
