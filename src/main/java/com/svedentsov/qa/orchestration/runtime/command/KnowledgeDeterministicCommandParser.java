package com.svedentsov.qa.orchestration.runtime.command;

import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.regex.Pattern;

@Component
final class KnowledgeDeterministicCommandParser extends MultilingualCommandParserSupport {

    private static final Pattern URL_ID = Pattern.compile(
            "(?i)/(?:api/)?(?:knowledge-base|knowledge/pages?|knowledge)/(" + UUID_REGEX + ")(?:/edit)?"
    );
    private static final Pattern TEXT_ID = Pattern.compile(
            "(?iU)(?:knowledge\\s+page|kb\\s+page|page|страниц\\S*)"
                    + "[\\s\u00A0]*(?:#|id|№|номер)?[\\s\u00A0]*(" + UUID_REGEX + ")"
    );
    private static final Pattern EXPLICIT_CONTENT_UPDATE = Pattern.compile(
            "(?iU)(?:change|update|set|edit|измен\\p{L}*|обнов\\p{L}*|установ\\p{L}*|помен\\p{L}*)"
                    + "[\\s\u00A0]+(?:the[\\s\u00A0]+)?"
                    + "(?:content|body|text|контент\\p{L}*|содержим\\p{L}*|содержан\\p{L}*|текст\\p{L}*)"
    );
    private static final Pattern PRESERVE_OTHER_FIELDS_SUFFIX = Pattern.compile(
            "(?iU)[\\s\u00A0]+"
                    + "(?:(?:заголов\\p{L}*|назван\\p{L}*|пространств\\p{L}*)"
                    + "(?:[\\s\u00A0]+(?:и|или)[\\s\u00A0]+"
                    + "(?:заголов\\p{L}*|назван\\p{L}*|пространств\\p{L}*))*"
                    + "[\\s\u00A0]+не[\\s\u00A0]+(?:измен\\p{L}*|меня\\p{L}*|обнов\\p{L}*)"
                    + "|(?:do[\\s\u00A0]+not|don't)[\\s\u00A0]+(?:change|update|modify)[\\s\u00A0]+"
                    + "(?:(?:the[\\s\u00A0]+)?(?:title|name|space(?:[\\s\u00A0]+id)?)"
                    + "(?:[\\s\u00A0]+(?:and|or)[\\s\u00A0]+"
                    + "(?:the[\\s\u00A0]+)?(?:title|name|space(?:[\\s\u00A0]+id)?))*))"
                    + "[.!?]*[\\s\u00A0]*$"
    );
    private static final Pattern NEGATED_MUTATION_VERB = Pattern.compile(
            "(?iu)(?<![\\p{L}\\p{N}_-])"
                    + "(?:(?:не|никогда[\\s\u00A0]+не)[\\s\u00A0]+"
                    + "(?:измен\\p{L}*|обнов\\p{L}*|установ\\p{L}*|помен\\p{L}*|"
                    + "переим\\p{L}*|удал\\p{L}*|перемест\\p{L}*)"
                    + "|без[\\s\u00A0]+(?:измен\\p{L}*|обнов\\p{L}*)"
                    + "|(?:do[\\s\u00A0]+not|don't|never)[\\s\u00A0]+"
                    + "(?:change|update|set|rename|edit|delete|remove|move))"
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
        String affirmativeCommandText = NEGATED_MUTATION_VERB.matcher(rawText).replaceAll(" ");
        String affirmativeNormalized = MultilingualCommandText.foldForLookup(affirmativeCommandText);
        String targetId = targetId(rawText).orElse("");
        if (!MultilingualCommandText.hasText(targetId)) {
            return Optional.empty();
        }
        if (hasDeleteIntent(affirmativeNormalized)) {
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
        if (hasUpdateIntent(affirmativeNormalized)) {
            Optional<String> field = hasRenameIntent(affirmativeNormalized)
                    ? Optional.of(KnowledgePageCommandFields.TITLE)
                    : hasExplicitContentUpdate(rawText)
                    ? Optional.of(KnowledgePageCommandFields.CONTENT)
                    : KnowledgePageCommandFields.mentionedIn(rawText);
            String value = field.filter(KnowledgePageCommandFields.CONTENT::equals)
                    .map(ignored -> contentUpdateValue(rawText))
                    .orElseGet(() -> commandValue(rawText));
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

    private boolean hasRenameIntent(String normalized) {
        return containsEnglishIntent(normalized, "rename") || containsAny(normalized, "переим");
    }

    private boolean hasExplicitContentUpdate(String rawText) {
        return EXPLICIT_CONTENT_UPDATE.matcher(rawText).find();
    }

    private String contentUpdateValue(String rawText) {
        String value = valueAfterTarget(rawText).orElseGet(() -> commandValue(rawText));
        return PRESERVE_OTHER_FIELDS_SUFFIX.matcher(value).replaceFirst("").trim();
    }

    private Optional<String> valueAfterTarget(String rawText) {
        Optional<String> value = valueAfterMatch(URL_ID, rawText);
        return value.isPresent() ? value : valueAfterMatch(TEXT_ID, rawText);
    }

    private Optional<String> valueAfterMatch(Pattern targetPattern, String rawText) {
        var matcher = targetPattern.matcher(rawText);
        if (!matcher.find()) {
            return Optional.empty();
        }
        String remainder = rawText.substring(matcher.end())
                .replaceFirst("^[\\s\u00A0:;=—–-]+", "")
                .trim();
        return MultilingualCommandText.hasText(remainder)
                ? Optional.of(MultilingualCommandText.stripOuterQuotes(remainder))
                : Optional.empty();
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
