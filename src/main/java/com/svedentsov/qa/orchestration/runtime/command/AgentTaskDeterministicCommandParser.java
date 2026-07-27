package com.svedentsov.qa.orchestration.runtime.command;

import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.regex.Pattern;

@Component
final class AgentTaskDeterministicCommandParser extends MultilingualCommandParserSupport {

    private static final Pattern URL_ID = Pattern.compile(
            "(?i)/(?:api/)?(?:agent-tasks|task-board/tasks?|agent-task-board/tasks?)/(" + UUID_REGEX + ")"
    );
    private static final Pattern TEXT_ID = Pattern.compile(
            "(?iU)(?:agent\\s+task|task\\s+board\\s+task|агентск\\S*\\s+задач\\S*)"
                    + "[\\s\u00A0]*(?:#|id|№|номер)?[\\s\u00A0]*(" + UUID_REGEX + ")"
    );

    AgentTaskDeterministicCommandParser() {
        super("agent-task-command-parser-v1", DeterministicCommandDomain.AGENT_TASK_BOARD, 50);
    }

    @Override
    public Optional<DeterministicCommandExtraction> parse(String rawText) {
        String normalized = MultilingualCommandText.foldForLookup(rawText);
        if (!looksLikeAgentTaskCommand(normalized)) {
            return Optional.empty();
        }
        String targetId = targetId(rawText).orElse("");
        if (!MultilingualCommandText.hasText(targetId)) {
            return Optional.empty();
        }
        if (hasDeleteIntent(normalized)) {
            return Optional.of(command(
                    DeterministicCommandIntent.DELETE,
                    "agentTask",
                    targetId,
                    "",
                    "",
                    DeterministicCommandRisk.HIGH,
                    rawText
            ));
        }
        String status = statusValue(normalized);
        if (MultilingualCommandText.hasText(status)) {
            return Optional.of(command(
                    DeterministicCommandIntent.UPDATE_STATUS,
                    "agentTask",
                    targetId,
                    "status",
                    status,
                    DeterministicCommandRisk.MEDIUM,
                    rawText
            ));
        }
        if (hasUpdateIntent(normalized) && containsEnglishIntent(normalized, "status")) {
            String value = commandValue(rawText);
            if (MultilingualCommandText.hasText(value)) {
                return Optional.of(command(
                        DeterministicCommandIntent.UPDATE_STATUS,
                        "agentTask",
                        targetId,
                        "status",
                        value,
                        DeterministicCommandRisk.MEDIUM,
                        rawText
                ));
            }
        }
        return Optional.empty();
    }

    private Optional<String> targetId(String rawText) {
        return firstGroup(URL_ID, rawText).or(() -> firstGroup(TEXT_ID, rawText));
    }

    private boolean looksLikeAgentTaskCommand(String normalized) {
        return containsAny(
                normalized,
                "agent task", "agent-tasks", "task board task", "task-board",
                "agent-task-board", "агентск", "доска задач"
        );
    }

    private String statusValue(String normalized) {
        if (containsEnglishIntent(normalized, "cancel", "cancelled", "canceled")
                || containsAny(normalized, "отмен")) {
            return "CANCELLED";
        }
        if (containsEnglishIntent(normalized, "block", "blocked")
                || containsAny(normalized, "заблок")) {
            return "BLOCKED";
        }
        if (containsEnglishIntent(normalized, "requeue", "queue")
                || containsAny(normalized, "в очеред")) {
            return "QUEUED";
        }
        return "";
    }
}
