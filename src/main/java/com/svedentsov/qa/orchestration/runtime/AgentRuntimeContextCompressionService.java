package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.dto.MessageDto;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Создает компактный снимок длинной истории диалога только для чтения для агентского режима.
 *
 * <p>Сжатие не переписывает исходную историю и не делает суммаризацию языковой моделью: сервис строит
 * детерминированную локальную сводку, ограниченную по числу сообщений и длине текста.</p>
 */
@Component
public class AgentRuntimeContextCompressionService {

    private static final int MAX_RETAINED_MESSAGES = 8;
    private static final int MAX_MESSAGE_CHARS = 360;
    private static final int MAX_SUMMARY_CHARS = 1_800;
    private static final int SOFT_CONTEXT_CHARS = 6_000;

    public AgentRuntimeContextCompression compress(UniversalRequest request) {
        if (request == null || request.history() == null || request.history().isEmpty()) {
            return AgentRuntimeContextCompression.empty();
        }
        List<MessageDto> history = request.history().stream()
                .filter(message -> message != null && hasText(message.content()))
                .toList();
        if (history.isEmpty()) {
            return AgentRuntimeContextCompression.empty();
        }

        int originalCharCount = history.stream().mapToInt(message -> length(message.content())).sum();
        int retainedStart = Math.max(0, history.size() - MAX_RETAINED_MESSAGES);
        List<MessageDto> retained = history.stream().skip(retainedStart).toList();
        List<MessageDto> omitted = history.stream().limit(retainedStart).toList();
        boolean compressed = !omitted.isEmpty() || originalCharCount > SOFT_CONTEXT_CHARS;
        String summary = compressed ? summarize(omitted.isEmpty() ? history : omitted) : "";
        List<AgentRuntimeMessageSummary> retainedMessages = retained.stream()
                .map(message -> AgentRuntimeMessageSummary.from(message, MAX_MESSAGE_CHARS, "UNKNOWN"))
                .toList();

        return new AgentRuntimeContextCompression(
                compressed,
                history.size(),
                retainedMessages.size(),
                Math.max(0, history.size() - retainedMessages.size()),
                originalCharCount,
                summary.length(),
                summary,
                retainedMessages
        );
    }

    private String summarize(List<MessageDto> messages) {
        if (messages == null || messages.isEmpty()) {
            return "";
        }
        String joined = String.join("\n", messages.stream()
                .map(message -> AgentRuntimeMessageSummary.from(message, MAX_MESSAGE_CHARS, "UNKNOWN").summaryLine())
                .toList());
        return truncate(joined, MAX_SUMMARY_CHARS);
    }

    private String truncate(String value, int maxChars) {
        if (value == null || value.length() <= maxChars) {
            return value == null ? "" : value;
        }
        return value.substring(0, Math.max(0, maxChars - 1)).trim() + "...";
    }

    private int length(String value) {
        return value == null ? 0 : value.length();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
