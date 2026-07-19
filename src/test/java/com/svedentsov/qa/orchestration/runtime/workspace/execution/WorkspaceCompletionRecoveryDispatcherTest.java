package com.svedentsov.qa.orchestration.runtime.workspace.execution;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WorkspaceCompletionRecoveryDispatcherTest {

    @Test
    void unavailableConsumerFailsClosedForEmptyAndNullOptional() {
        WorkspaceExecutionRepository repository = mock(WorkspaceExecutionRepository.class);
        for (Optional<WorkspaceTaskCompletionConsumer> consumer :
             java.util.Arrays.<Optional<WorkspaceTaskCompletionConsumer>>asList(Optional.empty(), null)) {
            WorkspaceCompletionRecoveryDispatcher dispatcher =
                new WorkspaceCompletionRecoveryDispatcher(repository, consumer);
            StepVerifier.create(dispatcher.dispatchOnce(null, 10, Duration.ofSeconds(30), Duration.ZERO))
                .expectErrorMatches(error -> error instanceof WorkspaceExecutionException exception
                    && exception.code() == WorkspaceExecutionFailureCode.DISPATCHER_UNAVAILABLE)
                .verify();
        }
    }

    @Test
    void promotesClaimsAcknowledgesAndRetriesEveryDeliveryOutcome() {
        WorkspaceExecutionRepository repository = mock(WorkspaceExecutionRepository.class);
        WorkspaceTaskCompletionConsumer consumer = mock(WorkspaceTaskCompletionConsumer.class);
        WorkspaceExecutionContracts.CompletionMessage delivered = message();
        WorkspaceExecutionContracts.CompletionMessage stale = message();
        WorkspaceExecutionContracts.CompletionMessage failed = message();
        Duration claimTtl = Duration.ofSeconds(30);
        Duration retryDelay = Duration.ofSeconds(5);

        when(repository.promoteCompletionOutbox(10)).thenReturn(Mono.just(3));
        when(repository.claimCompletionInbox("worker", 10, claimTtl))
            .thenReturn(Flux.just(delivered, stale, failed));
        when(consumer.consume(delivered)).thenReturn(Mono.empty());
        when(consumer.consume(stale)).thenReturn(Mono.empty());
        when(consumer.consume(failed)).thenReturn(Mono.error(new IllegalStateException("boom")));
        when(repository.acknowledgeCompletion(
            delivered.eventId(), "worker", delivered.claimToken())).thenReturn(Mono.just(true));
        when(repository.acknowledgeCompletion(
            stale.eventId(), "worker", stale.claimToken())).thenReturn(Mono.just(false));
        when(repository.acknowledgeCompletion(
            failed.eventId(), "worker", failed.claimToken())).thenReturn(Mono.just(true));
        when(repository.failCompletion(eq(stale.eventId()), eq("worker"), eq(stale.claimToken()),
            anyString(), eq(retryDelay))).thenReturn(Mono.just(true));
        when(repository.failCompletion(eq(failed.eventId()), eq("worker"), eq(failed.claimToken()),
            anyString(), eq(retryDelay))).thenReturn(Mono.just(false));

        WorkspaceCompletionRecoveryDispatcher dispatcher =
            new WorkspaceCompletionRecoveryDispatcher(repository, Optional.of(consumer));
        WorkspaceExecutionContracts.DispatchReport report = dispatcher
            .dispatchOnce("  worker  ", 10, claimTtl, retryDelay)
            .block();

        assertThat(report).isEqualTo(new WorkspaceExecutionContracts.DispatchReport(3, 1, 2));
        verify(repository).failCompletion(eq(stale.eventId()), eq("worker"), eq(stale.claimToken()),
            anyString(), eq(retryDelay));
        verify(repository).failCompletion(eq(failed.eventId()), eq("worker"), eq(failed.claimToken()),
            anyString(), eq(retryDelay));
    }

    @Test
    void blankOwnerUsesStableRecoveryIdentity() {
        WorkspaceExecutionRepository repository = mock(WorkspaceExecutionRepository.class);
        WorkspaceTaskCompletionConsumer consumer = mock(WorkspaceTaskCompletionConsumer.class);
        when(repository.promoteCompletionOutbox(1)).thenReturn(Mono.just(0));
        when(repository.claimCompletionInbox(
            "workspace-completion-recovery", 1, Duration.ZERO)).thenReturn(Flux.empty());
        WorkspaceCompletionRecoveryDispatcher dispatcher =
            new WorkspaceCompletionRecoveryDispatcher(repository, Optional.of(consumer));

        assertThat(dispatcher.dispatchOnce(" ", 1, Duration.ZERO, Duration.ZERO).block())
            .isEqualTo(new WorkspaceExecutionContracts.DispatchReport(0, 0, 0));
    }

    private static WorkspaceExecutionContracts.CompletionMessage message() {
        return new WorkspaceExecutionContracts.CompletionMessage(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            "WORKSPACE_RUN_COMPLETED", "a".repeat(64), "{}", UUID.randomUUID());
    }
}
