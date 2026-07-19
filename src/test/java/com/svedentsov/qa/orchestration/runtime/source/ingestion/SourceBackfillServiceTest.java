package com.svedentsov.qa.orchestration.runtime.source.ingestion;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SourceBackfillServiceTest {

    private static final Instant NOW = Instant.parse("2026-07-12T08:00:00Z");

    @Mock
    private SourceIngestionRepository repository;

    private SourceBackfillService service;

    @BeforeEach
    void setUp() {
        service = new SourceBackfillService(repository, () -> NOW);
    }

    @Test
    void recordsAllFiveCountersWithExpectedCasVersion() {
        SourceBackfillRun running = run(3, SourceBackfillStatus.RUNNING);
        SourceBackfillCounters delta = new SourceBackfillCounters(10, 7, 2, 1, 0);
        SourceBackfillRun updated = new SourceBackfillRun(
                running.runId(),
                running.runKey(),
                SourceBackfillStatus.RUNNING,
                delta,
                "{\"lastId\":\"42\"}",
                null,
                null,
                running.startedAt(),
                null,
                running.createdAt(),
                Instant.now(),
                4
        );
        when(repository.incrementBackfill(
                eq(running.runId()),
                eq(3L),
                eq(delta),
                eq("{\"lastId\":\"42\"}"),
                eq(NOW)
        )).thenReturn(Mono.just(updated));

        StepVerifier.create(service.recordProgress(
                        running.runId(),
                        3,
                        delta,
                        "{\"lastId\":\"42\"}"
                ))
                .assertNext(result -> {
                    assertThat(result.optimisticVersion()).isEqualTo(4);
                    assertThat(result.counters()).isEqualTo(delta);
                })
                .verifyComplete();
    }

    @Test
    void rejectsStaleCounterUpdate() {
        UUID runId = UUID.randomUUID();
        when(repository.incrementBackfill(eq(runId), eq(1L), any(), eq("{}"), any()))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.recordProgress(runId, 1, SourceBackfillCounters.none(), null))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(SourceIngestionConflictException.class)
                        .hasMessageContaining(runId.toString()))
                .verify();
    }

    private SourceBackfillRun run(long version, SourceBackfillStatus status) {
        Instant now = Instant.now();
        return new SourceBackfillRun(
                UUID.randomUUID(),
                "legacy-file-metadata-v1",
                status,
                SourceBackfillCounters.none(),
                "{}",
                null,
                null,
                now,
                status.terminal() ? now : null,
                now,
                now,
                version
        );
    }
}
