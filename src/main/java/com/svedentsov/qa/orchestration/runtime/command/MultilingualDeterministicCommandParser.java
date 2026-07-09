package com.svedentsov.qa.orchestration.runtime.command;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Описывает вложенный компонент Multilingual Deterministic Command Parser, используемый в контуре детерминированных команд agent runtime.
 */
@Component
public class MultilingualDeterministicCommandParser {

    private static final String PARSER_ID = "multilingual-deterministic-rules-v1";
    private static final String UUID_REGEX = "[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}";
    private static final Pattern TMS_TEST_CASE_URL_ID_PATTERN = Pattern.compile(
            "(?i)(?:/api/v1/tms/test-cases|/tms)/(" + UUID_REGEX + ")(?:/(?:edit|view))?"
    );
    private static final Pattern TMS_TEST_CASE_TEXT_ID_PATTERN = Pattern.compile(
            "(?iU)(?:test\\s*[- ]?case|testcase|tms\\s+case|тест[\\s\\-‑]*кейс\\S*|тест\\S*)"
                    + "[\\s ]*(?:#|id|№|номер)?[\\s ]*(" + UUID_REGEX + ")"
    );
    private static final Pattern TMS_PROJECT_TEXT_ID_PATTERN = Pattern.compile(
            "(?iU)(?:project(?:\\s+id)?|projectId|проект\\S*)"
                    + "[\\s ]*(?:#|id|№|:|=)?[\\s ]*(" + UUID_REGEX + ")"
    );
    private static final Pattern TMS_TITLE_LOOKUP_QUERY_PATTERN = Pattern.compile(
            "(?iUs)(?:related\\s+to|linked\\s+to|for\\s+(?:feature|functionality)|for|about|"
                    + "связан\\S*\\s+(?:с|со)|"
                    + "относящ\\S*\\s+к|"
                    + "касающ\\S*|"
                    + "для|"
                    + "про|"
                    + "о(?:б)?|"
                    + "на\\s+тем\\S*|"
                    + "по\\s+функционал\\S*|"
                    + "функционал\\S*|"
                    + "по)\\s+(.+)$"
    );
    private static final Pattern FIRST_INTEGER_PATTERN = Pattern.compile("(?<!\\d)(\\d{1,3})(?!\\d)");
    private static final Pattern TMS_CREATE_TITLE_PATTERN = Pattern.compile(
            "(?iUs)(?:title|name|назван\\S*)"
                    + "[^\"«“\\n]{0,100}[\"«“]([^\"»”\\n]{1,1000})[\"»”]"
    );
    private static final Pattern TMS_CREATE_NATURAL_TITLE_PATTERN = Pattern.compile(
            "(?iUs)(?:test\\s*[- ]?case|testcase|тест[\\s\\-‑]*кейс\\S*)"
                    + "\\s+(?:for|about|on|для|на|про|о(?:б)?|по)\\s+([^.!?\\n]{3,240})"
    );
    private static final Pattern TMS_CREATE_DESCRIPTION_PATTERN = Pattern.compile(
            "(?iUs)(?:description|описан\\S*)\\s*[:=\\-]?\\s*(.+?)"
                    + "(?=\\s+(?:type|priority|expected\\s+result|тип|приоритет|ожидаем)|$)"
    );
    private static final Pattern TMS_CREATE_TYPE_PATTERN = Pattern.compile(
            "(?iU)(?:type|тип)\\s*[:=]?\\s*([A-Za-z_\\-]+|\\p{IsCyrillic}+)"
    );
    private static final Pattern TMS_CREATE_PRIORITY_PATTERN = Pattern.compile(
            "(?iU)(?:priority|приоритет)\\s*[:=]?\\s*([A-Za-z_\\-]+|\\p{IsCyrillic}+)"
    );
    private static final Pattern TMS_CREATE_EXPECTED_RESULT_PATTERN = Pattern.compile(
            "(?iUs)(?:expected\\s+result|ожидаем\\S*\\s+результат\\S*)"
                    + "[^\"«“\\n]{0,160}[\"«“]([^\"»”\\n]{1,1000})[\"»”]"
    );
    private static final Pattern TMS_NUMBERED_STEP_PATTERN = Pattern.compile(
            "(?iUs)(?:step|шаг\\S*)\\s*(\\d{1,3})\\b[^\"«“\\n]{0,240}"
                    + "[\"«“]([^\"»”\\n]{1,1000})[\"»”]"
    );
    private static final Pattern TMS_STEP_EXPECTED_RESULT_PATTERN = Pattern.compile(
            "(?iUs)(?:expected\\s+result|expected|ожидаем\\S*\\s+результат\\S*|результат\\S*)"
                    + "[^\"«“\\n]{0,240}(?:step|шаг\\S*)\\s*(\\d{1,3})\\b[^\"«“\\n]{0,240}"
                    + "[\"«“]([^\"»”\\n]{1,1000})[\"»”]"
    );
    private static final Pattern TMS_STEP_EXPECTED_RESULT_ALT_PATTERN = Pattern.compile(
            "(?iUs)(?:step|шаг\\S*)\\s*(\\d{1,3})\\b[^\"«“\\n]{0,240}"
                    + "(?:expected\\s+result|expected|ожидаем\\S*\\s+результат\\S*|результат\\S*)"
                    + "[^\"«“\\n]{0,240}"
                    + "[\"«“]([^\"»”\\n]{1,1000})[\"»”]"
    );
    private static final Pattern SCHEDULE_URL_ID_PATTERN = Pattern.compile(
            "(?i)/(?:api/)?(?:schedule|scheduler|scheduled-jobs|jobs)(?:/jobs?)?/(\\d+)"
    );
    private static final Pattern SCHEDULE_TEXT_ID_PATTERN = Pattern.compile(
            "(?iU)(?:scheduled\\s+job|schedule\\s+job|job|задач\\S*|джоб\\S*)"
                    + "[\\s ]*(?:#|id|№|номер)?[\\s ]*(\\d+)"
    );
    private static final Pattern INTEGRATION_URL_ID_PATTERN = Pattern.compile(
            "(?i)/(?:api/)?integrations?/(" + UUID_REGEX + ")"
    );
    private static final Pattern INTEGRATION_TEXT_ID_PATTERN = Pattern.compile(
            "(?iU)(?:integration|integrations|интеграц\\S*)"
                    + "[\\s ]*(?:#|id|№|номер)?[\\s ]*(" + UUID_REGEX + ")"
    );
    private static final Pattern KNOWLEDGE_PAGE_URL_ID_PATTERN = Pattern.compile(
            "(?i)/(?:api/)?(?:knowledge-base|knowledge/pages?)/(" + UUID_REGEX + ")"
    );
    private static final Pattern KNOWLEDGE_PAGE_TEXT_ID_PATTERN = Pattern.compile(
            "(?iU)(?:knowledge\\s+page|kb\\s+page|page|страниц\\S*)"
                    + "[\\s ]*(?:#|id|№|номер)?[\\s ]*(" + UUID_REGEX + ")"
    );
    private static final Pattern AGENT_TASK_URL_ID_PATTERN = Pattern.compile(
            "(?i)/(?:api/)?(?:agent-tasks|task-board/tasks?|agent-task-board/tasks?)/(" + UUID_REGEX + ")"
    );
    private static final Pattern AGENT_TASK_TEXT_ID_PATTERN = Pattern.compile(
            "(?iU)(?:agent\\s+task|task\\s+board\\s+task|агентск\\S*\\s+задач\\S*)"
                    + "[\\s ]*(?:#|id|№|номер)?[\\s ]*(" + UUID_REGEX + ")"
    );
    private static final Pattern SETTING_KEY_PATTERN = Pattern.compile(
            "(?iU)(?:system\\s+setting|setting|settings|настройк\\S*)"
                    + "[\\s ]*(?:key|ключ)?[\\s ]*[:=]?[\\s ]*([A-Za-z0-9_.-]{3,160})"
    );
    private static final Pattern QUOTED_VALUE_PATTERN = Pattern.compile(
            "[\"«“]([^\"»”\\n]{1,1000})[\"»”]"
    );
    private static final Pattern VALUE_AFTER_SEPARATOR_PATTERN = Pattern.compile(
            "(?iU)(?:\\s(?:to|as|на|в)\\s|=|:)\\s*(.+)$"
    );

    public Optional<DeterministicCommandExtraction> parse(String rawText) {
        String text = rawText == null ? "" : rawText.trim();
        if (!MultilingualCommandText.hasText(text)) {
            return Optional.empty();
        }
        return parseTmsTestCase(text)
                .or(() -> parseSchedule(text))
                .or(() -> parseIntegration(text))
                .or(() -> parseKnowledgePage(text))
                .or(() -> parseAgentTask(text))
                .or(() -> parseSystemSettings(text));
    }

    private Optional<DeterministicCommandExtraction> parseTmsTestCase(String rawText) {
        String normalized = MultilingualCommandText.foldForLookup(rawText);
        if (!looksLikeTmsTestCaseCommand(normalized)) {
            return Optional.empty();
        }
        if (hasCreateIntent(normalized)) {
            Optional<DeterministicCommandExtraction> createCommand = parseTmsTestCaseCreate(rawText);
            if (createCommand.isPresent()) {
                return createCommand;
            }
        }
        Optional<DeterministicCommandExtraction> readOnlyLookup = parseTmsTestCaseReadOnlyLookup(rawText, normalized);
        if (readOnlyLookup.isPresent()) {
            return readOnlyLookup;
        }
        String targetId = tmsTestCaseTargetId(rawText).orElse("");
        if (!MultilingualCommandText.hasText(targetId)) {
            return Optional.empty();
        }
        if (hasDeleteIntent(normalized)) {
            return Optional.of(command(
                    DeterministicCommandDomain.TMS,
                    DeterministicCommandIntent.DELETE,
                    "testCase",
                    targetId,
                    "",
                    "",
                    DeterministicCommandRisk.DANGEROUS,
                    rawText
            ));
        }
        if (hasArchiveIntent(normalized)) {
            return Optional.of(command(
                    DeterministicCommandDomain.TMS,
                    DeterministicCommandIntent.ARCHIVE,
                    "testCase",
                    targetId,
                    "",
                    "",
                    DeterministicCommandRisk.HIGH,
                    rawText
            ));
        }
        if (hasCloneIntent(normalized)) {
            return Optional.of(command(
                    DeterministicCommandDomain.TMS,
                    DeterministicCommandIntent.CLONE,
                    "testCase",
                    targetId,
                    "newTitle",
                    commandValue(rawText),
                    DeterministicCommandRisk.LOW,
                    rawText
            ));
        }
        if (hasUpdateIntent(normalized)) {
            Optional<DeterministicCommandExtraction> stepExpectedResultCommand =
                    parseTmsStepExpectedResultUpdate(rawText, targetId);
            if (stepExpectedResultCommand.isPresent()) {
                return stepExpectedResultCommand;
            }
            Optional<DeterministicCommandExtraction> stepUpdateCommand = parseTmsStepUpdate(rawText, targetId);
            if (stepUpdateCommand.isPresent()) {
                return stepUpdateCommand;
            }
            Optional<String> field = TmsTestCaseCommandFields.mentionedIn(rawText);
            String value = commandValue(rawText);
            if (field.isPresent() && MultilingualCommandText.hasText(value)) {
                return Optional.of(command(
                        DeterministicCommandDomain.TMS,
                        DeterministicCommandIntent.UPDATE_FIELD,
                        "testCase",
                        targetId,
                        field.get(),
                        value,
                        DeterministicCommandRisk.LOW,
                        rawText
                ));
            }
        }
        return Optional.empty();
    }

    private Optional<DeterministicCommandExtraction> parseTmsTestCaseReadOnlyLookup(
            String rawText,
            String normalized
    ) {
        if (hasStateChangingTmsIntent(normalized)) {
            return Optional.empty();
        }
        if (!hasTestCaseListIntent(normalized)) {
            return Optional.empty();
        }
        String projectId = tmsProjectTargetId(rawText).orElse("");
        String query = tmsTitleLookupQuery(rawText);
        int limit = tmsTitleLookupLimit(rawText, normalized);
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
                DeterministicCommandDomain.TMS,
                DeterministicCommandIntent.LIST,
                "testCase",
                projectId,
                "title",
                query,
                DeterministicCommandRisk.LOW,
                rawText,
                metadata
        ));
    }

    private Optional<DeterministicCommandExtraction> parseTmsTestCaseCreate(String rawText) {
        String projectId = tmsProjectTargetId(rawText).orElse("");
        String title = tmsCreateTitle(rawText);
        if (!MultilingualCommandText.hasText(title)) {
            return Optional.empty();
        }
        String description = firstPatternValue(TMS_CREATE_DESCRIPTION_PATTERN, rawText);
        String type = firstPatternValue(TMS_CREATE_TYPE_PATTERN, rawText);
        String priority = firstPatternValue(TMS_CREATE_PRIORITY_PATTERN, rawText);
        String expectedResult = tmsCreateExpectedResult(rawText, title);
        Map<String, Object> metadata = metadata(
                "projectId", projectId,
                "title", title,
                "description", description,
                "type", type,
                "priority", priority,
                "expectedResult", expectedResult
        );
        List<Map<String, Object>> steps = tmsNumberedSteps(rawText);
        if (!steps.isEmpty()) {
            metadata.put("steps", steps);
        }
        return Optional.of(command(
                DeterministicCommandDomain.TMS,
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

    private Optional<DeterministicCommandExtraction> parseTmsStepUpdate(String rawText, String targetId) {
        Optional<NumberedStep> step = firstTmsNumberedStep(rawText);
        if (step.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> metadata = metadata();
        metadata.put("stepOrder", step.get().order());
        return Optional.of(command(
                DeterministicCommandDomain.TMS,
                DeterministicCommandIntent.UPDATE_FIELD,
                "testCase",
                targetId,
                TmsTestCaseCommandFields.STEP_ACTION,
                step.get().action(),
                DeterministicCommandRisk.LOW,
                rawText,
                metadata
        ));
    }

    private Optional<DeterministicCommandExtraction> parseTmsStepExpectedResultUpdate(String rawText, String targetId) {
        Optional<NumberedStep> step = firstTmsStepExpectedResult(rawText);
        if (step.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> metadata = metadata();
        metadata.put("stepOrder", step.get().order());
        return Optional.of(command(
                DeterministicCommandDomain.TMS,
                DeterministicCommandIntent.UPDATE_FIELD,
                "testCase",
                targetId,
                TmsTestCaseCommandFields.STEP_EXPECTED_RESULT,
                step.get().action(),
                DeterministicCommandRisk.LOW,
                rawText,
                metadata
        ));
    }

    private Optional<DeterministicCommandExtraction> parseSchedule(String rawText) {
        String normalized = MultilingualCommandText.foldForLookup(rawText);
        if (!looksLikeScheduleCommand(normalized)) {
            return Optional.empty();
        }
        String targetId = scheduleTargetId(rawText).orElse("");
        if (!MultilingualCommandText.hasText(targetId)) {
            return Optional.empty();
        }
        if (hasDeleteIntent(normalized)) {
            return Optional.of(command(
                    DeterministicCommandDomain.SCHEDULE,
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
                    DeterministicCommandDomain.SCHEDULE,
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
                        DeterministicCommandDomain.SCHEDULE,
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

    private Optional<DeterministicCommandExtraction> parseAgentTask(String rawText) {
        String normalized = MultilingualCommandText.foldForLookup(rawText);
        if (!looksLikeAgentTaskCommand(normalized)) {
            return Optional.empty();
        }
        String targetId = agentTaskTargetId(rawText).orElse("");
        if (!MultilingualCommandText.hasText(targetId)) {
            return Optional.empty();
        }
        if (hasDeleteIntent(normalized)) {
            return Optional.of(command(
                    DeterministicCommandDomain.AGENT_TASK_BOARD,
                    DeterministicCommandIntent.DELETE,
                    "agentTask",
                    targetId,
                    "",
                    "",
                    DeterministicCommandRisk.HIGH,
                    rawText
            ));
        }
        String status = agentTaskStatusValue(normalized);
        if (MultilingualCommandText.hasText(status)) {
            return Optional.of(command(
                    DeterministicCommandDomain.AGENT_TASK_BOARD,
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
                        DeterministicCommandDomain.AGENT_TASK_BOARD,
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

    private Optional<DeterministicCommandExtraction> parseKnowledgePage(String rawText) {
        String normalized = MultilingualCommandText.foldForLookup(rawText);
        if (!looksLikeKnowledgePageCommand(normalized)) {
            return Optional.empty();
        }
        String targetId = knowledgePageTargetId(rawText).orElse("");
        if (!MultilingualCommandText.hasText(targetId)) {
            return Optional.empty();
        }
        if (hasDeleteIntent(normalized)) {
            return Optional.of(command(
                    DeterministicCommandDomain.KNOWLEDGE_BASE,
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
                        DeterministicCommandDomain.KNOWLEDGE_BASE,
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

    private Optional<DeterministicCommandExtraction> parseSystemSettings(String rawText) {
        String normalized = MultilingualCommandText.foldForLookup(rawText);
        if (!looksLikeSettingsCommand(normalized)) {
            return Optional.empty();
        }
        String targetId = settingTargetId(rawText).orElse("");
        if (!MultilingualCommandText.hasText(targetId)) {
            return Optional.empty();
        }
        if (hasDisableIntent(normalized)) {
            return Optional.of(command(
                    DeterministicCommandDomain.SETTINGS,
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
                    DeterministicCommandDomain.SETTINGS,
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
                        DeterministicCommandDomain.SETTINGS,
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

    private Optional<DeterministicCommandExtraction> parseIntegration(String rawText) {
        String normalized = MultilingualCommandText.foldForLookup(rawText);
        if (!looksLikeIntegrationCommand(normalized)) {
            return Optional.empty();
        }
        String targetId = integrationTargetId(rawText).orElse("");
        if (!MultilingualCommandText.hasText(targetId)) {
            return Optional.empty();
        }
        if (hasDeleteIntent(normalized)) {
            return Optional.of(command(
                    DeterministicCommandDomain.INTEGRATION,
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
                        DeterministicCommandDomain.INTEGRATION,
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

    private DeterministicCommandExtraction command(
            DeterministicCommandDomain domain,
            DeterministicCommandIntent intent,
            String targetType,
            String targetId,
            String field,
            String value,
            DeterministicCommandRisk risk,
            String rawText
    ) {
        return command(domain, intent, targetType, targetId, field, value, risk, rawText, Map.of("parser", "rule-based"));
    }

    private DeterministicCommandExtraction command(
            DeterministicCommandDomain domain,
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
                domain,
                intent,
                targetType,
                targetId,
                field,
                value,
                risk,
                risk.confirmationRequired(),
                0.9d,
                PARSER_ID,
                rawText,
                metadata == null ? Map.of("parser", "rule-based") : metadata
        );
    }

    private Optional<String> scheduleTargetId(String rawText) {
        Optional<String> urlId = firstGroup(SCHEDULE_URL_ID_PATTERN, rawText);
        if (urlId.isPresent()) {
            return urlId;
        }
        return firstGroup(SCHEDULE_TEXT_ID_PATTERN, rawText);
    }

    private Optional<String> tmsTestCaseTargetId(String rawText) {
        Optional<String> urlId = firstGroup(TMS_TEST_CASE_URL_ID_PATTERN, rawText);
        if (urlId.isPresent()) {
            return urlId;
        }
        return firstGroup(TMS_TEST_CASE_TEXT_ID_PATTERN, rawText);
    }

    private Optional<String> tmsProjectTargetId(String rawText) {
        return firstGroup(TMS_PROJECT_TEXT_ID_PATTERN, rawText);
    }

    private Optional<String> integrationTargetId(String rawText) {
        Optional<String> urlId = firstGroup(INTEGRATION_URL_ID_PATTERN, rawText);
        if (urlId.isPresent()) {
            return urlId;
        }
        return firstGroup(INTEGRATION_TEXT_ID_PATTERN, rawText);
    }

    private Optional<String> knowledgePageTargetId(String rawText) {
        Optional<String> urlId = firstGroup(KNOWLEDGE_PAGE_URL_ID_PATTERN, rawText);
        if (urlId.isPresent()) {
            return urlId;
        }
        return firstGroup(KNOWLEDGE_PAGE_TEXT_ID_PATTERN, rawText);
    }

    private Optional<String> agentTaskTargetId(String rawText) {
        Optional<String> urlId = firstGroup(AGENT_TASK_URL_ID_PATTERN, rawText);
        if (urlId.isPresent()) {
            return urlId;
        }
        return firstGroup(AGENT_TASK_TEXT_ID_PATTERN, rawText);
    }

    private Optional<String> settingTargetId(String rawText) {
        return firstGroup(SETTING_KEY_PATTERN, rawText);
    }

    private Optional<String> firstGroup(Pattern pattern, String rawText) {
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

    private String commandValue(String rawText) {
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

    private String tmsTitleLookupQuery(String rawText) {
        String quoted = firstQuotedValue(rawText);
        if (MultilingualCommandText.hasText(quoted)) {
            return normalizeLookupQuery(quoted);
        }
        Matcher matcher = TMS_TITLE_LOOKUP_QUERY_PATTERN.matcher(rawText);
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
                .replaceAll("[.?!,;:]+$", "")
                .trim();
        return MultilingualCommandText.clean(normalized);
    }

    private int tmsTitleLookupLimit(String rawText, String normalized) {
        Matcher matcher = FIRST_INTEGER_PATTERN.matcher(rawText);
        if (matcher.find()) {
            return boundedLimit(parseInt(matcher.group(1), 20));
        }
        if (containsAny(normalized, "all", "все", "всех")) {
            return 100;
        }
        if (containsAny(normalized, "один", "one")) {
            return 1;
        }
        if (containsAny(normalized, "два", "two")) {
            return 2;
        }
        if (containsAny(normalized, "три", "three")) {
            return 3;
        }
        if (containsAny(normalized, "четыр", "four")) {
            return 4;
        }
        if (containsAny(normalized, "пят", "five")) {
            return 5;
        }
        if (containsAny(normalized, "десят", "ten")) {
            return 10;
        }
        return 20;
    }

    private int boundedLimit(int limit) {
        if (limit <= 0) {
            return 20;
        }
        return Math.min(limit, 100);
    }

    private String tmsCreateTitle(String rawText) {
        String title = firstPatternValue(TMS_CREATE_TITLE_PATTERN, rawText);
        if (MultilingualCommandText.hasText(title)) {
            return title;
        }
        title = firstQuotedValue(rawText);
        if (MultilingualCommandText.hasText(title)) {
            return title;
        }
        return naturalTmsCreateTitle(rawText);
    }

    private String naturalTmsCreateTitle(String rawText) {
        Matcher matcher = TMS_CREATE_NATURAL_TITLE_PATTERN.matcher(rawText);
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
        return uppercaseFirst(value);
    }

    private String uppercaseFirst(String value) {
        if (!MultilingualCommandText.hasText(value)) {
            return "";
        }
        String trimmed = value.trim();
        int firstCodePoint = trimmed.codePointAt(0);
        int firstLength = Character.charCount(firstCodePoint);
        return new StringBuilder()
                .appendCodePoint(Character.toUpperCase(firstCodePoint))
                .append(trimmed.substring(firstLength))
                .toString();
    }

    private String tmsCreateExpectedResult(String rawText, String title) {
        String expectedResult = lastPatternValue(TMS_CREATE_EXPECTED_RESULT_PATTERN, rawText);
        if (MultilingualCommandText.hasText(expectedResult)) {
            return expectedResult;
        }
        List<String> quotedValues = quotedValues(rawText);
        if (quotedValues.size() > 1) {
            String last = quotedValues.get(quotedValues.size() - 1);
            if (!last.equals(title)) {
                return last;
            }
        }
        return "";
    }

    private Optional<NumberedStep> firstTmsNumberedStep(String rawText) {
        List<Map<String, Object>> steps = tmsNumberedSteps(rawText);
        if (steps.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> first = steps.get(0);
        return Optional.of(new NumberedStep(
                intValue(first.get("order"), 0),
                String.valueOf(first.get("action"))
        ));
    }

    private Optional<NumberedStep> firstTmsStepExpectedResult(String rawText) {
        Optional<NumberedStep> direct = firstTmsStepExpectedResult(TMS_STEP_EXPECTED_RESULT_PATTERN, rawText);
        if (direct.isPresent()) {
            return direct;
        }
        return firstTmsStepExpectedResult(TMS_STEP_EXPECTED_RESULT_ALT_PATTERN, rawText);
    }

    private Optional<NumberedStep> firstTmsStepExpectedResult(Pattern pattern, String rawText) {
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

    private List<Map<String, Object>> tmsNumberedSteps(String rawText) {
        Matcher matcher = TMS_NUMBERED_STEP_PATTERN.matcher(rawText);
        Map<Integer, String> stepsByOrder = new LinkedHashMap<>();
        while (matcher.find()) {
            int order = parseInt(matcher.group(1), 0);
            String action = normalizeMetadataValue(matcher.group(2));
            if (order > 0 && MultilingualCommandText.hasText(action)) {
                stepsByOrder.put(order, action);
            }
        }
        if (stepsByOrder.isEmpty()) {
            return List.of();
        }
        return stepsByOrder.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> {
                    Map<String, Object> step = new LinkedHashMap<>();
                    step.put("order", entry.getKey());
                    step.put("action", entry.getValue());
                    return Map.copyOf(step);
                })
                .toList();
    }

    private int intValue(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        return parseInt(value == null ? "" : String.valueOf(value), fallback);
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

    private String firstQuotedValue(String rawText) {
        List<String> values = quotedValues(rawText);
        return values.isEmpty() ? "" : values.get(0);
    }

    private String lastQuotedValue(String rawText) {
        List<String> values = quotedValues(rawText);
        return values.isEmpty() ? "" : values.get(values.size() - 1);
    }

    private List<String> quotedValues(String rawText) {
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

    private String firstPatternValue(Pattern pattern, String rawText) {
        Matcher matcher = pattern.matcher(rawText);
        if (!matcher.find()) {
            return "";
        }
        return normalizeMetadataValue(matcher.group(1));
    }

    private String lastPatternValue(Pattern pattern, String rawText) {
        Matcher matcher = pattern.matcher(rawText);
        String value = "";
        while (matcher.find()) {
            value = matcher.group(1);
        }
        return MultilingualCommandText.hasText(value) ? normalizeMetadataValue(value) : "";
    }

    private String normalizeMetadataValue(String value) {
        return MultilingualCommandText.stripOuterQuotes(value)
                .replaceAll("[\\s ]+$", "")
                .replaceAll("[.,;:]+$", "")
                .trim();
    }

    private Map<String, Object> metadata(String... pairs) {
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

    /**
     * Хранит компактный набор данных Numbered Step, передаваемый внутри контура детерминированных команд agent runtime.
     */
    private record NumberedStep(int order, String action) {
    }

    private boolean looksLikeScheduleCommand(String normalized) {
        return containsAny(
                normalized,
                "schedule",
                "scheduled",
                "scheduler",
                "job",
                "cron",
                "распис",
                "заплан",
                "задач",
                "джоб",
                "крон"
        );
    }

    private boolean looksLikeTmsTestCaseCommand(String normalized) {
        return containsAny(
                normalized,
                "/tms/",
                "/api/v1/tms/test-cases",
                "tms",
                "test case",
                "test-case",
                "testcase",
                "tests",
                "test",
                "тест-кейс",
                "тест кейс",
                "тест"
        );
    }

    private boolean looksLikeIntegrationCommand(String normalized) {
        return containsAny(
                normalized,
                "integration",
                "integrations",
                "интеграц"
        );
    }

    private boolean looksLikeKnowledgePageCommand(String normalized) {
        return containsAny(
                normalized,
                "knowledge page",
                "knowledge-base",
                "knowledge base",
                "kb page",
                "база знан",
                "страниц"
        );
    }

    private boolean looksLikeAgentTaskCommand(String normalized) {
        return containsAny(
                normalized,
                "agent task",
                "agent-tasks",
                "task board task",
                "task-board",
                "agent-task-board",
                "агентск",
                "доска задач"
        );
    }

    private boolean looksLikeSettingsCommand(String normalized) {
        return containsAny(
                normalized,
                "setting",
                "settings",
                "system setting",
                "настройк"
        );
    }

    private boolean hasDeleteIntent(String normalized) {
        return containsEnglishIntent(
                normalized,
                "delete",
                "remove",
                "drop"
        ) || containsAny(
                normalized,
                "удал",
                "сотри"
        );
    }

    private boolean hasDisableIntent(String normalized) {
        return containsEnglishIntent(
                normalized,
                "disable",
                "turn off",
                "deactivate",
                "switch off"
        ) || containsAny(
                normalized,
                "отключ",
                "выключ",
                "деактив"
        );
    }

    private boolean hasUpdateIntent(String normalized) {
        return containsEnglishIntent(
                normalized,
                "change",
                "update",
                "set",
                "rename",
                "edit"
        ) || containsAny(
                normalized,
                "измен",
                "обнов",
                "установ",
                "помен",
                "переим"
        );
    }

    private boolean hasCreateIntent(String normalized) {
        return containsEnglishIntent(
                normalized,
                "create",
                "add",
                "make",
                "new",
                "build",
                "prepare"
        ) || containsAny(
                normalized,
                "созда",
                "добав",
                "сдела",
                "подготов",
                "оформ"
        );
    }

    private boolean hasStateChangingTmsIntent(String normalized) {
        return hasCreateIntent(normalized)
                || hasUpdateIntent(normalized)
                || hasDeleteIntent(normalized)
                || hasArchiveIntent(normalized)
                || hasCloneIntent(normalized);
    }

    private boolean hasTestCaseListIntent(String normalized) {
        boolean readOnlyVerb = containsEnglishIntent(
                normalized,
                "show",
                "list",
                "return",
                "give",
                "get",
                "find",
                "search",
                "display"
        ) || containsAny(
                normalized,
                "покаж",
                "привед",
                "верн",
                "дай",
                "вывед",
                "найд",
                "какие",
                "есть",
                "список",
                "переч"
        );
        boolean asksForNamesOrCases = containsAny(
                normalized,
                "title",
                "titles",
                "name",
                "names",
                "list",
                "test case",
                "testcase",
                "tests",
                "назв",
                "список",
                "переч",
                "существ",
                "есть",
                "тест"
        );
        return readOnlyVerb && asksForNamesOrCases;
    }

    private boolean hasCloneIntent(String normalized) {
        return containsEnglishIntent(
                normalized,
                "clone",
                "copy",
                "duplicate",
                "create copy"
        ) || containsAny(
                normalized,
                "клонир",
                "скопир",
                "дублир",
                "создай коп"
        );
    }

    private boolean hasArchiveIntent(String normalized) {
        return containsEnglishIntent(
                normalized,
                "archive",
                "move to archive"
        ) || containsAny(
                normalized,
                "архив"
        );
    }

    private boolean hasEnableIntent(String normalized) {
        return containsEnglishIntent(
                normalized,
                "enable",
                "turn on",
                "activate",
                "switch on"
        ) || containsAny(
                normalized,
                "включ",
                "актив"
        );
    }

    private String agentTaskStatusValue(String normalized) {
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

    private boolean containsAny(String value, String... needles) {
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

    private boolean containsEnglishIntent(String value, String... needles) {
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
