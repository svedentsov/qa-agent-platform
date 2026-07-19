package com.svedentsov.qa.orchestration.runtime.command;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
final class TmsDeterministicCommandParser extends MultilingualCommandParserSupport {

    private static final Pattern TEST_CASE_URL_ID = Pattern.compile(
            "(?i)(?:/api/v1/tms/test-cases|/tms)/(" + UUID_REGEX + ")(?:/(?:edit|view))?"
    );
    private static final Pattern TEST_CASE_TEXT_ID = Pattern.compile(
            "(?iU)(?:test\\s*[- ]?case|testcase|tms\\s+case|тест[\\s\\-‑]*кейс\\S*|тест\\S*)"
                    + "[\\s ]*(?:#|id|№|номер)?[\\s ]*(" + UUID_REGEX + ")"
    );
    private static final Pattern PROJECT_TEXT_ID = Pattern.compile(
            "(?iU)(?:project(?:\\s+id)?|projectId|проект\\S*)"
                    + "[\\s ]*(?:#|id|№|:|=)?[\\s ]*(" + UUID_REGEX + ")"
    );
    private static final TmsCommandUrlReference URL_REFERENCE = new TmsCommandUrlReference(UUID_REGEX);
    private static final Pattern TITLE_LOOKUP_QUERY = Pattern.compile(
            "(?iUs)(?:related\\s+to|linked\\s+to|for\\s+(?:feature|functionality)|for|about|"
                    + "связан\\S*\\s+(?:с|со)|относящ\\S*\\s+к|касающ\\S*|для|про|о(?:б)?|"
                    + "на\\s+тем\\S*|по\\s+функционал\\S*|функционал\\S*|по)\\s+(.+)$"
    );
    private static final TmsTitleLookupLimitParser TITLE_LOOKUP_LIMITS = new TmsTitleLookupLimitParser();
    private static final Pattern CREATE_TITLE = Pattern.compile(
            "(?iUs)(?:title|name|назван\\S*)[^\"«“\\n]{0,100}[\"«“]([^\"»”\\n]{1,1000})[\"»”]"
    );
    private static final Pattern CREATE_NATURAL_TITLE = Pattern.compile(
            "(?iUs)(?:test\\s*[- ]?case|testcase|тест[\\s\\-‑]*кейс\\S*)"
                    + "\\s+(?:for|about|on|для|на|про|о(?:б)?|по)\\s+([^.!?\\n]{3,240})"
    );
    private static final Pattern CREATE_DESCRIPTION = Pattern.compile(
            "(?iUs)(?:description|описан\\S*)\\s*[:=\\-]?\\s*(.+?)"
                    + "(?=\\s+(?:type|priority|expected\\s+result|тип|приоритет|ожидаем)|$)"
    );
    private static final Pattern CREATE_TYPE = Pattern.compile(
            "(?iU)(?:type|тип)\\s*[:=]?\\s*([A-Za-z_\\-]+|\\p{IsCyrillic}+)"
    );
    private static final Pattern CREATE_PRIORITY = Pattern.compile(
            "(?iU)(?:priority|приоритет)\\s*[:=]?\\s*([A-Za-z_\\-]+|\\p{IsCyrillic}+)"
    );
    private static final Pattern CREATE_EXPECTED_RESULT = Pattern.compile(
            "(?iUs)(?:expected\\s+result|ожидаем\\S*\\s+результат\\S*)"
                    + "[^\"«“\\n]{0,160}[\"«“]([^\"»”\\n]{1,1000})[\"»”]"
    );
    private static final Pattern NUMBERED_STEP = Pattern.compile(
            "(?iUs)(?:step|шаг\\S*)\\s*(\\d{1,3})\\b[^\"«“\\n]{0,240}"
                    + "[\"«“]([^\"»”\\n]{1,1000})[\"»”]"
    );
    private static final Pattern STEP_EXPECTED_RESULT = Pattern.compile(
            "(?iUs)(?:expected\\s+result|expected|ожидаем\\S*\\s+результат\\S*|результат\\S*)"
                    + "[^\"«“\\n]{0,240}(?:step|шаг\\S*)\\s*(\\d{1,3})\\b[^\"«“\\n]{0,240}"
                    + "[\"«“]([^\"»”\\n]{1,1000})[\"»”]"
    );
    private static final Pattern STEP_EXPECTED_RESULT_ALT = Pattern.compile(
            "(?iUs)(?:step|шаг\\S*)\\s*(\\d{1,3})\\b[^\"«“\\n]{0,240}"
                    + "(?:expected\\s+result|expected|ожидаем\\S*\\s+результат\\S*|результат\\S*)"
                    + "[^\"«“\\n]{0,240}[\"«“]([^\"»”\\n]{1,1000})[\"»”]"
    );

    TmsDeterministicCommandParser() {
        super("tms-command-parser-v1", DeterministicCommandDomain.TMS, 10);
    }

    @Override
    public Optional<DeterministicCommandExtraction> parse(String rawText) {
        String fullNormalized = MultilingualCommandText.foldForLookup(rawText);
        if (!looksLikeTmsTestCaseCommand(fullNormalized)) {
            return Optional.empty();
        }
        String commandText = URL_REFERENCE.withoutAnyReference(rawText);
        String queryText = URL_REFERENCE.withoutProjectReference(rawText);
        String normalized = MultilingualCommandText.foldForLookup(commandText);
        if (hasCreateIntent(normalized)) {
            Optional<DeterministicCommandExtraction> createCommand = parseCreate(rawText);
            if (createCommand.isPresent()) {
                return createCommand;
            }
        }
        Optional<DeterministicCommandExtraction> readOnlyLookup = parseReadOnlyLookup(
                rawText, commandText, queryText, normalized);
        if (readOnlyLookup.isPresent()) {
            return readOnlyLookup;
        }
        String targetId = testCaseTargetId(rawText).orElse("");
        if (!MultilingualCommandText.hasText(targetId)) {
            return Optional.empty();
        }
        if (hasDeleteIntent(normalized)) {
            return Optional.of(command(
                    DeterministicCommandIntent.DELETE, "testCase", targetId, "", "",
                    DeterministicCommandRisk.DANGEROUS, rawText
            ));
        }
        if (hasArchiveIntent(normalized)) {
            return Optional.of(command(
                    DeterministicCommandIntent.ARCHIVE, "testCase", targetId, "", "",
                    DeterministicCommandRisk.HIGH, rawText
            ));
        }
        if (hasCloneIntent(normalized)) {
            return Optional.of(command(
                    DeterministicCommandIntent.CLONE, "testCase", targetId, "newTitle", commandValue(rawText),
                    DeterministicCommandRisk.LOW, rawText
            ));
        }
        if (hasUpdateIntent(normalized)) {
            Optional<DeterministicCommandExtraction> stepExpectedResult = parseStepExpectedResultUpdate(rawText, targetId);
            if (stepExpectedResult.isPresent()) {
                return stepExpectedResult;
            }
            Optional<DeterministicCommandExtraction> stepUpdate = parseStepUpdate(rawText, targetId);
            if (stepUpdate.isPresent()) {
                return stepUpdate;
            }
            Optional<String> field = TmsTestCaseCommandFields.mentionedIn(rawText);
            String value = commandValue(rawText);
            if (field.isPresent() && MultilingualCommandText.hasText(value)) {
                return Optional.of(command(
                        DeterministicCommandIntent.UPDATE_FIELD, "testCase", targetId, field.get(), value,
                        DeterministicCommandRisk.LOW, rawText
                ));
            }
        }
        return Optional.empty();
    }

    private Optional<DeterministicCommandExtraction> parseReadOnlyLookup(
            String rawText, String commandText, String queryText, String normalized) {
        if (hasStateChangingIntent(normalized) || !hasTestCaseListIntent(normalized)) {
            return Optional.empty();
        }
        String projectId = projectTargetId(rawText).orElse("");
        String query = titleLookupQuery(queryText);
        int limit = TITLE_LOOKUP_LIMITS.parse(commandText, normalized);
        Map<String, Object> metadata = metadata();
        metadata.put("limit", limit);
        metadata.put("titlesOnly", true);
        metadata.put("includeArchived", false);
        if (MultilingualCommandText.hasText(projectId)) {
            metadata.put("projectId", projectId);
        }
        if (MultilingualCommandText.hasText(query)) {
            metadata.put("query", query);
        }
        return Optional.of(command(
                DeterministicCommandIntent.LIST, "testCase", projectId, "title", query,
                DeterministicCommandRisk.LOW, rawText, metadata
        ));
    }

    private Optional<DeterministicCommandExtraction> parseCreate(String rawText) {
        String projectId = projectTargetId(rawText).orElse("");
        String title = createTitle(rawText);
        if (!MultilingualCommandText.hasText(title)) {
            return Optional.empty();
        }
        String description = firstPatternValue(CREATE_DESCRIPTION, rawText);
        String type = firstPatternValue(CREATE_TYPE, rawText);
        String priority = firstPatternValue(CREATE_PRIORITY, rawText);
        String expectedResult = createExpectedResult(rawText, title);
        Map<String, Object> metadata = metadata(
                "projectId", projectId,
                "title", title,
                "description", description,
                "type", type,
                "priority", priority,
                "expectedResult", expectedResult
        );
        List<Map<String, Object>> steps = numberedSteps(rawText);
        if (!steps.isEmpty()) {
            metadata.put("steps", steps);
        }
        return Optional.of(command(
                DeterministicCommandIntent.CREATE, "testCase", projectId, "title", title,
                DeterministicCommandRisk.MEDIUM, rawText, metadata
        ));
    }

    private Optional<DeterministicCommandExtraction> parseStepUpdate(String rawText, String targetId) {
        Optional<NumberedStep> step = firstNumberedStep(rawText);
        if (step.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> metadata = metadata();
        metadata.put("stepOrder", step.get().order());
        return Optional.of(command(
                DeterministicCommandIntent.UPDATE_FIELD, "testCase", targetId,
                TmsTestCaseCommandFields.STEP_ACTION, step.get().action(),
                DeterministicCommandRisk.LOW, rawText, metadata
        ));
    }

    private Optional<DeterministicCommandExtraction> parseStepExpectedResultUpdate(String rawText, String targetId) {
        Optional<NumberedStep> step = firstStepExpectedResult(rawText);
        if (step.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> metadata = metadata();
        metadata.put("stepOrder", step.get().order());
        return Optional.of(command(
                DeterministicCommandIntent.UPDATE_FIELD, "testCase", targetId,
                TmsTestCaseCommandFields.STEP_EXPECTED_RESULT, step.get().action(),
                DeterministicCommandRisk.LOW, rawText, metadata
        ));
    }

    private Optional<String> testCaseTargetId(String rawText) {
        return firstGroup(TEST_CASE_URL_ID, rawText).or(() -> firstGroup(TEST_CASE_TEXT_ID, rawText));
    }

    private Optional<String> projectTargetId(String rawText) {
        return URL_REFERENCE.projectId(rawText).or(() -> firstGroup(PROJECT_TEXT_ID, rawText));
    }

    private String titleLookupQuery(String rawText) {
        String quoted = firstQuotedValue(rawText);
        if (MultilingualCommandText.hasText(quoted)) {
            return normalizeLookupQuery(quoted);
        }
        Matcher matcher = TITLE_LOOKUP_QUERY.matcher(rawText);
        String value = "";
        while (matcher.find()) {
            value = matcher.group(1);
        }
        return normalizeLookupQuery(value);
    }

    private String normalizeLookupQuery(String value) {
        String normalized = MultilingualCommandText.stripTrailingPoliteSuffix(
                MultilingualCommandText.stripOuterQuotes(value)
        );
        normalized = normalized
                .replaceAll("(?iU)\\s+в\\s+проект\\S*\\s+" + UUID_REGEX + ".*$", "")
                .replaceAll("(?iU)\\s+in\\s+project\\s+" + UUID_REGEX + ".*$", "")
                .replaceAll("(?iU)^(?:функционал\\S*|feature|functionality)\\s+", "")
                .replaceAll("(?iU)^(?:project|проект\\S*)$", "")
                .replaceAll("[.?!,;:]+$", "")
                .trim();
        return MultilingualCommandText.clean(normalized);
    }

    private String createTitle(String rawText) {
        String title = firstPatternValue(CREATE_TITLE, rawText);
        if (MultilingualCommandText.hasText(title)) {
            return title;
        }
        title = firstQuotedValue(rawText);
        return MultilingualCommandText.hasText(title) ? title : naturalCreateTitle(rawText);
    }

    private String naturalCreateTitle(String rawText) {
        Matcher matcher = CREATE_NATURAL_TITLE.matcher(rawText);
        String value = "";
        while (matcher.find()) {
            value = matcher.group(1);
        }
        value = normalizeMetadataValue(value)
                .replaceAll("(?iU)\\s+если\\s+.+$", "")
                .replaceAll("(?iU)\\s+и\\s+не\\s+.+$", "")
                .replaceAll("(?iU)\\s+and\\s+do\\s+not\\s+.+$", "")
                .trim();
        if (!MultilingualCommandText.hasText(value)) {
            return "";
        }
        int firstCodePoint = value.codePointAt(0);
        int firstLength = Character.charCount(firstCodePoint);
        return new StringBuilder()
                .appendCodePoint(Character.toUpperCase(firstCodePoint))
                .append(value.substring(firstLength))
                .toString();
    }

    private String createExpectedResult(String rawText, String title) {
        String expectedResult = lastPatternValue(CREATE_EXPECTED_RESULT, rawText);
        if (MultilingualCommandText.hasText(expectedResult)) {
            return expectedResult;
        }
        List<String> values = quotedValues(rawText);
        if (values.size() > 1) {
            String last = values.get(values.size() - 1);
            if (!last.equals(title)) {
                return last;
            }
        }
        return "";
    }

    private Optional<NumberedStep> firstNumberedStep(String rawText) {
        List<Map<String, Object>> steps = numberedSteps(rawText);
        if (steps.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> first = steps.get(0);
        return Optional.of(new NumberedStep(
                intValue(first.get("order"), 0),
                String.valueOf(first.get("action"))
        ));
    }

    private Optional<NumberedStep> firstStepExpectedResult(String rawText) {
        return firstStepExpectedResult(STEP_EXPECTED_RESULT, rawText)
                .or(() -> firstStepExpectedResult(STEP_EXPECTED_RESULT_ALT, rawText));
    }

    private Optional<NumberedStep> firstStepExpectedResult(Pattern pattern, String rawText) {
        Matcher matcher = pattern.matcher(rawText);
        if (!matcher.find()) {
            return Optional.empty();
        }
        int order = parseInt(matcher.group(1), 0);
        String expectedResult = normalizeMetadataValue(matcher.group(2));
        if (order <= 0 || !MultilingualCommandText.hasText(expectedResult)) {
            return Optional.empty();
        }
        return Optional.of(new NumberedStep(order, expectedResult));
    }

    private List<Map<String, Object>> numberedSteps(String rawText) {
        Matcher matcher = NUMBERED_STEP.matcher(rawText);
        Map<Integer, String> stepsByOrder = new LinkedHashMap<>();
        while (matcher.find()) {
            int order = parseInt(matcher.group(1), 0);
            String action = normalizeMetadataValue(matcher.group(2));
            if (order > 0 && MultilingualCommandText.hasText(action)) {
                stepsByOrder.put(order, action);
            }
        }
        return stepsByOrder.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> Map.<String, Object>of("order", entry.getKey(), "action", entry.getValue()))
                .toList();
    }

    private int intValue(Object value, int fallback) {
        return value instanceof Number number
                ? number.intValue()
                : parseInt(value == null ? "" : String.valueOf(value), fallback);
    }

    private int parseInt(String value, int fallback) {
        if (!MultilingualCommandText.hasText(value)) {
            return fallback;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private boolean looksLikeTmsTestCaseCommand(String normalized) {
        return containsAny(
                normalized,
                "/tms/", "/api/v1/tms/test-cases", "tms", "test case", "test-case",
                "testcase", "tests", "test", "тест-кейс", "тест кейс", "тест"
        );
    }

    private boolean hasStateChangingIntent(String normalized) {
        return hasCreateIntent(normalized)
                || hasUpdateIntent(normalized)
                || hasDeleteIntent(normalized)
                || hasArchiveIntent(normalized)
                || hasCloneIntent(normalized);
    }

    private boolean hasTestCaseListIntent(String normalized) {
        boolean readOnlyVerb = containsEnglishIntent(
                normalized, "show", "list", "return", "give", "get", "find", "search", "display"
        ) || containsAny(
                normalized, "покаж", "привед", "верн", "дай", "вывед", "найд", "какие", "есть", "список", "переч"
        );
        boolean asksForNamesOrCases = containsAny(
                normalized, "title", "titles", "name", "names", "list", "test case", "testcase",
                "tests", "назв", "список", "переч", "существ", "есть", "тест"
        );
        return readOnlyVerb && asksForNamesOrCases;
    }

    private boolean hasCloneIntent(String normalized) {
        return containsEnglishIntent(normalized, "clone", "copy", "duplicate", "create copy")
                || containsAny(normalized, "клонир", "скопир", "дублир", "создай коп");
    }

    private boolean hasArchiveIntent(String normalized) {
        return containsEnglishIntent(normalized, "archive", "move to archive")
                || containsAny(normalized, "архив");
    }

    private record NumberedStep(int order, String action) {
    }
}
