package com.svedentsov.qa.orchestration.runtime.command;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses exact Issues reads and narrowly scoped Issues mutations before model planning.
 */
@Component
final class IssuesDeterministicCommandParser extends MultilingualCommandParserSupport {

    private static final Pattern ISSUE_REFERENCE = Pattern.compile(
            "(?iU)((?:https?://[^\\s/]+)?/(?:api/v1/)?issues/([^\\s/?#)\\],;]*))"
    );
    private static final Pattern PROJECT_REFERENCE = Pattern.compile(
            "(?iU)(?:project(?:\\s+id)?|projectId|проект\\S*)"
                    + "[\\s\u00A0]*(?:#|id|№|:|=)?[\\s\u00A0]*(" + UUID_REGEX + ")"
    );
    private static final Pattern ACTUAL_RESULT = Pattern.compile(
            "(?iUs)(?:actual\\s+result|фактическ\\S*\\s+результат\\S*)"
                    + "\\s*[:=\\-]\\s*(.+?)"
                    + "(?=\\s+(?:expected\\s+result|ожидаем\\S*\\s+результат\\S*)\\s*[:=\\-]|$)"
    );
    private static final Pattern EXPECTED_RESULT = Pattern.compile(
            "(?iUs)(?:expected\\s+result|ожидаем\\S*\\s+результат\\S*)"
                    + "\\s*[:=\\-]\\s*(.+?)"
                    + "(?=\\s+(?:верн\\S*\\s+ссылк\\S*|return\\s+(?:a\\s+)?link)\\b|$)"
    );
    private static final Pattern COMMENT = Pattern.compile(
            "(?iUs)(?:добав\\S*\\s+комментар\\S*|add\\s+(?:a\\s+)?comment)"
                    + "\\s*[:=\\-]?\\s*[\"«“]([^\"»”\\n]{1,4000})[\"»”]"
    );
    private static final Pattern REQUIREMENT_CODE = Pattern.compile(
            "(?iU)(?<![\\p{L}\\p{N}_])(REQ-[A-Z0-9][A-Z0-9\\-]{2,127})(?![\\p{L}\\p{N}_])"
    );
    private static final Pattern MAXIMUM_ALLOWED = Pattern.compile(
            "(?iU)(?:не\\s+более|максимум|at\\s+most|maximum(?:\\s+of)?)\\s+(\\d{1,9})"
    );
    private static final Pattern ACTUALLY_ACCEPTED = Pattern.compile(
            "(?iU)(?:форма\\s+(?:фактически\\s+)?принимает|"
                    + "фактически\\s+принимается|actually\\s+accepts?|form\\s+accepts?)\\s+(\\d{1,9})"
    );

    IssuesDeterministicCommandParser() {
        super("issues-command-parser-v1", DeterministicCommandDomain.ISSUES, 15);
    }

    @Override
    public Optional<DeterministicCommandExtraction> parse(String rawText) {
        String normalized = MultilingualCommandText.foldForLookup(rawText);
        if (looksLikeDefectJourneyApproval(normalized)) {
            return Optional.of(command(
                    DeterministicCommandIntent.APPROVE,
                    "issueDefectJourney",
                    "",
                    "approval",
                    "APPROVED",
                    DeterministicCommandRisk.MEDIUM,
                    rawText,
                    metadata("journey", "CHAT_CONFIRMED_DEFECT")
            ));
        }
        if (looksLikeDefectJourneyPreview(normalized)) {
            String requirementCode = firstGroup(REQUIREMENT_CODE, rawText).orElse("");
            String maximumAllowed = firstGroup(MAXIMUM_ALLOWED, rawText).orElse("");
            String actuallyAccepted = firstGroup(ACTUALLY_ACCEPTED, rawText).orElse("");
            String projectId = firstGroup(PROJECT_REFERENCE, rawText).orElse("");
            Map<String, Object> metadata = metadata(
                    "journey", "CHAT_CONFIRMED_DEFECT",
                    "requirementCode", requirementCode,
                    "maximumAllowed", maximumAllowed,
                    "actuallyAccepted", actuallyAccepted,
                    "projectId", projectId
            );
            return Optional.of(command(
                    DeterministicCommandIntent.CREATE,
                    "issueDefectJourney",
                    requirementCode,
                    "preview",
                    requirementCode,
                    DeterministicCommandRisk.LOW,
                    rawText,
                    metadata
            ));
        }

        Optional<IssueReference> reference = issueReference(rawText);
        if (reference.isPresent()) {
            String targetStatus = targetStatus(normalized);
            String comment = firstPatternValue(COMMENT, rawText);
            if ((hasUpdateIntent(normalized) || MultilingualCommandText.hasText(comment))
                    && (MultilingualCommandText.hasText(targetStatus)
                    || MultilingualCommandText.hasText(comment))) {
                Map<String, Object> metadata = metadata(
                        "issueUrl", reference.get().url(),
                        "targetStatus", targetStatus,
                        "comment", comment
                );
                return Optional.of(command(
                        DeterministicCommandIntent.UPDATE_STATUS,
                        "issue",
                        reference.get().id(),
                        "status",
                        targetStatus,
                        DeterministicCommandRisk.MEDIUM,
                        rawText,
                        metadata
                ));
            }
            Map<String, Object> metadata = metadata("issueUrl", reference.get().url());
            return Optional.of(command(
                    DeterministicCommandIntent.LIST,
                    "issue",
                    reference.get().id(),
                    "id",
                    reference.get().id(),
                    DeterministicCommandRisk.LOW,
                    rawText,
                    metadata
            ));
        }

        if (!looksLikeIssueCreate(normalized)) {
            return Optional.empty();
        }
        String projectId = firstGroup(PROJECT_REFERENCE, rawText).orElse("");
        if (!MultilingualCommandText.hasText(projectId)) {
            return Optional.empty();
        }
        String title = firstQuotedValue(rawText);
        if (!MultilingualCommandText.hasText(title)) {
            return Optional.empty();
        }
        String actualResult = firstPatternValue(ACTUAL_RESULT, rawText);
        String expectedResult = firstPatternValue(EXPECTED_RESULT, rawText);
        Map<String, Object> metadata = metadata(
                "projectId", projectId,
                "title", title,
                "actualResult", actualResult,
                "expectedResult", expectedResult,
                "type", "BUG",
                "priority", "MEDIUM",
                "severity", "MAJOR"
        );
        return Optional.of(command(
                DeterministicCommandIntent.CREATE,
                "issue",
                projectId,
                "title",
                title,
                DeterministicCommandRisk.MEDIUM,
                rawText,
                metadata
        ));
    }

    private Optional<IssueReference> issueReference(String rawText) {
        Matcher matcher = ISSUE_REFERENCE.matcher(rawText);
        if (!matcher.find()) {
            return Optional.empty();
        }
        String url = trimTrailingPunctuation(MultilingualCommandText.clean(matcher.group(1)));
        String id = trimTrailingPunctuation(MultilingualCommandText.clean(matcher.group(2)));
        return Optional.of(new IssueReference(
                url,
                id
        ));
    }

    private String trimTrailingPunctuation(String value) {
        return value == null ? "" : value.replaceAll("[.!,:;]+$", "");
    }

    private boolean looksLikeIssueCreate(String normalized) {
        boolean issueNoun = containsAny(
                normalized,
                "дефект", "баг", "задач", "issue", "bug"
        );
        boolean createVerb = hasCreateIntent(normalized)
                || containsAny(normalized, "зафиксир", "зарегистрир");
        return issueNoun && createVerb;
    }

    private boolean looksLikeDefectJourneyPreview(String normalized) {
        return containsAny(normalized, "дефект", "bug", "defect")
                && containsAny(normalized, "issues", "issue")
                && containsAny(normalized, "после моего подтверждения", "after my confirmation")
                && containsAny(normalized, "подготов", "воспроизвод", "reproduc", "prepare");
    }

    private boolean looksLikeDefectJourneyApproval(String normalized) {
        return containsAny(normalized, "подтверждаю", "confirm", "confirmed")
                && containsAny(normalized, "дефект", "bug", "defect")
                && containsAny(normalized, "issues", "issue")
                && containsAny(
                        normalized,
                        "зафиксир", "оформ", "созда", "зарегистрир",
                        "record", "create", "file"
                );
    }

    private String targetStatus(String normalized) {
        if (containsAny(normalized, "in_progress", "in progress", "в работе", "в работу")) {
            return "IN_PROGRESS";
        }
        if (containsAny(normalized, "in_review", "in review", "на проверке", "на ревью")) {
            return "IN_REVIEW";
        }
        if (containsAny(normalized, "resolved", "решена", "решено", "выполнена", "выполнено")) {
            return "RESOLVED";
        }
        if (containsAny(normalized, "closed", "закрыта", "закрыто")) {
            return "CLOSED";
        }
        if (containsAny(normalized, "blocked", "заблокирована", "заблокировано")) {
            return "BLOCKED";
        }
        if (containsAny(normalized, "rejected", "отклонена", "отклонено")) {
            return "REJECTED";
        }
        if (containsAny(normalized, "open", "открыта", "открыто")) {
            return "OPEN";
        }
        return "";
    }

    private record IssueReference(String url, String id) {
    }
}
