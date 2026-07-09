package com.svedentsov.qa.orchestration.runtime.command;

import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.tms.api.dto.CloneDto.CloneRequest;
import com.svedentsov.qa.tms.application.service.CloneService;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;

/**
 * Описывает вложенный компонент TMS Test Case Clone Command Executor, используемый в контуре детерминированных команд agent runtime.
 */
@Component
public class TmsTestCaseCloneCommandExecutor implements DeterministicCommandExecutor {

    private final CloneService cloneService;

    public TmsTestCaseCloneCommandExecutor(CloneService cloneService) {
        this.cloneService = cloneService;
    }

    @Override
    public boolean supports(DeterministicCommandExtraction command) {
        return command != null
                && command.domain() == DeterministicCommandDomain.TMS
                && command.intent() == DeterministicCommandIntent.CLONE
                && "testCase".equals(command.targetType());
    }

    @Override
    public DeterministicCommandValidationResult validate(DeterministicCommandExecutionRequest request) {
        DeterministicCommandExtraction command = request.command();
        if (!MultilingualCommandText.hasText(command.targetId())) {
            return DeterministicCommandValidationResult.invalid("TMS test case id is required for clone command.");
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
        String newTitle = MultilingualCommandText.hasText(command.value()) ? command.value() : null;
        return currentUserId()
                .flatMap(userId -> cloneService.cloneTestCase(new CloneRequest(testCaseId, newTitle, true, true), userId))
                .map(response -> DeterministicCommandExecutionResult.executed(
                        String.valueOf(response.originalId()),
                        String.valueOf(response.clonedId()),
                        Map.of(
                                "originalId", String.valueOf(response.originalId()),
                                "clonedId", String.valueOf(response.clonedId()),
                                "clonedTitle", response.clonedTitle(),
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
