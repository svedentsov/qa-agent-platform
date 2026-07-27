package com.svedentsov.qa.orchestration.runtime.command;

import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.regex.Pattern;

@Component
final class ScheduleDeterministicCommandParser extends MultilingualCommandParserSupport {

    private static final Pattern URL_ID = Pattern.compile(
            "(?i)/(?:api/)?(?:schedule|scheduler|scheduled-jobs|jobs)(?:/jobs?)?/(\\d+)"
    );
    private static final Pattern TEXT_ID = Pattern.compile(
            "(?iU)(?:scheduled\\s+job|schedule\\s+job|job|задач\\S*|джоб\\S*)"
                    + "[\\s\u00A0]*(?:#|id|№|номер)?[\\s\u00A0]*(\\d+)"
    );

    ScheduleDeterministicCommandParser() {
        super("schedule-command-parser-v1", DeterministicCommandDomain.SCHEDULE, 20);
    }

    @Override
    public Optional<DeterministicCommandExtraction> parse(String rawText) {
        String normalized = MultilingualCommandText.foldForLookup(rawText);
        if (!looksLikeScheduleCommand(normalized)) {
            return Optional.empty();
        }
        String targetId = targetId(rawText).orElse("");
        if (!MultilingualCommandText.hasText(targetId)) {
            return Optional.empty();
        }
        if (hasDeleteIntent(normalized)) {
            return Optional.of(command(
                    DeterministicCommandIntent.DELETE,
                    "scheduledJob",
                    targetId,
                    "",
                    "",
                    DeterministicCommandRisk.DANGEROUS,
                    rawText
            ));
        }
        if (hasDisableIntent(normalized)) {
            return Optional.of(command(
                    DeterministicCommandIntent.DISABLE,
                    "scheduledJob",
                    targetId,
                    "",
                    "",
                    DeterministicCommandRisk.HIGH,
                    rawText
            ));
        }
        if (hasUpdateIntent(normalized)) {
            Optional<String> field = ScheduledJobCommandFields.mentionedIn(rawText);
            String value = commandValue(rawText);
            if (field.isPresent() && MultilingualCommandText.hasText(value)) {
                return Optional.of(command(
                        DeterministicCommandIntent.UPDATE_FIELD,
                        "scheduledJob",
                        targetId,
                        field.get(),
                        value,
                        DeterministicCommandRisk.HIGH,
                        rawText
                ));
            }
        }
        return Optional.empty();
    }

    private Optional<String> targetId(String rawText) {
        return firstGroup(URL_ID, rawText).or(() -> firstGroup(TEXT_ID, rawText));
    }

    private boolean looksLikeScheduleCommand(String normalized) {
        return containsAny(
                normalized,
                "schedule", "scheduled", "scheduler", "job", "cron",
                "распис", "заплан", "задач", "джоб", "крон"
        );
    }
}
