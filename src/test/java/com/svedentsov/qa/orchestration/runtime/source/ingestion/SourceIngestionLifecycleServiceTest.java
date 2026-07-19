package com.svedentsov.qa.orchestration.runtime.source.ingestion;

import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import com.svedentsov.qa.orchestration.runtime.source.SourceLifecycleStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SourceIngestionLifecycleServiceTest {

    private static final Instant NOW = Instant.parse("2026-07-12T08:00:00Z");

    @Mock
    private SourceIngestionRepository repository;

    private SourceIngestionLifecycleService service;

    @BeforeEach
    void setUp() {
        service = new SourceIngestionLifecycleService(repository, () -> NOW);
    }

    @Test
    void extractionCompletionTransitionsEnqueuesIndexingAndCompletesClaim() {
        SourceIngestionOutboxEvent extraction = claim(SourceIngestionStage.EXTRACTION, 1, 5);
        SourceIngestionOutboxEvent indexing = pending(
                extraction.sourceId(),
                extraction.versionId(),
                SourceIngestionStage.INDEXING
        );
        SourceIngestionOutboxEvent completed = completed(extraction);
        when(repository.transitionVersion(
                eq(extraction.sourceId()),
                eq(extraction.versionId()),
                eq(SourceLifecycleStatus.EXTRACTING),
                eq(SourceLifecycleStatus.INDEXING),
                isNull(),
                isNull(),
                eq(NOW)
        )).thenReturn(Mono.just(true));
        when(repository.enqueue(
                eq(extraction.sourceId()),
                eq(extraction.versionId()),
                eq(SourceIngestionStage.INDEXING),
                eq("{\"chunks\":12}"),
                eq(NOW),
                eq(SourceIngestionLifecycleService.DEFAULT_MAX_ATTEMPTS)
        )).thenReturn(Mono.just(indexing));
        when(repository.completeClaim(
                eq(extraction.eventId()),
                eq(extraction.claimToken()),
                eq(extraction.optimisticVersion()),
                eq(NOW)
        )).thenReturn(Mono.just(completed));

        StepVerifier.create(service.completeExtraction(extraction, "{\"chunks\":12}"))
                .assertNext(event -> assertThat(event.eventId()).isEqualTo(indexing.eventId()))
                .verifyComplete();

        verify(repository).completeClaim(
                eq(extraction.eventId()),
                eq(extraction.claimToken()),
                eq(extraction.optimisticVersion()),
                eq(NOW)
        );
    }

    @Test
    void indexingCompletionMovesVersionToReadyAndCompletesClaim() {
        SourceIngestionOutboxEvent indexing = claim(SourceIngestionStage.INDEXING, 1, 5);
        when(repository.transitionVersion(
                eq(indexing.sourceId()),
                eq(indexing.versionId()),
                eq(SourceLifecycleStatus.INDEXING),
                eq(SourceLifecycleStatus.READY),
                isNull(),
                isNull(),
                any(Instant.class)
        )).thenReturn(Mono.just(true));
        when(repository.completeClaim(
                eq(indexing.eventId()),
                eq(indexing.claimToken()),
                eq(indexing.optimisticVersion()),
                any(Instant.class)
        )).thenReturn(Mono.just(completed(indexing)));

        StepVerifier.create(service.completeIndexing(indexing)).verifyComplete();
    }

    @Test
    void exhaustedFailureDeadLettersAndMovesVersionToFailedInSameBoundary() {
        SourceIngestionOutboxEvent extraction = claim(SourceIngestionStage.EXTRACTION, 5, 5);
        SourceIngestionOutboxEvent deadLetter = deadLetter(extraction, SourceFailureCode.EXTRACTION_FAILED.name());
        when(repository.retryOrDeadLetter(
                eq(extraction.eventId()),
                eq(extraction.claimToken()),
                eq(extraction.optimisticVersion()),
                any(Instant.class),
                eq(SourceFailureCode.EXTRACTION_FAILED.name()),
                eq("parser crashed"),
                any(Instant.class)
        )).thenReturn(Mono.just(deadLetter));
        when(repository.transitionVersion(
                eq(extraction.sourceId()),
                eq(extraction.versionId()),
                eq(SourceLifecycleStatus.EXTRACTING),
                eq(SourceLifecycleStatus.FAILED),
                eq(SourceFailureCode.EXTRACTION_FAILED),
                eq("parser crashed"),
                any(Instant.class)
        )).thenReturn(Mono.just(true));

        StepVerifier.create(service.failClaim(extraction, Duration.ofSeconds(2), "parser crashed"))
                .assertNext(event -> assertThat(event.status()).isEqualTo(SourceOutboxStatus.DEAD_LETTER))
                .verifyComplete();
    }

    @Test
    void retryableFailureKeepsActiveVersionState() {
        SourceIngestionOutboxEvent indexing = claim(SourceIngestionStage.INDEXING, 1, 5);
        SourceIngestionOutboxEvent retry = retryWait(indexing);
        when(repository.retryOrDeadLetter(
                eq(indexing.eventId()),
                eq(indexing.claimToken()),
                eq(indexing.optimisticVersion()),
                any(Instant.class),
                eq(SourceFailureCode.INDEXING_FAILED.name()),
                eq("vector store timeout"),
                any(Instant.class)
        )).thenReturn(Mono.just(retry));

        StepVerifier.create(service.failClaim(indexing, Duration.ZERO, "vector store timeout"))
                .assertNext(event -> assertThat(event.status()).isEqualTo(SourceOutboxStatus.RETRY_WAIT))
                .verifyComplete();

        verify(repository, never()).transitionVersion(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void staleClaimCompletionReturnsTypedConflict() {
        SourceIngestionOutboxEvent indexing = claim(SourceIngestionStage.INDEXING, 1, 5);
        when(repository.transitionVersion(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Mono.just(true));
        when(repository.completeClaim(any(), any(), eq(indexing.optimisticVersion()), any()))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.completeIndexing(indexing))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(SourceIngestionConflictException.class)
                        .hasMessageContaining(indexing.eventId().toString()))
                .verify();
    }

    private SourceIngestionOutboxEvent claim(SourceIngestionStage stage, int attempt, int maxAttempts) {
        Instant now = Instant.now();
        return new SourceIngestionOutboxEvent(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                stage,
                SourceIngestionEventType.forStage(stage),
                SourceIngestionOutboxEvent.CURRENT_EVENT_SCHEMA_VERSION,
                SourceOutboxStatus.CLAIMED,
                "source-version/key/" + stage,
                "{}",
                now.minusSeconds(1),
                "worker-a",
                UUID.randomUUID(),
                now,
                now.plusSeconds(60),
                attempt,
                maxAttempts,
                null,
                null,
                now.minusSeconds(2),
                now,
                null,
                null,
                7
        );
    }

    private SourceIngestionOutboxEvent pending(UUID sourceId, UUID versionId, SourceIngestionStage stage) {
        Instant now = Instant.now();
        return new SourceIngestionOutboxEvent(
                UUID.randomUUID(), sourceId, versionId, stage,
                SourceIngestionEventType.forStage(stage),
                SourceIngestionOutboxEvent.CURRENT_EVENT_SCHEMA_VERSION, SourceOutboxStatus.PENDING,
                "source-version/" + versionId + "/" + stage, "{}", now,
                null, null, null, null, 0, 5, null, null,
                now, now, null, null, 0
        );
    }

    private SourceIngestionOutboxEvent completed(SourceIngestionOutboxEvent source) {
        Instant now = Instant.now();
        return copy(source, SourceOutboxStatus.COMPLETED, null, null, now, null, source.optimisticVersion() + 1);
    }

    private SourceIngestionOutboxEvent retryWait(SourceIngestionOutboxEvent source) {
        return copy(
                source,
                SourceOutboxStatus.RETRY_WAIT,
                SourceFailureCode.INDEXING_FAILED.name(),
                "vector store timeout",
                null,
                null,
                source.optimisticVersion() + 1
        );
    }

    private SourceIngestionOutboxEvent deadLetter(SourceIngestionOutboxEvent source, String code) {
        return copy(
                source,
                SourceOutboxStatus.DEAD_LETTER,
                code,
                "parser crashed",
                null,
                Instant.now(),
                source.optimisticVersion() + 1
        );
    }

    private SourceIngestionOutboxEvent copy(
            SourceIngestionOutboxEvent source,
            SourceOutboxStatus status,
            String errorCode,
            String errorMessage,
            Instant completedAt,
            Instant deadLetteredAt,
            long optimisticVersion
    ) {
        return new SourceIngestionOutboxEvent(
                source.eventId(), source.sourceId(), source.versionId(), source.stage(),
                source.eventType(), source.eventSchemaVersion(), status,
                source.idempotencyKey(), source.payloadJson(), Instant.now(),
                null, null, null, null, source.attemptCount(), source.maxAttempts(),
                errorCode, errorMessage, source.createdAt(), Instant.now(), completedAt, deadLetteredAt,
                optimisticVersion
        );
    }
}
