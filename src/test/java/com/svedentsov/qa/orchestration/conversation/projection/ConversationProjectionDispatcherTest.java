package com.svedentsov.qa.orchestration.conversation.projection;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ConversationProjectionDispatcherTest {

    @Test
    void completesConsumerInboxBeforeAcknowledgingOutbox() {
        ConversationProjectionRepository repository = mock(ConversationProjectionRepository.class);
        ConversationProjectionListener listener = mock(ConversationProjectionListener.class);
        ConversationProjectionEvent event = claimedEvent(1, 8);
        Instant fixedNow = event.claimedAt();
        ConversationProjectionInboxClaim inboxClaim = new ConversationProjectionInboxClaim(
                event.eventId(), "index-v1", UUID.randomUUID(), Instant.now(), Instant.now().plusSeconds(30), 1);
        AtomicInteger effects = new AtomicInteger();
        when(listener.consumerName()).thenReturn("index-v1");
        when(listener.supports(event.eventType())).thenReturn(true);
        when(listener.project(event)).thenReturn(Mono.fromRunnable(effects::incrementAndGet));
        when(repository.claimNext(anyString(), any(), any())).thenReturn(Mono.just(event));
        when(repository.claimConsumer(any(), anyString(), any(), any())).thenReturn(Mono.just(inboxClaim));
        when(repository.completeConsumer(any(), any())).thenReturn(Mono.just(true));
        when(repository.acknowledge(any(), any(), anyLong(), any())).thenReturn(Mono.just(true));
        ConversationProjectionDispatcher dispatcher = new ConversationProjectionDispatcher(
                repository, List.of(listener), "worker-a", null, () -> fixedNow);

        Mono<Boolean> work = dispatcher.dispatchOnce();
        org.assertj.core.api.Assertions.assertThat(effects).hasValue(0);
        StepVerifier.create(work).expectNext(true).verifyComplete();

        org.assertj.core.api.Assertions.assertThat(effects).hasValue(1);
        verify(repository).claimNext("worker-a", fixedNow, Duration.ofSeconds(60));
        verify(repository).claimConsumer(
                event.eventId(), listener.consumerName(), fixedNow,
                Duration.between(fixedNow, event.leaseExpiresAt()));
        verify(repository).completeConsumer(inboxClaim, fixedNow);
        verify(repository).completeConsumer(any(), any());
        verify(repository).acknowledge(
                eq(event.eventId()),
                eq(event.claimToken()),
                eq(event.optimisticVersion()),
                any()
        );
    }

    @Test
    void listenerFailureIsReleasedAndDurablyRetriedWithoutAcknowledgement() {
        ConversationProjectionRepository repository = mock(ConversationProjectionRepository.class);
        ConversationProjectionListener listener = mock(ConversationProjectionListener.class);
        ConversationProjectionEvent event = claimedEvent(1, 8);
        ConversationProjectionInboxClaim inboxClaim = new ConversationProjectionInboxClaim(
                event.eventId(), "index-v1", UUID.randomUUID(), Instant.now(), Instant.now().plusSeconds(30), 1);
        when(listener.consumerName()).thenReturn("index-v1");
        when(listener.supports(event.eventType())).thenReturn(true);
        when(listener.project(event)).thenReturn(Mono.error(new IllegalStateException("vector unavailable")));
        when(repository.claimNext(anyString(), any(), any())).thenReturn(Mono.just(event));
        when(repository.claimConsumer(any(), anyString(), any(), any())).thenReturn(Mono.just(inboxClaim));
        when(repository.releaseConsumer(any(), any())).thenReturn(Mono.just(true));
        when(repository.retryOrDeadLetter(any(), any(), anyLong(), any(), anyString(), anyString(), any()))
                .thenReturn(Mono.just(retryEvent(event)));
        ConversationProjectionDispatcher dispatcher = new ConversationProjectionDispatcher(
                repository, List.of(listener), "worker-a");

        StepVerifier.create(dispatcher.dispatchOnce()).expectNext(true).verifyComplete();

        verify(repository).releaseConsumer(any(), any());
        verify(repository).retryOrDeadLetter(any(), any(), anyLong(), any(), anyString(), anyString(), any());
        verify(repository, never()).acknowledge(any(), any(), anyLong(), any());
    }

    @Test
    void slowConsumerRenewsItsFencedOutboxAndInboxClaims() {
        ConversationProjectionRepository repository = mock(ConversationProjectionRepository.class);
        ConversationProjectionListener listener = mock(ConversationProjectionListener.class);
        ConversationProjectionEvent event = claimedEvent(1, 8);
        Instant fixedNow = event.claimedAt();
        ConversationProjectionInboxClaim inboxClaim = new ConversationProjectionInboxClaim(
                event.eventId(), "index-v1", UUID.randomUUID(), fixedNow,
                fixedNow.plusSeconds(60), 1);
        when(listener.consumerName()).thenReturn("index-v1");
        when(listener.supports(event.eventType())).thenReturn(true);
        when(listener.project(event)).thenReturn(Mono.defer(
                () -> Mono.delay(Duration.ofSeconds(65)).then()));
        when(repository.claimNext(anyString(), any(), any())).thenReturn(Mono.just(event));
        when(repository.claimConsumer(any(), anyString(), any(), any())).thenReturn(Mono.just(inboxClaim));
        when(repository.renewClaims(any(), any(), any(), any())).thenReturn(Mono.just(true));
        when(repository.completeConsumer(any(), any())).thenReturn(Mono.just(true));
        when(repository.acknowledge(any(), any(), anyLong(), any())).thenReturn(Mono.just(true));
        ConversationProjectionDispatcher dispatcher = new ConversationProjectionDispatcher(
                repository, List.of(listener), "worker-a", null, () -> fixedNow);

        StepVerifier.withVirtualTime(dispatcher::dispatchOnce)
                .thenAwait(Duration.ofSeconds(65))
                .expectNext(true)
                .verifyComplete();

        verify(repository, atLeast(3)).renewClaims(
                eq(event), eq(inboxClaim), eq(fixedNow), eq(Duration.ofSeconds(60)));
        verify(repository).acknowledge(
                eq(event.eventId()), eq(event.claimToken()), eq(event.optimisticVersion()), eq(fixedNow));
    }

    @Test
    void staleWorkerTreatsAlreadyAdvancedDurableClaimAsReconciled() {
        ConversationProjectionRepository repository = mock(ConversationProjectionRepository.class);
        ConversationProjectionListener listener = mock(ConversationProjectionListener.class);
        ConversationProjectionEvent event = claimedEvent(1, 8);
        ConversationProjectionInboxClaim inboxClaim = new ConversationProjectionInboxClaim(
                event.eventId(), "index-v1", UUID.randomUUID(), event.claimedAt(),
                event.leaseExpiresAt(), 1);
        when(listener.consumerName()).thenReturn("index-v1");
        when(listener.supports(event.eventType())).thenReturn(true);
        when(listener.project(event)).thenReturn(Mono.error(new IllegalStateException("vector timeout")));
        when(repository.claimNext(anyString(), any(), any())).thenReturn(Mono.just(event));
        when(repository.claimConsumer(any(), anyString(), any(), any())).thenReturn(Mono.just(inboxClaim));
        when(repository.releaseConsumer(any(), any())).thenReturn(Mono.just(false));
        when(repository.retryOrDeadLetter(any(), any(), anyLong(), any(), anyString(), anyString(), any()))
                .thenReturn(Mono.empty());
        when(repository.findByEventKey(event.eventKey())).thenReturn(Mono.just(publishedEvent(event)));
        ConversationProjectionDispatcher dispatcher = new ConversationProjectionDispatcher(
                repository, List.of(listener), "worker-a", null, event::claimedAt);

        StepVerifier.create(dispatcher.dispatchOnce()).expectNext(true).verifyComplete();

        verify(repository).findByEventKey(event.eventKey());
        verify(repository, never()).acknowledge(any(), any(), anyLong(), any());
    }

    @Test
    void staleWorkerReconcilesClaimWhenTheSameTokenHasANewerFenceVersion() {
        ConversationProjectionRepository repository = mock(ConversationProjectionRepository.class);
        ConversationProjectionListener listener = mock(ConversationProjectionListener.class);
        ConversationProjectionEvent event = claimedEvent(1, 8);
        ConversationProjectionInboxClaim inboxClaim = new ConversationProjectionInboxClaim(
                event.eventId(), "index-v1", UUID.randomUUID(), event.claimedAt(),
                event.leaseExpiresAt(), 1);
        when(listener.consumerName()).thenReturn("index-v1");
        when(listener.supports(event.eventType())).thenReturn(true);
        when(listener.project(event)).thenReturn(Mono.error(new IllegalStateException("vector timeout")));
        when(repository.claimNext(anyString(), any(), any())).thenReturn(Mono.just(event));
        when(repository.claimConsumer(any(), anyString(), any(), any())).thenReturn(Mono.just(inboxClaim));
        when(repository.releaseConsumer(any(), any())).thenReturn(Mono.just(false));
        when(repository.retryOrDeadLetter(any(), any(), anyLong(), any(), anyString(), anyString(), any()))
                .thenReturn(Mono.empty());
        when(repository.findByEventKey(event.eventKey())).thenReturn(Mono.just(newerFenceEvent(event)));
        ConversationProjectionDispatcher dispatcher = new ConversationProjectionDispatcher(
                repository, List.of(listener), "worker-a", null, event::claimedAt);

        StepVerifier.create(dispatcher.dispatchOnce()).expectNext(true).verifyComplete();

        verify(repository).findByEventKey(event.eventKey());
        verify(repository, never()).acknowledge(any(), any(), anyLong(), any());
    }

    private ConversationProjectionEvent claimedEvent(int attempt, int maxAttempts) {
        Instant now = Instant.now();
        UUID turnId = UUID.randomUUID();
        return new ConversationProjectionEvent(
                UUID.randomUUID(), "USER_TURN_ACCEPTED_V1:" + turnId,
                ConversationProjectionEventType.USER_TURN_ACCEPTED_V1, 1,
                UUID.randomUUID(), UUID.randomUUID(), turnId, turnId, null, null,
                "{\"schemaVersion\":1,\"eventType\":\"USER_TURN_ACCEPTED_V1\"}",
                ConversationProjectionStatus.CLAIMED, now, "worker-a", UUID.randomUUID(), now,
                now.plusSeconds(60), attempt, maxAttempts, null, null, now, now, null, null, 1);
    }

    private ConversationProjectionEvent retryEvent(ConversationProjectionEvent event) {
        Instant now = Instant.now();
        return new ConversationProjectionEvent(
                event.eventId(), event.eventKey(), event.eventType(), 1,
                event.sessionId(), event.branchId(), event.turnId(), event.userMessageId(), null, null,
                event.payloadJson(), ConversationProjectionStatus.RETRY_WAIT, now.plusSeconds(1),
                null, null, null, null, event.attemptCount(), event.maxAttempts(),
                "PROJECTION_CONSUMER_FAILED", "vector unavailable", event.createdAt(), now,
                null, null, event.optimisticVersion() + 1);
    }

    private ConversationProjectionEvent publishedEvent(ConversationProjectionEvent event) {
        Instant now = event.claimedAt().plusSeconds(61);
        return new ConversationProjectionEvent(
                event.eventId(), event.eventKey(), event.eventType(), event.schemaVersion(),
                event.sessionId(), event.branchId(), event.turnId(), event.userMessageId(),
                event.assistantMessageId(), event.taskId(), event.payloadJson(),
                ConversationProjectionStatus.PUBLISHED, event.availableAt(),
                null, null, null, null, event.attemptCount() + 1, event.maxAttempts(),
                null, null, event.createdAt(), now, now, null,
                event.optimisticVersion() + 2);
    }

    private ConversationProjectionEvent newerFenceEvent(ConversationProjectionEvent event) {
        return new ConversationProjectionEvent(
                event.eventId(), event.eventKey(), event.eventType(), event.schemaVersion(),
                event.sessionId(), event.branchId(), event.turnId(), event.userMessageId(),
                event.assistantMessageId(), event.taskId(), event.payloadJson(),
                ConversationProjectionStatus.CLAIMED, event.availableAt(), event.claimedBy(),
                event.claimToken(), event.claimedAt(), event.leaseExpiresAt(), event.attemptCount(),
                event.maxAttempts(), event.lastErrorCode(), event.lastErrorMessage(), event.createdAt(),
                event.updatedAt(), event.publishedAt(), event.deadLetteredAt(),
                event.optimisticVersion() + 1);
    }
}
