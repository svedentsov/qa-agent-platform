package com.svedentsov.qa.orchestration.runtime.workspace.execution;

import reactor.core.publisher.Mono;

/** Consumer must use eventId as its idempotency key because a crash may redeliver the same inbox record. */
public interface WorkspaceTaskCompletionConsumer {
    Mono<Void> consume(WorkspaceExecutionContracts.CompletionMessage message);
}
