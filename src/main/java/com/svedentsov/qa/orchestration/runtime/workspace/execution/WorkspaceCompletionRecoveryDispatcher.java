package com.svedentsov.qa.orchestration.runtime.workspace.execution;

import com.svedentsov.qa.orchestration.improvement.contract.ImprovementContractValues;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

/** Moves terminal outbox messages into a durable inbox and retries unacknowledged local delivery after restart. */
@Service
public final class WorkspaceCompletionRecoveryDispatcher {

    private final WorkspaceExecutionRepository repository;
    private final WorkspaceTaskCompletionConsumer consumer;

    WorkspaceCompletionRecoveryDispatcher(
            WorkspaceExecutionRepository repository,
            Optional<WorkspaceTaskCompletionConsumer> consumer
    ) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.consumer = consumer == null ? null : consumer.orElse(null);
    }

    public Mono<WorkspaceExecutionContracts.DispatchReport> dispatchOnce(
            String owner,
            int limit,
            Duration claimTtl,
            Duration retryDelay
    ) {
        if (consumer == null) {
            return Mono.error(new WorkspaceExecutionException(
                    WorkspaceExecutionFailureCode.DISPATCHER_UNAVAILABLE,
                    "Workspace completion consumer is required for outbox recovery"));
        }
        String effectiveOwner = owner == null || owner.isBlank()
                ? "workspace-completion-recovery" : owner.trim();
        return repository.promoteCompletionOutbox(limit)
                .flatMap(promoted -> repository.claimCompletionInbox(effectiveOwner, limit, claimTtl)
                        .concatMap(message -> deliver(effectiveOwner, message, retryDelay))
                        .collectList()
                        .map(outcomes -> new WorkspaceExecutionContracts.DispatchReport(
                                promoted,
                                (int) outcomes.stream().filter(Boolean::booleanValue).count(),
                                (int) outcomes.stream().filter(value -> !value).count()
                        )));
    }

    private Mono<Boolean> deliver(
            String owner,
            WorkspaceExecutionContracts.CompletionMessage message,
            Duration retryDelay
    ) {
        return consumer.consume(message)
                .then(repository.acknowledgeCompletion(
                        message.eventId(), owner, message.claimToken()))
                .flatMap(acknowledged -> acknowledged
                        ? Mono.just(true)
                        : Mono.error(new WorkspaceExecutionException(
                        WorkspaceExecutionFailureCode.STALE_LEASE,
                        "Workspace completion inbox claim expired before acknowledgement")))
                .onErrorResume(error -> repository.failCompletion(
                                message.eventId(), owner, message.claimToken(),
                                ImprovementContractValues.safeErrorSummary(error), retryDelay)
                        .thenReturn(false));
    }
}
