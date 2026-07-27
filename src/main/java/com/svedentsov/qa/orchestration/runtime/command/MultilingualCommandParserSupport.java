package com.svedentsov.qa.orchestration.runtime.command;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Shared token and multilingual verb helpers without domain recognition rules. */
abstract class MultilingualCommandParserSupport implements DeterministicCommandDomainParser {

    protected static final String UUID_REGEX =
            "[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}";

    private static final String EXTRACTION_PARSER_ID = "multilingual-deterministic-rules-v1";
    private static final Pattern QUOTED_VALUE_PATTERN = Pattern.compile(
            "[\"«“]([^\"»”\\n]{1,1000})[\"»”]"
    );
    private static final Pattern VALUE_AFTER_SEPARATOR_PATTERN = Pattern.compile(
            "(?iU)(?:\\s(?:to|as|на|в)\\s|=|:)\\s*(.+)$"
    );

    private final DeterministicCommandParserDescriptor descriptor;

    MultilingualCommandParserSupport(
            String id,
            DeterministicCommandDomain domain,
            int order
    ) {
        this.descriptor = new DeterministicCommandParserDescriptor(id, domain, order);
    }

    @Override
    public final DeterministicCommandParserDescriptor descriptor() {
        return descriptor;
    }

    protected final DeterministicCommandExtraction command(
            DeterministicCommandIntent intent,
            String targetType,
            String targetId,
            String field,
            String value,
            DeterministicCommandRisk risk,
            String rawText
    ) {
        return command(intent, targetType, targetId, field, value, risk, rawText, Map.of("parser", "rule-based"));
    }

    protected final DeterministicCommandExtraction command(
            DeterministicCommandIntent intent,
            String targetType,
            String targetId,
            String field,
            String value,
            DeterministicCommandRisk risk,
            String rawText,
            Map<String, Object> metadata
    ) {
        return new DeterministicCommandExtraction(
                descriptor.domain(),
                intent,
                targetType,
                targetId,
                field,
                value,
                risk,
                risk.confirmationRequired(),
                0.9d,
                EXTRACTION_PARSER_ID,
                rawText,
                metadata == null ? Map.of("parser", "rule-based") : metadata
        );
    }

    protected final Optional<String> firstGroup(Pattern pattern, String rawText) {
        Matcher matcher = pattern.matcher(rawText);
        if (!matcher.find()) {
            return Optional.empty();
        }
        for (int index = 1; index <= matcher.groupCount(); index++) {
            String group = matcher.group(index);
            if (MultilingualCommandText.hasText(group)) {
                return Optional.of(group.trim());
            }
        }
        return Optional.empty();
    }

    protected final String commandValue(String rawText) {
        String quoted = lastQuotedValue(rawText);
        if (MultilingualCommandText.hasText(quoted)) {
            return quoted;
        }
        Matcher matcher = VALUE_AFTER_SEPARATOR_PATTERN.matcher(rawText);
        String value = "";
        while (matcher.find()) {
            value = matcher.group(1);
        }
        return MultilingualCommandText.stripOuterQuotes(
                MultilingualCommandText.stripTrailingPoliteSuffix(value)
        );
    }

    protected final String firstQuotedValue(String rawText) {
        List<String> values = quotedValues(rawText);
        return values.isEmpty() ? "" : values.get(0);
    }

    protected final String lastQuotedValue(String rawText) {
        List<String> values = quotedValues(rawText);
        return values.isEmpty() ? "" : values.get(values.size() - 1);
    }

    protected final List<String> quotedValues(String rawText) {
        List<String> values = new ArrayList<>();
        Matcher matcher = QUOTED_VALUE_PATTERN.matcher(rawText);
        while (matcher.find()) {
            String value = MultilingualCommandText.stripTrailingPoliteSuffix(matcher.group(1));
            if (MultilingualCommandText.hasText(value)) {
                values.add(value);
            }
        }
        return values;
    }

    protected final String firstPatternValue(Pattern pattern, String rawText) {
        Matcher matcher = pattern.matcher(rawText);
        if (!matcher.find()) {
            return "";
        }
        return normalizeMetadataValue(matcher.group(1));
    }

    protected final String lastPatternValue(Pattern pattern, String rawText) {
        Matcher matcher = pattern.matcher(rawText);
        String value = "";
        while (matcher.find()) {
            value = matcher.group(1);
        }
        return MultilingualCommandText.hasText(value) ? normalizeMetadataValue(value) : "";
    }

    protected final String normalizeMetadataValue(String value) {
        return MultilingualCommandText.stripOuterQuotes(value)
                .replaceAll("[\\s\u00A0]+$", "")
                .replaceAll("[.,;:]+$", "")
                .trim();
    }

    protected final Map<String, Object> metadata(String... pairs) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("parser", "rule-based");
        if (pairs == null) {
            return metadata;
        }
        for (int index = 0; index + 1 < pairs.length; index += 2) {
            String key = pairs[index];
            String value = pairs[index + 1];
            if (MultilingualCommandText.hasText(key) && MultilingualCommandText.hasText(value)) {
                metadata.put(key, value);
            }
        }
        return metadata;
    }

    protected final boolean hasDeleteIntent(String normalized) {
        return containsEnglishIntent(normalized, "delete", "remove", "drop")
                || containsAny(normalized, "удал", "сотри");
    }

    protected final boolean hasDisableIntent(String normalized) {
        return containsEnglishIntent(normalized, "disable", "turn off", "deactivate", "switch off")
                || containsAny(normalized, "отключ", "выключ", "деактив");
    }

    protected final boolean hasUpdateIntent(String normalized) {
        return containsEnglishIntent(normalized, "change", "update", "set", "rename", "edit")
                || containsAny(normalized, "измен", "обнов", "установ", "помен", "переим");
    }

    protected final boolean hasCreateIntent(String normalized) {
        return containsEnglishIntent(normalized, "create", "add", "make", "new", "build", "prepare")
                || containsAny(normalized, "созда", "добав", "сдела", "подготов", "оформ");
    }

    protected final boolean containsAny(String value, String... needles) {
        if (value == null || needles == null) {
            return false;
        }
        for (String needle : needles) {
            if (needle != null && value.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    protected final boolean containsEnglishIntent(String value, String... needles) {
        if (value == null || needles == null) {
            return false;
        }
        for (String needle : needles) {
            if (needle == null || needle.isBlank()) {
                continue;
            }
            if (Pattern.compile("(?<![a-z0-9])" + intentRegex(needle) + "(?![a-z0-9])")
                    .matcher(value)
                    .find()) {
                return true;
            }
        }
        return false;
    }

    private String intentRegex(String value) {
        String[] parts = value.trim().split("\\s+");
        StringBuilder regex = new StringBuilder();
        for (int index = 0; index < parts.length; index++) {
            if (index > 0) {
                regex.append("\\s+");
            }
            regex.append(Pattern.quote(parts[index]));
        }
        return regex.toString();
    }
}
