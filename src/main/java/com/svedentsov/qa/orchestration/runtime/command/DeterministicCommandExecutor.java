package com.svedentsov.qa.orchestration.runtime.command;

import reactor.core.publisher.Mono;

/**
 * Задает локальный контракт Deterministic Command Executor для контура детерминированных команд agent runtime.
 */
public interface DeterministicCommandExecutor {

    boolean supports(DeterministicCommandExtraction command);

    default DeterministicCommandValidationResult validate(DeterministicCommandExecutionRequest request) {
        return DeterministicCommandValidationResult.ok();
    }

    Mono<DeterministicCommandExecutionResult> execute(DeterministicCommandExecutionRequest request);
}
