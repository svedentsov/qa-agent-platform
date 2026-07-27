package com.svedentsov.qa.orchestration.runtime.command;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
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
                    + "[\\s\u00A0]*(?:#|id|№|номер)?[\\s\u00A0]*(" + UUID_REGEX + ")"
    );
    private static final Pattern PROJECT_TEXT_ID = Pattern.compile(
            "(?iU)(?:project(?:\\s+id)?|projectId|проект\\S*)"
                    + "[\\s\u00A0]*(?:#|id|№|:|=)?[\\s\u00A0]*(" + UUID_REGEX + ")"
    );
    private static final TmsCommandUrlReference URL_REFERENCE = new TmsCommandUrlReference(UUID_REGEX);
    private static final Pattern TITLE_LOOKUP_QUERY = Pattern.compile(
            "(?iUs)(?:related\\s+to|linked\\s+to|for\\s+(?:feature|functionality)|for|about|"
                    + "связан\\S*\\s+(?:с|со)|относящ\\S*\\s+к|касающ\\S*|для|про|о(?:б)?|"
                    + "на\\s+тем\\S*|по\\s+функционал\\S*|функционал\\S*|по)\\s+(.+)$"
    );
    private static final TmsTitleLookupLimitParser TITLE_LOOKUP_LIMITS = new TmsTitleLookupLimitParser();
    private static final TmsTestCaseCreateCommandParser CREATE_PARSER =
            new TmsTestCaseCreateCommandParser();
    private static final Pattern UPDATE_PRIORITY_TARGET = Pattern.compile(
            "(?iUs)(?:пониз\\S*|повыс\\S*|измен\\S*|установ\\S*|постав\\S*|"
                    + "lower|raise|change|set)"
                    + "[^.!?\\n]{0,120}?(?:priority|приоритет\\S*)"
                    + "[^.!?\\n]{0,80}?(?:до|на|в|to)"
                    + "[\\s\u00A0]+(critical|high|medium|low|"
                    + "критич\\S*|высок\\S*|средн\\S*|низк\\S*)"
    );
    private static final Pattern UPDATE_OVERALL_EXPECTED_RESULT = Pattern.compile(
            "(?iUs)(?:(?:общ\\S*|overall)[\\s\u00A0]+)?"
                    + "(?:expected[\\s\u00A0]+result|ожидаем\\S*[\\s\u00A0]+результат\\S*)"
                    + "[^\"«“\\n]{0,180}[\"«“]([^\"»”\\n]{1,1000})[\"»”]"
    );
    private static final Pattern EXPLICIT_QUOTED_FIELD = Pattern.compile(
            "(?iU)(?:поле|field)[\\s\u00A0]+[\"«“]([^\"»”\\n]{1,80})[\"»”]"
    );
    static final String FIELD_UPDATES_METADATA = "fieldUpdates";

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
        String targetId = testCaseTargetId(rawText).orElse("");
        if (!MultilingualCommandText.hasText(targetId) && hasCreateIntent(normalized)) {
            Optional<DeterministicCommandExtraction> createCommand = CREATE_PARSER.parse(
                    rawText,
                    projectTargetId(rawText).orElse("")
            );
            if (createCommand.isPresent()) {
                return createCommand;
            }
        }
        Optional<DeterministicCommandExtraction> readOnlyLookup = parseReadOnlyLookup(
                rawText, commandText, queryText, normalized);
        if (readOnlyLookup.isPresent()) {
            return readOnlyLookup;
        }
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
            Optional<DeterministicCommandExtraction> multiFieldUpdate =
                    parseMultiFieldUpdate(rawText, commandText, targetId);
            if (multiFieldUpdate.isPresent()) {
                return multiFieldUpdate;
            }
            String priority = updatePriority(commandText);
            if (MultilingualCommandText.hasText(priority)) {
                return Optional.of(command(
                        DeterministicCommandIntent.UPDATE_FIELD,
                        "testCase",
                        targetId,
                        TmsTestCaseCommandFields.PRIORITY,
                        priority,
                        DeterministicCommandRisk.LOW,
                        rawText
                ));
            }
            Optional<DeterministicCommandExtraction> stepExpectedResult = parseStepExpectedResultUpdate(rawText, targetId);
            if (stepExpectedResult.isPresent()) {
                return stepExpectedResult;
            }
            Optional<DeterministicCommandExtraction> stepUpdate = parseStepUpdate(rawText, targetId);
            if (stepUpdate.isPresent()) {
                return stepUpdate;
            }
            Optional<String> field = TmsTestCaseCommandFields.mentionedIn(rawText)
                    .or(() -> firstGroup(EXPLICIT_QUOTED_FIELD, commandText));
            String value = commandValue(commandText);
            if (field.isPresent() && MultilingualCommandText.hasText(value)) {
                return Optional.of(command(
                        DeterministicCommandIntent.UPDATE_FIELD, "testCase", targetId, field.get(), value,
                        DeterministicCommandRisk.LOW, rawText
                ));
            }
        }
        return Optional.empty();
    }

    private Optional<DeterministicCommandExtraction> parseMultiFieldUpdate(
            String rawText,
            String commandText,
            String targetId
    ) {
        Map<String, String> updates = new LinkedHashMap<>();
        String priority = updatePriority(commandText);
        if (MultilingualCommandText.hasText(priority)) {
            updates.put(TmsTestCaseCommandFields.PRIORITY, priority);
        }
        String expectedResult = firstPatternValue(UPDATE_OVERALL_EXPECTED_RESULT, rawText);
        if (MultilingualCommandText.hasText(expectedResult)) {
            updates.put(
                    TmsTestCaseCommandFields.EXPECTED_RESULT,
                    normalizeMetadataValue(expectedResult)
            );
        }
        if (updates.size() < 2) {
            return Optional.empty();
        }
        Map<String, Object> metadata = metadata();
        metadata.put(FIELD_UPDATES_METADATA, Map.copyOf(updates));
        Map.Entry<String, String> primary = updates.entrySet().iterator().next();
        return Optional.of(command(
                DeterministicCommandIntent.UPDATE_FIELD,
                "testCase",
                targetId,
                primary.getKey(),
                primary.getValue(),
                DeterministicCommandRisk.LOW,
                rawText,
                metadata
        ));
    }

    private String updatePriority(String rawText) {
        String value = firstPatternValue(UPDATE_PRIORITY_TARGET, rawText);
        if (!MultilingualCommandText.hasText(value)) {
            return "";
        }
        String normalized = MultilingualCommandText.foldForLookup(value);
        if (normalized.startsWith("critical") || normalized.startsWith("критич")) {
            return "CRITICAL";
        }
        if (normalized.startsWith("high") || normalized.startsWith("высок")) {
            return "HIGH";
        }
        if (normalized.startsWith("medium") || normalized.startsWith("средн")) {
            return "MEDIUM";
        }
        if (normalized.startsWith("low") || normalized.startsWith("низк")) {
            return "LOW";
        }
        return "";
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

    private Optional<DeterministicCommandExtraction> parseStepUpdate(String rawText, String targetId) {
        Optional<TmsTestCaseCreateCommandParser.NumberedStep> step =
                CREATE_PARSER.firstNumberedStep(rawText);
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
        Optional<TmsTestCaseCreateCommandParser.NumberedStep> step =
                CREATE_PARSER.firstStepExpectedResult(rawText);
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
                .replaceAll(
                        "(?iU)[,;]?\\s+(?:и\\s+)?"
                                + "(?:перечисл\\S*|вывед\\S*|покаж\\S*|верн\\S*)\\s+"
                                + "(?:их\\s+)?(?:назван\\S*|заголов\\S*).*$",
                        ""
                )
                .replaceAll("(?iU)(^|\\s)(?:из\\s+)?прогон\\S*(?=\\s|$)", " ")
                .replaceAll("(?iU)\\s+в\\s+проект\\S*\\s+" + UUID_REGEX + ".*$", "")
                .replaceAll("(?iU)\\s+in\\s+project\\s+" + UUID_REGEX + ".*$", "")
                .replaceAll("(?iU)^(?:функционал\\S*|feature|functionality)\\s+", "")
                .replaceAll("(?iU)^(?:project|проект\\S*)$", "")
                .replaceAll("[.?!,;:]+$", "")
                .trim();
        return MultilingualCommandText.clean(normalized);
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

}
