package com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill;

import com.svedentsov.qa.orchestration.runtime.source.ingestion.LegacySourceBackfillDiagnostics;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.LegacySourceBackfillExecution;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.LegacySourceBackfillQueueStats;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceBackfillCounters;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceBackfillRun;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceBackfillStatus;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceIngestionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LegacySourceBackfillOperationsServiceTest {

    private static final LegacySourceBackfillQueueStats QUEUE =
            new LegacySourceBackfillQueueStats(3, 1, 2, 1, 1, 4);

    @Mock
    private LegacySourceBackfillCoordinator coordinator;

    @Mock
    private LegacySourceBackfillAdvisoryLock advisoryLock;

    @Mock
    private SourceIngestionRepository ingestionRepository;

    @Mock
    private LegacySourceBackfillDiagnosticsRepository diagnosticsRepository;

    private LegacySourceBackfillProperties properties;

    @BeforeEach
    void setUp() {
        properties = new LegacySourceBackfillProperties();
        properties.setManualEnabled(true);
        properties.setBatchSize(2);
        properties.setMaxBatchesPerInvocation(3);
        properties.setTimeout(Duration.ofSeconds(1));
    }

    @Test
    void manualTriggerDoesNoWorkWhenFeatureFlagIsDisabled() {
        properties.setManualEnabled(false);
        stubStatus(Mono.empty());

        StepVerifier.create(service().triggerManual())
                .assertNext(execution -> {
                    assertThat(execution.outcome())
                            .isEqualTo(LegacySourceBackfillExecution.Outcome.MANUAL_DISABLED);
                    assertThat(execution.diagnostics().run()).isNull();
                })
                .verifyComplete();

        verifyNoInteractions(coordinator, advisoryLock);
    }

    @Test
    void executesSequentialBatchesUntilTheDurableRunBecomesTerminal() {
        UUID runId = UUID.randomUUID();
        SourceBackfillRun running = run(
                runId,
                SourceBackfillStatus.RUNNING,
                new SourceBackfillCounters(2, 2, 0, 0, 0),
                "{\"lastFileId\":null}",
                2,
                null
        );
        SourceBackfillRun completed = run(
                runId,
                SourceBackfillStatus.COMPLETED,
                new SourceBackfillCounters(3, 3, 0, 0, 0),
                "{\"lastFileId\":null}",
                4,
                null
        );
        when(coordinator.runBatch(properties.getRunKey(), properties.getBatchSize()))
                .thenReturn(Mono.just(running), Mono.just(completed));
        allowLock();
        stubStatus(Mono.just(completed));

        StepVerifier.create(service().triggerManual())
                .assertNext(execution -> {
                    assertThat(execution.outcome())
                            .isEqualTo(LegacySourceBackfillExecution.Outcome.EXECUTED);
                    assertThat(execution.diagnostics().run().runId()).isEqualTo(runId);
                    assertThat(execution.diagnostics().run().status())
                            .isEqualTo(SourceBackfillStatus.COMPLETED);
                })
                .verifyComplete();

        verify(coordinator, times(2))
                .runBatch(properties.getRunKey(), properties.getBatchSize());
    }

    @Test
    void stopsAtConfiguredBatchLimitEvenWhenRowsRemain() {
        properties.setMaxBatchesPerInvocation(2);
        SourceBackfillRun running = run(
                UUID.randomUUID(),
                SourceBackfillStatus.RUNNING,
                new SourceBackfillCounters(2, 2, 0, 0, 0),
                "{\"lastFileId\":null}",
                2,
                null
        );
        when(coordinator.runBatch(properties.getRunKey(), properties.getBatchSize()))
                .thenReturn(Mono.just(running));
        allowLock();
        stubStatus(Mono.just(running));

        StepVerifier.create(service().triggerManual())
                .assertNext(execution -> {
                    assertThat(execution.outcome())
                            .isEqualTo(LegacySourceBackfillExecution.Outcome.EXECUTED);
                    assertThat(execution.diagnostics().run().status())
                            .isEqualTo(SourceBackfillStatus.RUNNING);
                })
                .verifyComplete();

        verify(coordinator, times(2))
                .runBatch(properties.getRunKey(), properties.getBatchSize());
    }

    @Test
    void reportsLockContentionWithoutStartingTheCoordinator() {
        when(advisoryLock.withLock(
                eq(properties.getAdvisoryLockKey()),
                ArgumentMatchers.<Supplier<? extends Mono<SourceBackfillRun>>>any()
        )).thenReturn(Mono.empty());
        stubStatus(Mono.empty());

        StepVerifier.create(service().triggerManual())
                .assertNext(execution -> assertThat(execution.outcome())
                        .isEqualTo(LegacySourceBackfillExecution.Outcome.LOCK_UNAVAILABLE))
                .verifyComplete();

        verify(coordinator, never()).runBatch(properties.getRunKey(), properties.getBatchSize());
    }

    @Test
    void boundsTheWholeInvocationByTimeout() {
        properties.setTimeout(Duration.ofMillis(20));
        when(advisoryLock.withLock(
                eq(properties.getAdvisoryLockKey()),
                ArgumentMatchers.<Supplier<? extends Mono<SourceBackfillRun>>>any()
        )).thenReturn(Mono.never());
        stubStatus(Mono.empty());

        StepVerifier.create(service().triggerManual())
                .assertNext(execution -> assertThat(execution.outcome())
                        .isEqualTo(LegacySourceBackfillExecution.Outcome.TIMED_OUT))
                .verifyComplete();

        verifyNoInteractions(coordinator);
    }

    @Test
    void statusIsReadOnlyAndExposesOnlySanitizedRunFields() {
        UUID lastFileId = UUID.randomUUID();
        String checkpoint = """
                {"lastFileId":"%s","storageUri":"file:///secret/raw.pdf","filePath":"C:/secret"}
                """.formatted(lastFileId);
        SourceBackfillRun failed = run(
                UUID.randomUUID(),
                SourceBackfillStatus.FAILED,
                new SourceBackfillCounters(1, 0, 0, 0, 1),
                checkpoint,
                2,
                "C:/secret/raw.pdf must not leave diagnostics"
        );
        stubStatus(Mono.just(failed));

        StepVerifier.create(service().status())
                .assertNext(diagnostics -> {
                    assertThat(diagnostics.run().lastFileId()).isEqualTo(lastFileId);
                    assertThat(diagnostics.run().errorCode()).isEqualTo("LEGACY_BACKFILL_FAILED");
                    assertThat(diagnostics.queue()).isEqualTo(QUEUE);
                    Set<String> fields = Arrays.stream(
                                    LegacySourceBackfillDiagnostics.RunStatus.class.getRecordComponents()
                            )
                            .map(component -> component.getName())
                            .collect(Collectors.toSet());
                    assertThat(fields).doesNotContain(
                            "checkpointJson", "errorMessage", "storageUri", "filePath"
                    );
                })
                .verifyComplete();

        verify(ingestionRepository).findBackfillByRunKey(properties.getRunKey());
        verify(diagnosticsRepository).queueStats();
        verifyNoInteractions(coordinator, advisoryLock);
    }

    private LegacySourceBackfillOperationsService service() {
        return new LegacySourceBackfillOperationsService(
                coordinator,
                advisoryLock,
                ingestionRepository,
                diagnosticsRepository,
                properties,
                new ObjectMapper()
        );
    }

    private void stubStatus(Mono<SourceBackfillRun> run) {
        when(ingestionRepository.findBackfillByRunKey(properties.getRunKey())).thenReturn(run);
        when(diagnosticsRepository.queueStats()).thenReturn(Mono.just(QUEUE));
    }

    private void allowLock() {
        when(advisoryLock.withLock(
                eq(properties.getAdvisoryLockKey()),
                ArgumentMatchers.<Supplier<? extends Mono<SourceBackfillRun>>>any()
        )).thenAnswer(invocation -> {
            Supplier<? extends Mono<SourceBackfillRun>> operation = invocation.getArgument(1);
            return operation.get();
        });
    }

    private SourceBackfillRun run(
            UUID runId,
            SourceBackfillStatus status,
            SourceBackfillCounters counters,
            String checkpoint,
            long optimisticVersion,
            String errorMessage
    ) {
        Instant now = Instant.parse("2026-07-10T10:00:00Z");
        boolean failed = status == SourceBackfillStatus.FAILED;
        return new SourceBackfillRun(
                runId,
                properties.getRunKey(),
                status,
                counters,
                checkpoint,
                failed ? "LEGACY_BACKFILL_FAILED" : null,
                failed ? errorMessage : null,
                now,
                status.terminal() ? now.plusSeconds(1) : null,
                now,
                now.plusSeconds(1),
                optimisticVersion
        );
    }
}
