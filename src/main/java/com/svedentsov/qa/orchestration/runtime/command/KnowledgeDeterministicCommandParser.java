package com.svedentsov.qa.orchestration.runtime.command;

import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.regex.Pattern;

@Component
final class KnowledgeDeterministicCommandParser extends MultilingualCommandParserSupport {

    private static final Pattern URL_ID = Pattern.compile(
            "(?i)/(?:api/)?(?:knowledge-base|knowledge/pages?)/(" + UUID_REGEX + ")"
    );
    private static final Pattern TEXT_ID = Pattern.compile(
            "(?iU)(?:knowledge\\s+page|kb\\s+page|page|страниц\\S*)"
                    + "[\\s ]*(?:#|id|№|номер)?[\\s ]*(" + UUID_REGEX + ")"
    );

    KnowledgeDeterministicCommandParser() {
        super("knowledge-command-parser-v1", DeterministicCommandDomain.KNOWLEDGE_BASE, 40);
    }

    @Override
    public Optional<DeterministicCommandExtraction> parse(String rawText) {
        String normalized = MultilingualCommandText.foldForLookup(rawText);
        if (!looksLikeKnowledgePageCommand(normalized)) {
            return Optional.empty();
        }
        String targetId = targetId(rawText).orElse("");
        if (!MultilingualCommandText.hasText(targetId)) {
            return Optional.empty();
        }
        if (hasDeleteIntent(normalized)) {
            return Optional.of(command(
                    DeterministicCommandIntent.DELETE,
                    "knowledgePage",
                    targetId,
                    "",
                    "",
                    DeterministicCommandRisk.DANGEROUS,
                    rawText
            ));
        }
        if (hasUpdateIntent(normalized)) {
            Optional<String> field = KnowledgePageCommandFields.mentionedIn(rawText);
            String value = commandValue(rawText);
            if (field.isPresent() && MultilingualCommandText.hasText(value)) {
                return Optional.of(command(
                        DeterministicCommandIntent.UPDATE_FIELD,
                        "knowledgePage",
                        targetId,
                        field.get(),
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

    private boolean looksLikeKnowledgePageCommand(String normalized) {
        return containsAny(
                normalized,
                "knowledge page", "knowledge-base", "knowledge base", "kb page",
                "база знан", "страниц"
        );
    }
}
