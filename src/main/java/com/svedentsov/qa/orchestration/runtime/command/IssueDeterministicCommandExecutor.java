package com.svedentsov.qa.orchestration.runtime.command;

import com.svedentsov.qa.issues.api.dto.CreateIssueRequest;
import com.svedentsov.qa.issues.api.dto.IssueResponse;
import com.svedentsov.qa.issues.application.service.IssueAgentCommandService;
import com.svedentsov.qa.issues.application.service.IssueCrudService;
import com.svedentsov.qa.issues.domain.model.AssigneeType;
import com.svedentsov.qa.issues.domain.model.IssuePriority;
import com.svedentsov.qa.issues.domain.model.IssueSeverity;
import com.svedentsov.qa.issues.domain.model.IssueStatus;
import com.svedentsov.qa.issues.domain.model.IssueType;
import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Executes exact, persisted Issues reads and narrowly scoped mutations.
 */
@Component
public class IssueDeterministicCommandExecutor implements DeterministicCommandExecutor {

    private static final Pattern ACTUAL_RESULT = Pattern.compile(
            "(?iUs)(?:actual\\s+result|фактическ\\S*\\s+результат\\S*)"
                    + "\\s*[:=\\-]\\s*(.+?)"
                    + "(?=\\s+(?:expected\\s+result|ожидаем\\S*\\s+результат\\S*)\\s*[:=\\-]|$)"
    );
    private static final Pattern EXPECTED_RESULT = Pattern.compile(
            "(?iUs)(?:expected\\s+result|ожидаем\\S*\\s+результат\\S*)"
                    + "\\s*[:=\\-]\\s*(.+)$"
    );

    private final IssueCrudService issueCrudService;
    private final IssueAgentCommandService issueAgentCommandService;

    public IssueDeterministicCommandExecutor(
            IssueCrudService issueCrudService,
            IssueAgentCommandService issueAgentCommandService
    ) {
        this.issueCrudService = Objects.requireNonNull(issueCrudService, "issueCrudService");
        this.issueAgentCommandService = Objects.requireNonNull(
                issueAgentCommandService,
                "issueAgentCommandService"
        );
    }

    @Override
    public boolean supports(DeterministicCommandExtraction command) {
        return command != null
                && command.domain() == DeterministicCommandDomain.ISSUES
                && "issue".equals(command.targetType())
                && (command.intent() == DeterministicCommandIntent.LIST
                || command.intent() == DeterministicCommandIntent.CREATE
                || command.intent() == DeterministicCommandIntent.UPDATE_STATUS);
    }

    @Override
    public DeterministicCommandValidationResult validate(DeterministicCommandExecutionRequest request) {
        if (request == null || request.command() == null) {
            return DeterministicCommandValidationResult.invalid("Команда Issues не задана.");
        }
        DeterministicCommandExtraction command = request.command();
        if (command.intent() == DeterministicCommandIntent.CREATE) {
            if (parseUuid(projectId(command)) == null) {
                return DeterministicCommandValidationResult.invalid(
                        "Не могу создать задачу без корректного UUID проекта."
                );
            }
            if (!MultilingualCommandText.hasText(metadataText(command, "title"))) {
                return DeterministicCommandValidationResult.invalid(
                        "Не могу создать задачу без названия."
                );
            }
            return DeterministicCommandValidationResult.ok();
        }
        if (parseUuid(command.targetId()) == null) {
            return DeterministicCommandValidationResult.invalid(
                    "Некорректная ссылка на задачу Issues: ожидается UUID после /issues/."
            );
        }
        if (command.intent() == DeterministicCommandIntent.UPDATE_STATUS
                && issueStatus(targetStatus(command)) == null) {
            return DeterministicCommandValidationResult.invalid(
                    "Не указан поддерживаемый целевой статус задачи Issues."
            );
        }
        return DeterministicCommandValidationResult.ok();
    }

    @Override
    public Mono<DeterministicCommandExecutionResult> execute(DeterministicCommandExecutionRequest request) {
        return switch (request.command().intent()) {
            case LIST -> readIssue(request.command());
            case CREATE -> createIssue(request.command());
            case UPDATE_STATUS -> updateStatusAndComment(request.command());
            default -> Mono.just(DeterministicCommandExecutionResult.unsupported(
                    "Эта операция Issues не поддерживается."
            ));
        };
    }

    private Mono<DeterministicCommandExecutionResult> readIssue(
            DeterministicCommandExtraction command
    ) {
        UUID issueId = parseUuid(command.targetId());
        return issueCrudService.getIssue(issueId)
                .map(issue -> issue.status() == IssueStatus.ARCHIVED
                        ? archivedOrMissing(issueId)
                        : readResult(command, issue))
                .onErrorResume(
                        NotFoundException.class,
                        ignored -> Mono.just(missing(issueId))
                );
    }

    private Mono<DeterministicCommandExecutionResult> createIssue(
            DeterministicCommandExtraction command
    ) {
        UUID projectId = parseUuid(projectId(command));
        String title = metadataText(command, "title");
        String actual = metadataText(command, "actualResult");
        String expected = metadataText(command, "expectedResult");
        String description = description(actual, expected);
        return currentIdentity()
                .flatMap(identity -> issueCrudService.createIssue(
                        new CreateIssueRequest(
                                projectId,
                                title,
                                description,
                                IssueType.BUG,
                                IssuePriority.MEDIUM,
                                IssueSeverity.MAJOR,
                                IssueStatus.OPEN,
                                AssigneeType.UNASSIGNED,
                                null,
                                identity.userUuid(),
                                null,
                                null,
                                null
                        ),
                        identity.actorId()
                ))
                .map(issue -> {
                    String url = issueUrl(issue.id(), "");
                    Map<String, Object> details = baseDetails(command, issue, url);
                    details.put("created", true);
                    details.put("actualResult", actual);
                    details.put("expectedResult", expected);
                    return new DeterministicCommandExecutionResult(
                            DeterministicCommandExecutionStatus.EXECUTED,
                            "Создан дефект [" + issue.key() + "](" + url + ")"
                                    + " в проекте " + issue.projectId() + ".",
                            null,
                            issue.id().toString(),
                            details
                    );
                });
    }

    private Mono<DeterministicCommandExecutionResult> updateStatusAndComment(
            DeterministicCommandExtraction command
    ) {
        UUID issueId = parseUuid(command.targetId());
        IssueStatus status = issueStatus(targetStatus(command));
        String comment = metadataText(command, "comment");
        return currentIdentity()
                .flatMap(identity -> issueAgentCommandService.changeStatusAndAddComment(
                        issueId,
                        status,
                        comment,
                        identity.actorId()
                ))
                .map(mutation -> {
                    IssueResponse before = mutation.before();
                    IssueResponse after = mutation.after();
                    String url = issueUrl(after.id(), metadataText(command, "issueUrl"));
                    Map<String, Object> details = baseDetails(command, after, url);
                    details.put("atomic", true);
                    details.put("oldStatus", before.status().name());
                    details.put("newStatus", after.status().name());
                    details.put("commentAdded", mutation.comment().id() != null);
                    if (mutation.comment().id() != null) {
                        details.put("commentId", mutation.comment().id().toString());
                    }
                    StringBuilder summary = new StringBuilder()
                            .append("Статус задачи [")
                            .append(after.key())
                            .append("](")
                            .append(url)
                            .append(") изменён с ")
                            .append(before.status())
                            .append(" на ")
                            .append(after.status())
                            .append('.');
                    if (mutation.comment().id() != null) {
                        summary.append(" Комментарий добавлен: «")
                                .append(comment)
                                .append("».");
                    }
                    summary.append(" Другие поля задачи не изменялись.");
                    return new DeterministicCommandExecutionResult(
                            DeterministicCommandExecutionStatus.EXECUTED,
                            summary.toString(),
                            before.status().name(),
                            after.status().name(),
                            details
                    );
                })
                .onErrorResume(
                        NotFoundException.class,
                        ignored -> Mono.just(missing(issueId))
                );
    }

    private DeterministicCommandExecutionResult readResult(
            DeterministicCommandExtraction command,
            IssueResponse issue
    ) {
        String url = issueUrl(issue.id(), metadataText(command, "issueUrl"));
        IssueFacts facts = facts(issue.description());
        StringBuilder summary = new StringBuilder()
                .append("Задача [")
                .append(issue.key())
                .append("](")
                .append(url)
                .append("): ключ ")
                .append(issue.key())
                .append(", текущий статус ")
                .append(issue.status())
                .append(" (")
                .append(localizedStatus(issue.status()))
                .append(").");
        if (MultilingualCommandText.hasText(facts.actual())
                && MultilingualCommandText.hasText(facts.expected())) {
            summary.append(" Фактическое поведение: ")
                    .append(facts.actual())
                    .append(" Требование: ")
                    .append(facts.expected());
        } else if (MultilingualCommandText.hasText(issue.description())) {
            summary.append(" Описание расхождения: ")
                    .append(issue.description().trim());
        }
        Map<String, Object> details = baseDetails(command, issue, url);
        details.put("readOnly", true);
        details.put("evidenceType", "ISSUE_ENTITY_READ");
        details.put("sourceCount", 1);
        details.put("actualResult", facts.actual());
        details.put("expectedResult", facts.expected());
        return new DeterministicCommandExecutionResult(
                DeterministicCommandExecutionStatus.EXECUTED,
                summary.toString(),
                null,
                issue.id().toString(),
                details
        );
    }

    private Map<String, Object> baseDetails(
            DeterministicCommandExtraction command,
            IssueResponse issue,
            String url
    ) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("domain", command.domain().name());
        details.put("intent", command.intent().name());
        details.put("issueId", issue.id().toString());
        details.put("issueKey", issue.key());
        details.put("projectId", issue.projectId().toString());
        details.put("status", issue.status().name());
        details.put("url", url);
        return details;
    }

    private DeterministicCommandExecutionResult missing(UUID issueId) {
        return DeterministicCommandExecutionResult.validationFailed(
                "Задача Issues с ID " + issueId + " не найдена."
        );
    }

    private DeterministicCommandExecutionResult archivedOrMissing(UUID issueId) {
        return DeterministicCommandExecutionResult.validationFailed(
                "Задача Issues с ID " + issueId + " не найдена или архивирована."
        );
    }

    private String description(String actual, String expected) {
        StringBuilder value = new StringBuilder();
        if (MultilingualCommandText.hasText(actual)) {
            value.append("Фактический результат: ").append(actual.trim());
        }
        if (MultilingualCommandText.hasText(expected)) {
            if (!value.isEmpty()) {
                value.append('\n');
            }
            value.append("Ожидаемый результат: ").append(expected.trim());
        }
        return value.toString();
    }

    private IssueFacts facts(String description) {
        String value = description == null ? "" : description.trim();
        return new IssueFacts(group(ACTUAL_RESULT, value), group(EXPECTED_RESULT, value));
    }

    private String group(Pattern pattern, String value) {
        Matcher matcher = pattern.matcher(value);
        return matcher.find() ? matcher.group(1).trim() : "";
    }

    private String localizedStatus(IssueStatus status) {
        return switch (status) {
            case OPEN -> "Открыто";
            case IN_PROGRESS -> "В работе";
            case IN_REVIEW -> "На проверке";
            case RESOLVED -> "Решено";
            case CLOSED -> "Закрыто";
            case BLOCKED -> "Заблокировано";
            case REJECTED -> "Отклонено";
            case DEFERRED -> "Отложено";
            case CANCELLED -> "Отменено";
            case ARCHIVED -> "В архиве";
        };
    }

    private Mono<ActorIdentity> currentIdentity() {
        return Mono.deferContextual(contextView -> {
            if (!contextView.hasKey(RequestIdentity.CONTEXT_KEY)) {
                return Mono.error(new IllegalStateException(
                        "Trusted request identity is required for an Issues mutation"
                ));
            }
            RequestIdentity identity = contextView.get(RequestIdentity.CONTEXT_KEY);
            UUID userId = parseUuid(identity.userId());
            if (userId == null) {
                return Mono.error(new IllegalStateException(
                        "Trusted user UUID is required for an Issues mutation"
                ));
            }
            return Mono.just(new ActorIdentity(userId.toString(), userId));
        });
    }

    private String issueUrl(UUID issueId, String requestedUrl) {
        if (MultilingualCommandText.hasText(requestedUrl)
                && requestedUrl.toLowerCase(Locale.ROOT).contains("/issues/")) {
            return requestedUrl.trim();
        }
        return "/issues/" + issueId;
    }

    private String projectId(DeterministicCommandExtraction command) {
        String value = metadataText(command, "projectId");
        return MultilingualCommandText.hasText(value) ? value : command.targetId();
    }

    private String targetStatus(DeterministicCommandExtraction command) {
        String value = metadataText(command, "targetStatus");
        return MultilingualCommandText.hasText(value) ? value : command.value();
    }

    private String metadataText(DeterministicCommandExtraction command, String key) {
        if (command == null || command.metadata() == null) {
            return "";
        }
        Object value = command.metadata().get(key);
        return value == null ? "" : MultilingualCommandText.clean(String.valueOf(value));
    }

    private IssueStatus issueStatus(String value) {
        if (!MultilingualCommandText.hasText(value)) {
            return null;
        }
        try {
            return IssueStatus.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private UUID parseUuid(String value) {
        if (!MultilingualCommandText.hasText(value)) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private record ActorIdentity(String actorId, UUID userUuid) {
    }

    private record IssueFacts(String actual, String expected) {
    }
}
