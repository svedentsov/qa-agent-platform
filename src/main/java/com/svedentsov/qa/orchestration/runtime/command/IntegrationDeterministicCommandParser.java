package com.svedentsov.qa.orchestration.runtime.command;

import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.regex.Pattern;

@Component
final class IntegrationDeterministicCommandParser extends MultilingualCommandParserSupport {

    private static final Pattern URL_ID = Pattern.compile(
            "(?i)/(?:api/)?integrations?/(" + UUID_REGEX + ")"
    );
    private static final Pattern TEXT_ID = Pattern.compile(
            "(?iU)(?:integration|integrations|интеграц\\S*)"
                    + "[\\s\u00A0]*(?:#|id|№|номер)?[\\s\u00A0]*(" + UUID_REGEX + ")"
    );

    IntegrationDeterministicCommandParser() {
        super("integration-command-parser-v1", DeterministicCommandDomain.INTEGRATION, 30);
    }

    @Override
    public Optional<DeterministicCommandExtraction> parse(String rawText) {
        String normalized = MultilingualCommandText.foldForLookup(rawText);
        if (!looksLikeIntegrationCommand(normalized)) {
            return Optional.empty();
        }
        String targetId = targetId(rawText).orElse("");
        if (!MultilingualCommandText.hasText(targetId)) {
            return Optional.empty();
        }
        if (hasDeleteIntent(normalized)) {
            return Optional.of(command(
                    DeterministicCommandIntent.DELETE,
                    "integration",
                    targetId,
                    "",
                    "",
                    DeterministicCommandRisk.DANGEROUS,
                    rawText
            ));
        }
        if (hasUpdateIntent(normalized)) {
            Optional<String> field = IntegrationCommandFields.mentionedIn(rawText);
            String value = commandValue(rawText);
            if (field.isPresent() && MultilingualCommandText.hasText(value)) {
                return Optional.of(command(
                        DeterministicCommandIntent.UPDATE_FIELD,
                        "integration",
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

    private boolean looksLikeIntegrationCommand(String normalized) {
        return containsAny(normalized, "integration", "integrations", "интеграц");
    }
}
