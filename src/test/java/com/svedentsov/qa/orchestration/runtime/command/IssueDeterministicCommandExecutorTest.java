package com.svedentsov.qa.orchestration.runtime.command;

import com.svedentsov.qa.issues.api.dto.CreateIssueRequest;
import com.svedentsov.qa.issues.api.dto.IssueCommentDto;
import com.svedentsov.qa.issues.api.dto.IssueResponse;
import com.svedentsov.qa.issues.application.service.IssueAgentCommandService;
import com.svedentsov.qa.issues.application.service.IssueCrudService;
import com.svedentsov.qa.issues.domain.model.AssigneeType;
import com.svedentsov.qa.issues.domain.model.IssuePriority;
import com.svedentsov.qa.issues.domain.model.IssueSeverity;
import com.svedentsov.qa.issues.domain.model.IssueStatus;
import com.svedentsov.qa.issues.domain.model.IssueType;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IssueDeterministicCommandExecutorTest {

    private static final UUID ISSUE_ID =
            UUID.fromString("a181c3ec-8981-4160-98c1-9ced6f877f3e");
    private static final UUID PROJECT_ID =
            UUID.fromString("25f2ff16-4aa4-43e3-83fc-a9ed894becdc");
    private static final UUID USER_ID =
            UUID.fromString("4f22aeaa-7535-4aaa-b4b7-2484659122c4");

    @Test
    void readsPersistedIssueFactsAndReturnsCanonicalLink() {
        IssueCrudService crud = mock(IssueCrudService.class);
        IssueAgentCommandService mutations = mock(IssueAgentCommandService.class);
        when(crud.getIssue(ISSUE_ID)).thenReturn(Mono.just(issue(
                IssueStatus.OPEN,
                "Код требования: REQ-AE2E. Фактический результат: форма принимает 38 единиц товара. "
                        + "Ожидаемый результат: обычный пользователь может добавить не более 37 единиц."
        )));
        IssueDeterministicCommandExecutor executor =
                new IssueDeterministicCommandExecutor(crud, mutations);

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(
                        readCommand("http://localhost:8080/issues/" + ISSUE_ID))))
                .assertNext(result -> {
                    assertThat(result.status())
                            .isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                    assertThat(result.summary())
                            .contains("ISS-A181C3EC", "OPEN", "Открыто")
                            .contains("форма принимает 38 единиц товара")
                            .contains("не более 37 единиц")
                            .contains("http://localhost:8080/issues/" + ISSUE_ID);
                    assertThat(result.details())
                            .containsEntry("issueId", ISSUE_ID.toString())
                            .containsEntry("evidenceType", "ISSUE_ENTITY_READ")
                            .containsEntry("sourceCount", 1)
                            .containsEntry("readOnly", true);
                })
                .verifyComplete();
    }

    @Test
    void hidesArchivedIssueContentBehindTypedNotFoundResult() {
        IssueCrudService crud = mock(IssueCrudService.class);
        IssueAgentCommandService mutations = mock(IssueAgentCommandService.class);
        when(crud.getIssue(ISSUE_ID)).thenReturn(Mono.just(issue(
                IssueStatus.ARCHIVED,
                "SECRET_ARCHIVED_DESCRIPTION"
        )));
        IssueDeterministicCommandExecutor executor =
                new IssueDeterministicCommandExecutor(crud, mutations);

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(
                        readCommand("/issues/" + ISSUE_ID))))
                .assertNext(result -> {
                    assertThat(result.status())
                            .isEqualTo(DeterministicCommandExecutionStatus.VALIDATION_FAILED);
                    assertThat(result.summary())
                            .contains("не найдена или архивирована")
                            .doesNotContain("SECRET_ARCHIVED_DESCRIPTION", "ISS-A181C3EC");
                })
                .verifyComplete();
    }

    @Test
    void rejectsMalformedIssueIdBeforeRepositoryAccess() {
        IssueCrudService crud = mock(IssueCrudService.class);
        IssueAgentCommandService mutations = mock(IssueAgentCommandService.class);
        IssueDeterministicCommandExecutor executor =
                new IssueDeterministicCommandExecutor(crud, mutations);
        DeterministicCommandValidationResult validation = executor.validate(
                new DeterministicCommandExecutionRequest(new DeterministicCommandExtraction(
                        DeterministicCommandDomain.ISSUES,
                        DeterministicCommandIntent.LIST,
                        "issue",
                        "not-a-uuid",
                        "id",
                        "not-a-uuid",
                        DeterministicCommandRisk.LOW,
                        false,
                        0.9d,
                        "test",
                        "read malformed issue",
                        Map.of()
                ))
        );

        assertThat(validation.valid()).isFalse();
        assertThat(validation.message()).contains("Некорректная ссылка");
    }

    @Test
    void createsBugWithExactFactsAndTrustedReporter() {
        IssueCrudService crud = mock(IssueCrudService.class);
        IssueAgentCommandService mutations = mock(IssueAgentCommandService.class);
        when(crud.createIssue(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(USER_ID.toString())))
                .thenReturn(Mono.just(issue(IssueStatus.OPEN,
                        "Фактический результат: значение 38 принимается\n"
                                + "Ожидаемый результат: значение 38 отклоняется")));
        IssueDeterministicCommandExecutor executor =
                new IssueDeterministicCommandExecutor(crud, mutations);

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(
                                createCommand()))
                        .contextWrite(context -> context.put(
                                RequestIdentity.CONTEXT_KEY,
                                new RequestIdentity("owner", USER_ID.toString(), List.of(), List.of())
                        )))
                .assertNext(result -> {
                    assertThat(result.status())
                            .isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                    assertThat(result.summary()).contains("Создан дефект", "/issues/" + ISSUE_ID);
                    assertThat(result.details()).containsEntry("created", true);
                })
                .verifyComplete();

        ArgumentCaptor<CreateIssueRequest> request =
                ArgumentCaptor.forClass(CreateIssueRequest.class);
        verify(crud).createIssue(request.capture(), org.mockito.ArgumentMatchers.eq(USER_ID.toString()));
        assertThat(request.getValue().projectId()).isEqualTo(PROJECT_ID);
        assertThat(request.getValue().type()).isEqualTo(IssueType.BUG);
        assertThat(request.getValue().priority()).isEqualTo(IssuePriority.MEDIUM);
        assertThat(request.getValue().severity()).isEqualTo(IssueSeverity.MAJOR);
        assertThat(request.getValue().status()).isEqualTo(IssueStatus.OPEN);
        assertThat(request.getValue().assigneeType()).isEqualTo(AssigneeType.UNASSIGNED);
        assertThat(request.getValue().reporterId()).isEqualTo(USER_ID);
        assertThat(request.getValue().description())
                .contains("Фактический результат: значение 38 принимается")
                .contains("Ожидаемый результат: значение 38 отклоняется");
    }

    @Test
    void updatesStatusAndCommentThroughAtomicApplicationBoundary() {
        IssueCrudService crud = mock(IssueCrudService.class);
        IssueAgentCommandService mutations = mock(IssueAgentCommandService.class);
        IssueResponse before = issue(IssueStatus.OPEN, "description");
        IssueResponse after = issue(IssueStatus.IN_PROGRESS, "description");
        UUID commentId = UUID.fromString("8150e4de-f439-40f8-a185-8d3457e609c0");
        String comment = "Дефект воспроизведён на границе 37/38, начат анализ проверки лимита";
        when(mutations.changeStatusAndAddComment(
                ISSUE_ID,
                IssueStatus.IN_PROGRESS,
                comment,
                USER_ID.toString()
        )).thenReturn(Mono.just(new IssueAgentCommandService.StatusCommentMutation(
                before,
                after,
                new IssueCommentDto(
                        commentId,
                        ISSUE_ID,
                        comment,
                        USER_ID.toString(),
                        OffsetDateTime.parse("2026-07-27T08:00:00Z"),
                        null,
                        null
                )
        )));
        IssueDeterministicCommandExecutor executor =
                new IssueDeterministicCommandExecutor(crud, mutations);

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(
                                updateCommand(comment)))
                        .contextWrite(context -> context.put(
                                RequestIdentity.CONTEXT_KEY,
                                new RequestIdentity("owner", USER_ID.toString(), List.of(), List.of())
                        )))
                .assertNext(result -> {
                    assertThat(result.status())
                            .isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                    assertThat(result.summary())
                            .contains("OPEN", "IN_PROGRESS", comment)
                            .contains("Другие поля задачи не изменялись");
                    assertThat(result.details())
                            .containsEntry("atomic", true)
                            .containsEntry("commentId", commentId.toString())
                            .containsEntry("oldStatus", "OPEN")
                            .containsEntry("newStatus", "IN_PROGRESS");
                })
                .verifyComplete();
    }

    private DeterministicCommandExtraction readCommand(String url) {
        return new DeterministicCommandExtraction(
                DeterministicCommandDomain.ISSUES,
                DeterministicCommandIntent.LIST,
                "issue",
                ISSUE_ID.toString(),
                "id",
                ISSUE_ID.toString(),
                DeterministicCommandRisk.LOW,
                false,
                0.9d,
                "test",
                "read issue",
                Map.of("issueUrl", url)
        );
    }

    private DeterministicCommandExtraction createCommand() {
        return new DeterministicCommandExtraction(
                DeterministicCommandDomain.ISSUES,
                DeterministicCommandIntent.CREATE,
                "issue",
                PROJECT_ID.toString(),
                "title",
                "[RUN] Форма принимает количество товара выше допустимого",
                DeterministicCommandRisk.MEDIUM,
                false,
                0.9d,
                "test",
                "create issue",
                Map.of(
                        "projectId", PROJECT_ID.toString(),
                        "title", "[RUN] Форма принимает количество товара выше допустимого",
                        "actualResult", "значение 38 принимается",
                        "expectedResult", "значение 38 отклоняется"
                )
        );
    }

    private DeterministicCommandExtraction updateCommand(String comment) {
        return new DeterministicCommandExtraction(
                DeterministicCommandDomain.ISSUES,
                DeterministicCommandIntent.UPDATE_STATUS,
                "issue",
                ISSUE_ID.toString(),
                "status",
                "IN_PROGRESS",
                DeterministicCommandRisk.MEDIUM,
                false,
                0.9d,
                "test",
                "update issue",
                Map.of(
                        "targetStatus", "IN_PROGRESS",
                        "comment", comment,
                        "issueUrl", "http://localhost:8080/issues/" + ISSUE_ID
                )
        );
    }

    private IssueResponse issue(IssueStatus status, String description) {
        return new IssueResponse(
                ISSUE_ID,
                "ISS-A181C3EC",
                PROJECT_ID,
                "[RUN] Ошибка лимита",
                null,
                description,
                IssueType.BUG,
                IssuePriority.MEDIUM,
                IssueSeverity.MAJOR,
                status,
                null,
                AssigneeType.UNASSIGNED,
                null,
                null,
                USER_ID,
                null,
                null,
                null,
                null,
                USER_ID.toString(),
                OffsetDateTime.parse("2026-07-27T07:00:00Z"),
                USER_ID.toString(),
                OffsetDateTime.parse("2026-07-27T08:00:00Z"),
                null,
                0,
                List.of()
        );
    }
}
