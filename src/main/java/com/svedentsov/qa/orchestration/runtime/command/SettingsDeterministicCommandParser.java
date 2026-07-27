package com.svedentsov.qa.orchestration.runtime.command;

import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.regex.Pattern;

@Component
final class SettingsDeterministicCommandParser extends MultilingualCommandParserSupport {

    private static final Pattern SETTING_KEY = Pattern.compile(
            "(?iU)(?:system\\s+setting|setting|settings|настройк\\S*)"
                    + "[\\s\u00A0]*(?:key|ключ)?[\\s\u00A0]*[:=]?[\\s\u00A0]*([A-Za-z0-9_.-]{3,160})"
    );

    SettingsDeterministicCommandParser() {
        super("settings-command-parser-v1", DeterministicCommandDomain.SETTINGS, 60);
    }

    @Override
    public Optional<DeterministicCommandExtraction> parse(String rawText) {
        String normalized = MultilingualCommandText.foldForLookup(rawText);
        if (!looksLikeSettingsCommand(normalized)) {
            return Optional.empty();
        }
        String targetId = firstGroup(SETTING_KEY, rawText).orElse("");
        if (!MultilingualCommandText.hasText(targetId)) {
            return Optional.empty();
        }
        if (hasDisableIntent(normalized)) {
            return Optional.of(command(
                    DeterministicCommandIntent.DISABLE,
                    "systemSettings",
                    targetId,
                    "",
                    "",
                    DeterministicCommandRisk.HIGH,
                    rawText
            ));
        }
        if (hasEnableIntent(normalized)) {
            return Optional.of(command(
                    DeterministicCommandIntent.ENABLE,
                    "systemSettings",
                    targetId,
                    "",
                    "",
                    DeterministicCommandRisk.HIGH,
                    rawText
            ));
        }
        if (hasUpdateIntent(normalized)) {
            String value = commandValue(rawText);
            if (MultilingualCommandText.hasText(value)) {
                return Optional.of(command(
                        DeterministicCommandIntent.UPDATE_FIELD,
                        "systemSettings",
                        targetId,
                        "value",
                        value,
                        DeterministicCommandRisk.HIGH,
                        rawText
                ));
            }
        }
        return Optional.empty();
    }

    private boolean looksLikeSettingsCommand(String normalized) {
        return containsAny(normalized, "setting", "settings", "system setting", "настройк");
    }

    private boolean hasEnableIntent(String normalized) {
        return containsEnglishIntent(normalized, "enable", "turn on", "activate", "switch on")
                || containsAny(normalized, "включ", "актив");
    }
}
