package com.svedentsov.qa.orchestration.runtime.command;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Owns the detailed TMS test-case CREATE and numbered-step grammar so the
 * top-level domain parser remains a reviewable routing boundary.
 */
final class TmsTestCaseCreateCommandParser extends MultilingualCommandParserSupport {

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
    private static final Pattern CREATE_NATURAL_DESCRIPTION = Pattern.compile(
            "(?iUs)(?:он[\\s\u00A0]+должен[\\s\u00A0]+)?"
                    + "(проверять[\\s\u00A0]+требован\\S*[\\s\u00A0]+.+?)"
                    + "(?=[\\s\u00A0]+установ\\S*[\\s\u00A0]+"
                    + "(?:высок\\S*|средн\\S*|низк\\S*|критич\\S*)[\\s\u00A0]+приоритет)"
    );
    private static final Pattern CREATE_TYPE = Pattern.compile(
            "(?iU)(?:type|тип)\\s*[:=]?\\s*([A-Za-z_\\-]+|\\p{IsCyrillic}+)"
    );
    private static final Pattern CREATE_PRIORITY = Pattern.compile(
            "(?iU)(?:priority|приоритет)\\s*[:=]?\\s*([A-Za-z_\\-]+|\\p{IsCyrillic}+)"
    );
    private static final Pattern CREATE_PRIORITY_BEFORE_LABEL = Pattern.compile(
            "(?iU)(?:set|установ\\S*|зада\\S*|постав\\S*)[\\s\u00A0]+"
                    + "(?:priority[\\s\u00A0]+|приоритет[\\s\u00A0]+)?"
                    + "(high|medium|low|critical|высок\\S*|средн\\S*|низк\\S*|критич\\S*)"
                    + "[\\s\u00A0]+(?:priority|приоритет)"
    );
    private static final Pattern CREATE_EXPECTED_RESULT = Pattern.compile(
            "(?iUs)(?:expected\\s+result|ожидаем\\S*\\s+результат\\S*)"
                    + "[^\"«“\\n]{0,160}[\"«“]([^\"»”\\n]{1,1000})[\"»”]"
    );
    private static final Pattern CREATE_OVERALL_EXPECTED_RESULT = Pattern.compile(
            "(?iUs)(?:в[\\s\u00A0]+)?общ\\S*[\\s\u00A0]+ожидаем\\S*[\\s\u00A0]+результат\\S*"
                    + "[\\s\u00A0]*(?::[\\s\u00A0]*|(?:добав\\S*|укаж\\S*|запиш\\S*)[\\s\u00A0]+)(.+?)"
                    + "(?=[\\s\u00A0]+(?:перед[\\s\u00A0]+)?сохран\\S*|\\R|$)"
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
    private static final Pattern STEP_EXPECTED_RESULT_ORDINAL = Pattern.compile(
            "(?iUs)(?:expected\\s+result|expected|ожидаем\\S*\\s+результат\\S*|результат\\S*)"
                    + "[\\s\u00A0]+(?:the[\\s\u00A0]+)?"
                    + "(\\d{1,3}(?:-?(?:st|nd|rd|th|й|го|ого))?|"
                    + "first|second|third|перв\\S*|втор\\S*|трет\\S*)"
                    + "[\\s\u00A0]+(?:step|шаг\\S*)[^\"«“\\n]{0,240}"
                    + "[\"«“]([^\"»”\\n]{1,1000})[\"»”]"
    );
    private static final Pattern NATURAL_NUMBERED_STEP = Pattern.compile(
            "(?iUms)^[\\s\u00A0]*(\\d{1,3})[.)][\\s\u00A0]+(.+?)"
                    + "\\R[\\s\u00A0]*(?:expected[\\s\u00A0]+result|ожидаем\\S*[\\s\u00A0]+результат\\S*)"
                    + "[\\s\u00A0]*:[\\s\u00A0]*(.+?)"
                    + "(?=\\R[\\s\u00A0]*\\d{1,3}[.)][\\s\u00A0]+"
                    + "|\\R[\\s\u00A0]*(?:в[\\s\u00A0]+)?общ\\S*[\\s\u00A0]+ожидаем\\S*[\\s\u00A0]+результат\\S*"
                    + "|\\R[\\s\u00A0]*перед[\\s\u00A0]+сохран\\S*|\\z)"
    );
    private static final Pattern COLLAPSED_NUMBERED_STEP = Pattern.compile(
            "(?iUs)(?:^|[\\s\u00A0])(\\d{1,3})[.)][\\s\u00A0]+"
                    + "(?!(?:в[\\s\u00A0]+)?общ\\S*[\\s\u00A0]+ожидаем\\S*[\\s\u00A0]+результат\\S*)(.+?)"
                    + "[\\s\u00A0]+(?:expected[\\s\u00A0]+result|ожидаем\\S*[\\s\u00A0]+результат\\S*)"
                    + "[\\s\u00A0]*:[\\s\u00A0]*(.+?)"
                    + "(?=[\\s\u00A0]+\\d{1,3}[.)][\\s\u00A0]+"
                    + "(?!(?:в[\\s\u00A0]+)?общ\\S*[\\s\u00A0]+ожидаем\\S*[\\s\u00A0]+результат\\S*)"
                    + "|[\\s\u00A0]+(?:в[\\s\u00A0]+)?общ\\S*[\\s\u00A0]+ожидаем\\S*[\\s\u00A0]+результат\\S*"
                    + "|[\\s\u00A0]+перед[\\s\u00A0]+сохран\\S*|$)"
    );

    TmsTestCaseCreateCommandParser() {
        super("tms-command-parser-v1", DeterministicCommandDomain.TMS, 10);
    }

    @Override
    public Optional<DeterministicCommandExtraction> parse(String rawText) {
        return parse(rawText, "");
    }

    Optional<DeterministicCommandExtraction> parse(String rawText, String projectId) {
        String title = createTitle(rawText);
        if (!MultilingualCommandText.hasText(title)) {
            return Optional.empty();
        }
        Map<String, Object> metadata = metadata(
                "projectId", projectId,
                "title", title,
                "description", createDescription(rawText),
                "type", firstPatternValue(CREATE_TYPE, rawText),
                "priority", createPriority(rawText),
                "expectedResult", createExpectedResult(rawText, title)
        );
        List<Map<String, Object>> steps = numberedSteps(rawText);
        if (!steps.isEmpty()) {
            metadata.put("steps", steps);
        }
        return Optional.of(command(
                DeterministicCommandIntent.CREATE,
                "testCase",
                projectId,
                "title",
                title,
                DeterministicCommandRisk.MEDIUM,
                rawText,
                metadata
        ));
    }

    Optional<NumberedStep> firstNumberedStep(String rawText) {
        List<Map<String, Object>> steps = numberedSteps(rawText);
        if (steps.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> first = steps.getFirst();
        return Optional.of(new NumberedStep(
                intValue(first.get("order"), 0),
                String.valueOf(first.get("action"))
        ));
    }

    Optional<NumberedStep> firstStepExpectedResult(String rawText) {
        return firstStepExpectedResult(STEP_EXPECTED_RESULT, rawText)
                .or(() -> firstStepExpectedResult(STEP_EXPECTED_RESULT_ALT, rawText))
                .or(() -> firstOrdinalStepExpectedResult(rawText));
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
        String overallExpectedResult = firstPatternValue(CREATE_OVERALL_EXPECTED_RESULT, rawText);
        if (MultilingualCommandText.hasText(overallExpectedResult)) {
            return overallExpectedResult;
        }
        String expectedResult = lastPatternValue(CREATE_EXPECTED_RESULT, rawText);
        if (MultilingualCommandText.hasText(expectedResult)) {
            return expectedResult;
        }
        List<String> values = quotedValues(rawText);
        if (values.size() > 1) {
            String last = values.getLast();
            if (!last.equals(title)) {
                return last;
            }
        }
        return "";
    }

    private String createDescription(String rawText) {
        String description = firstPatternValue(CREATE_DESCRIPTION, rawText);
        return MultilingualCommandText.hasText(description)
                ? description
                : firstPatternValue(CREATE_NATURAL_DESCRIPTION, rawText);
    }

    private String createPriority(String rawText) {
        String priority = firstPatternValue(CREATE_PRIORITY_BEFORE_LABEL, rawText);
        return MultilingualCommandText.hasText(priority)
                ? priority
                : firstPatternValue(CREATE_PRIORITY, rawText);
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

    private Optional<NumberedStep> firstOrdinalStepExpectedResult(String rawText) {
        Matcher matcher = STEP_EXPECTED_RESULT_ORDINAL.matcher(rawText);
        if (!matcher.find()) {
            return Optional.empty();
        }
        int order = parseStepOrder(matcher.group(1));
        String expectedResult = normalizeMetadataValue(matcher.group(2));
        if (order <= 0 || !MultilingualCommandText.hasText(expectedResult)) {
            return Optional.empty();
        }
        return Optional.of(new NumberedStep(order, expectedResult));
    }

    private int parseStepOrder(String value) {
        String normalized = MultilingualCommandText.foldForLookup(value);
        if (normalized.matches("\\d{1,3}.*")) {
            return parseInt(normalized.replaceFirst("[^0-9].*$", ""), 0);
        }
        if (normalized.startsWith("first") || normalized.startsWith("перв")) {
            return 1;
        }
        if (normalized.startsWith("second") || normalized.startsWith("втор")) {
            return 2;
        }
        if (normalized.startsWith("third") || normalized.startsWith("трет")) {
            return 3;
        }
        return 0;
    }

    private List<Map<String, Object>> numberedSteps(String rawText) {
        List<Map<String, Object>> naturalSteps = naturalNumberedSteps(rawText);
        if (!naturalSteps.isEmpty()) {
            return naturalSteps;
        }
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
                .map(entry -> Map.<String, Object>of(
                        "order",
                        entry.getKey(),
                        "action",
                        entry.getValue()
                ))
                .toList();
    }

    private List<Map<String, Object>> naturalNumberedSteps(String rawText) {
        List<Map<String, Object>> multilineSteps =
                naturalNumberedSteps(NATURAL_NUMBERED_STEP, rawText);
        return multilineSteps.isEmpty()
                ? naturalNumberedSteps(COLLAPSED_NUMBERED_STEP, rawText)
                : multilineSteps;
    }

    private List<Map<String, Object>> naturalNumberedSteps(Pattern pattern, String rawText) {
        Matcher matcher = pattern.matcher(rawText);
        Map<Integer, Map<String, Object>> stepsByOrder = new LinkedHashMap<>();
        while (matcher.find()) {
            int order = parseInt(matcher.group(1), 0);
            String action = MultilingualCommandText.clean(normalizeMetadataValue(matcher.group(2)));
            String expectedResult =
                    MultilingualCommandText.clean(normalizeMetadataValue(matcher.group(3)));
            if (order <= 0 || !MultilingualCommandText.hasText(action)) {
                continue;
            }
            Map<String, Object> step = new LinkedHashMap<>();
            step.put("order", order);
            step.put("action", action);
            if (MultilingualCommandText.hasText(expectedResult)) {
                step.put("expectedResult", expectedResult);
            }
            stepsByOrder.put(order, Map.copyOf(step));
        }
        return stepsByOrder.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(Map.Entry::getValue)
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

    record NumberedStep(int order, String action) {
    }
}
