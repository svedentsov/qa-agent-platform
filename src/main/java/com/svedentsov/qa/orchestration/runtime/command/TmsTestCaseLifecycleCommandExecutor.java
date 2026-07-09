package com.svedentsov.qa.orchestration.runtime.command;

import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.tms.application.service.TestCaseCrudService;
import com.svedentsov.qa.tms.application.service.TestCaseWorkflowService;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;

/**
 * Описывает вложенный компонент TMS Test Case Lifecycle Command Executor, используемый в контуре детерминированных команд agent runtime.
 */
@Component
public class TmsTestCaseLifecycleCommandExecutor implements DeterministicCommandExecutor {

    private final TestCaseCrudService testCaseCrudService;
    private final TestCaseWorkflowService workflowService;

    public TmsTestCaseLifecycleCommandExecutor(
            TestCaseCrudService testCaseCrudService,
            TestCaseWorkflowService workflowService
    ) {
        this.testCaseCrudService = testCaseCrudService;
        this.workflowService = workflowService;
    }

    @Override
    public boolean supports(DeterministicCommandExtraction command) {
        return command != null
                && command.domain() == DeterministicCommandDomain.TMS
                && "testCase".equals(command.targetType())
                && (command.intent() == DeterministicCommandIntent.DELETE
                || command.intent() == DeterministicCommandIntent.ARCHIVE);
    }

    @Override
    public DeterministicCommandValidationResult validate(DeterministicCommandExecutionRequest request) {
        DeterministicCommandExtraction command = request.command();
        if (!MultilingualCommandText.hasText(command.targetId())) {
            return DeterministicCommandValidationResult.invalid("TMS test case id is required for lifecycle command.");
        }
        if (parseUuid(command.targetId()) == null) {
            return DeterministicCommandValidationResult.invalid("TMS test case id has invalid UUID format.");
        }
        return DeterministicCommandValidationResult.ok();
    }

    @Override
    public Mono<DeterministicCommandExecutionResult> execute(DeterministicCommandExecutionRequest request) {
        DeterministicCommandExtraction command = request.command();
        UUID testCaseId = parseUuid(command.targetId());
        return currentUserId()
                .flatMap(userId -> {
                    if (command.intent() == DeterministicCommandIntent.DELETE) {
                        return delete(testCaseId, userId, command);
                    }
                    return archive(testCaseId, userId, command);
                });
    }

    private Mono<DeterministicCommandExecutionResult> delete(
            UUID testCaseId,
            String userId,
            DeterministicCommandExtraction command
    ) {
        return testCaseCrudService.deleteTestCase(testCaseId, userId)
                .thenReturn(DeterministicCommandExecutionResult.executed(
                        String.valueOf(testCaseId),
                        null,
                        Map.of(
                                "testCaseId", String.valueOf(testCaseId),
                                "action", "delete",
                                "domain", command.domain().name(),
                                "intent", command.intent().name()
                        )
                ));
    }

    private Mono<DeterministicCommandExecutionResult> archive(
            UUID testCaseId,
            String userId,
            DeterministicCommandExtraction command
    ) {
        return workflowService.archive(testCaseId, userId)
                .map(testCase -> DeterministicCommandExecutionResult.executed(
                        null,
                        String.valueOf(testCase.getStatus()),
                        Map.of(
                                "testCaseId", String.valueOf(testCaseId),
                                "action", "archive",
                                "status", String.valueOf(testCase.getStatus()),
                                "domain", command.domain().name(),
                                "intent", command.intent().name()
                        )
                ));
    }

    private Mono<String> currentUserId() {
        return Mono.deferContextual(contextView -> {
            if (contextView.hasKey(RequestIdentity.CONTEXT_KEY)) {
                RequestIdentity identity = contextView.get(RequestIdentity.CONTEXT_KEY);
                if (MultilingualCommandText.hasText(identity.userId())) {
                    return Mono.just(identity.userId());
                }
                if (MultilingualCommandText.hasText(identity.username())) {
                    return Mono.just(identity.username());
                }
            }
            return Mono.just("agent");
        });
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
}
