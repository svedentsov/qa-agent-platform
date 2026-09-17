package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.integration.platform.scoring.PushSoftScoringAdapter;

import com.svedentsov.qa.agentops.domain.scoring.service.HardGateEvaluator;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricAggregationService;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricNormalizationService;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricThresholdEvaluator;
import com.svedentsov.qa.agentops.domain.scoring.service.ScoringEngine;
import com.svedentsov.qa.agentops.domain.scoring.service.VerdictResolver;
import com.svedentsov.qa.pushquality.application.port.artifact
        .PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation
        .PushCsvParserPort;
import com.svedentsov.qa.pushquality.application.port.evaluation
        .PushEvaluationRepositoryPort;
import com.svedentsov.qa.pushquality.application.port.ingestion
        .PushIngestionRepositoryPort;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ColumnMapping;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.InputSchemaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .EvaluationContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts
        .ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer.CorpusRow;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
        .IngestionContext;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
        .NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import com.svedentsov.qa.pushquality.infrastructure.ApacheCommonsPushCsvParser;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Tag("push-quality-soak")
class PushReactiveStreamingSoakTest {

    private static final int TOTAL_ROWS = 100_000;
    private static final int MAX_BATCH = 500;
    private static final long MIB = 1024L * 1024L;
    private static final Instant STARTED_AT =
            Instant.parse("2026-08-01T19:00:00Z");
    private static final InputSchemaSnapshot MAPPING = InputSchemaSnapshot.v2();

    @Test
    void parserProcessesMaximumInputWithBoundedDemandHeapAndLatency() {
        AtomicLong maximumRequest = new AtomicLong();
        long baselineHeap = usedHeapAfterGc();
        AtomicLong peakHeap = new AtomicLong(baselineHeap);
        long started = System.nanoTime();
        Flux<DataBuffer> input = Flux.range(0, TOTAL_ROWS / 250)
                .map(PushReactiveStreamingSoakTest::csvChunk)
                .doOnRequest(requested -> maximumRequest.accumulateAndGet(
                        requested,
                        Math::max
                ));

        long parsed = new ApacheCommonsPushCsvParser()
                .rows(input, ColumnMapping.canonical())
                .doOnNext(row -> {
                    if (row.rowNumber() % 10_000 == 0) {
                        peakHeap.accumulateAndGet(
                                usedHeapAfterGc(),
                                Math::max
                        );
                    }
                })
                .count()
                .blockOptional()
                .orElseThrow();
        Duration elapsed = Duration.ofNanos(System.nanoTime() - started);

        assertThat(parsed).isEqualTo(TOTAL_ROWS);
        assertThat(maximumRequest.get()).isBetween(1L, 2L);
        assertThat(peakHeap.get() - baselineHeap)
                .isLessThan(64 * MIB);
        assertThat(elapsed).isLessThan(Duration.ofSeconds(30));
    }

    @Test
    void ingestionProcessesMaximumInputInSequentialBoundedBatches() {
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        IngestionContext context = new IngestionContext(
                runId,
                projectId,
                "owner-1",
                "pushquality://source",
                MAPPING,
                TOTAL_ROWS,
                1,
                "a".repeat(64),
                STARTED_AT
        );
        PushArtifactStorePort artifacts = artifactStore();
        PushCsvParserPort parser = mock(
                PushCsvParserPort.class
        );
        when(parser.rows(any(), any())).thenReturn(rows());
        PushIngestionRepositoryPort repository = mock(
                PushIngestionRepositoryPort.class
        );
        when(repository.loadContext(projectId, runId))
                .thenReturn(Mono.just(context));
        when(repository.requiresIsolationEvidence(projectId))
                .thenReturn(Mono.just(false));
        AtomicLong persisted = new AtomicLong();
        AtomicInteger maximumBatch = new AtomicInteger();
        long baselineHeap = usedHeapAfterGc();
        AtomicLong peakHeap = new AtomicLong(baselineHeap);
        when(repository.persistRows(any(), any(), any(), any()))
                .thenAnswer(invocation -> {
                    List<?> batch = invocation.getArgument(2);
                    maximumBatch.accumulateAndGet(batch.size(), Math::max);
                    long total = persisted.addAndGet(batch.size());
                    if (total % 10_000 == 0) {
                        peakHeap.accumulateAndGet(
                                usedHeapAfterGc(),
                                Math::max
                        );
                    }
                    return Mono.empty();
                });
        when(repository.countRows(projectId, runId))
                .thenAnswer(ignored -> Mono.just(persisted.get()));
        var service = new PushCsvIngestionService(
                artifacts,
                parser,
                repository,
                (ignoredProject, rawRecipient) -> hash(rawRecipient)
        );
        long started = System.nanoTime();

        var outcome = service.process(job(
                projectId,
                runId,
                RunStatus.VALIDATING
        )).block();
        Duration elapsed = Duration.ofNanos(System.nanoTime() - started);

        assertThat(outcome).isNotNull();
        assertThat(outcome.checkpointRowNumber()).isEqualTo(TOTAL_ROWS);
        assertThat(outcome.totalRows()).isEqualTo(TOTAL_ROWS);
        assertThat(persisted).hasValue(TOTAL_ROWS);
        assertThat(maximumBatch).hasValue(MAX_BATCH);
        assertThat(peakHeap.get() - baselineHeap)
                .isLessThan(192 * MIB);
        assertThat(elapsed).isLessThan(Duration.ofSeconds(60));
    }

    @Test
    void evaluationProcessesMaximumInputInSequentialBoundedBatches() {
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        EvaluationContext context = new EvaluationContext(
                runId,
                projectId,
                runId,
                null,
                RunType.INITIAL,
                "owner-1",
                MAPPING,
                TOTAL_ROWS,
                1,
                "b".repeat(64),
                STARTED_AT
        );
        long baselineHeap = usedHeapAfterGc();
        List<CorpusRow> corpus = corpus(runId);
        PushArtifactStorePort artifacts = artifactStore();
        PushCsvParserPort parser = mock(
                PushCsvParserPort.class
        );
        when(parser.rows(any(), any())).thenReturn(rows());
        PushEvaluationRepositoryPort repository = mock(
                PushEvaluationRepositoryPort.class
        );
        when(repository.loadEvaluationContext(projectId, runId))
                .thenReturn(Mono.just(context));
        when(repository.loadCorpusRows(projectId, runId))
                .thenReturn(Mono.just(corpus));
        AtomicLong persisted = new AtomicLong();
        AtomicInteger maximumBatch = new AtomicInteger();
        AtomicLong peakHeap = new AtomicLong(baselineHeap);
        when(repository.persistEvaluations(any(), any(), any()))
                .thenAnswer(invocation -> {
                    List<?> batch = invocation.getArgument(2);
                    maximumBatch.accumulateAndGet(batch.size(), Math::max);
                    long total = persisted.addAndGet(batch.size());
                    if (total % 10_000 == 0) {
                        peakHeap.accumulateAndGet(
                                usedHeapAfterGc(),
                                Math::max
                        );
                    }
                    return Mono.empty();
                });
        when(repository.countCompletedEvaluations(projectId, runId))
                .thenAnswer(ignored -> Mono.just(persisted.get()));
        when(repository.countPartialEvaluations(projectId, runId))
                .thenReturn(Mono.just(0L));
        PushEvaluationControlPort controls = mock(
                PushEvaluationControlPort.class
        );
        when(controls.pauseRequested(any())).thenReturn(Mono.just(false));
        PushReferenceSnapshotPort referenceSnapshots = mock(
                PushReferenceSnapshotPort.class
        );
        when(referenceSnapshots.findBoundToRun(projectId, runId))
                .thenReturn(Mono.empty());
        var service = new PushDeterministicEvaluationService(
                artifacts,
                parser,
                repository,
                repository,
                repository,
                controls,
                (ignoredProject, rawRecipient) -> hash(rawRecipient),
                new PushDeterministicRuleEngine(List.of()),
                aggregator(),
                mock(PushRowSemanticRuntimeService.class),
                referenceSnapshots,
                new PushReferenceEvaluationEngine()
        );
        long started = System.nanoTime();

        var outcome = service.process(job(
                projectId,
                runId,
                RunStatus.EVALUATING
        )).block();
        Duration elapsed = Duration.ofNanos(System.nanoTime() - started);

        assertThat(outcome).isNotNull();
        assertThat(outcome.processedRows()).isEqualTo(TOTAL_ROWS);
        assertThat(persisted).hasValue(TOTAL_ROWS);
        assertThat(maximumBatch).hasValue(MAX_BATCH);
        assertThat(peakHeap.get() - baselineHeap)
                .isLessThan(384 * MIB);
        assertThat(elapsed).isLessThan(Duration.ofSeconds(90));
    }

    private static PushArtifactStorePort artifactStore() {
        PushArtifactStorePort artifacts = mock(PushArtifactStorePort.class);
        when(artifacts.streamSource(any(), any(), any()))
                .thenReturn(Flux.empty());
        when(artifacts.stageNormalizedRow(
                any(),
                any(),
                any(),
                any(),
                any()
        )).thenReturn(Mono.just(new PushEvaluationPorts.StoredArtifact(
                "pushquality://staged",
                "c".repeat(64),
                1
        )));
        when(artifacts.promoteStagedNormalizedRows(
                any(),
                any(),
                any(),
                any()
        )).thenAnswer(invocation -> Mono.just(Set.copyOf(
                invocation.<List<UUID>>getArgument(3)
        )));
        when(artifacts.deleteNormalizedRows(any(), any(), any()))
                .thenReturn(Mono.empty());
        when(artifacts.deleteStagedNormalizedRows(
                any(),
                any(),
                any(),
                any()
        )).thenReturn(Mono.empty());
        return artifacts;
    }

    private static Flux<CsvRow> rows() {
        return Flux.range(1, TOTAL_ROWS)
                .map(PushReactiveStreamingSoakTest::row);
    }

    private static CsvRow row(int rowNumber) {
        return new CsvRow(
                rowNumber,
                "recipient-" + rowNumber,
                "insight",
                "context",
                "title-" + rowNumber,
                "description-" + rowNumber
        );
    }

    private static List<CorpusRow> corpus(UUID runId) {
        List<CorpusRow> result = new ArrayList<>(TOTAL_ROWS);
        for (int rowNumber = 1; rowNumber <= TOTAL_ROWS; rowNumber++) {
            CsvRow row = row(rowNumber);
            result.add(new CorpusRow(
                    PushStableIds.forRunRow(runId, rowNumber, "row"),
                    rowNumber,
                    hash(row.id()),
                    PushContentFingerprints.normalizedContentHash(
                            new NormalizedContent(
                                    row.pushTitle(),
                                    row.pushText(),
                                    row.insightTitle(),
                                    row.insightDescription()
                            )
                    )
            ));
        }
        return List.copyOf(result);
    }

    private static DataBuffer csvChunk(int chunk) {
        int first = chunk * 250 + 1;
        StringBuilder csv = new StringBuilder(16_384);
        if (chunk == 0) {
            csv.append(
                    "id,insight_title,insight_description,"
                            + "push_title,push_text\r\n"
            );
        }
        for (int rowNumber = first; rowNumber < first + 250; rowNumber++) {
            csv.append("recipient-")
                    .append(rowNumber)
                    .append(",insight,context,title-")
                    .append(rowNumber)
                    .append(",description-")
                    .append(rowNumber)
                    .append("\r\n");
        }
        return DefaultDataBufferFactory.sharedInstance.wrap(
                csv.toString().getBytes(StandardCharsets.UTF_8)
        );
    }

    private static ClaimedJob job(
            UUID projectId,
            UUID runId,
            RunStatus status
    ) {
        return new ClaimedJob(
                runId,
                projectId,
                status,
                0,
                1,
                "worker-1",
                UUID.randomUUID(),
                STARTED_AT.plus(Duration.ofMinutes(5))
        );
    }

    private static PushEvaluationAggregator aggregator() {
        MetricThresholdEvaluator thresholds = new MetricThresholdEvaluator();
        return new PushEvaluationAggregator(new PushSoftScoringAdapter(
                new ScoringEngine(
                        new MetricNormalizationService(),
                        new MetricAggregationService(),
                        new HardGateEvaluator(thresholds),
                        thresholds,
                        new VerdictResolver(
                                BigDecimal.valueOf(80),
                                BigDecimal.valueOf(65),
                                BigDecimal.ZERO
                        )
                )
        ));
    }

    private static String hash(String value) {
        try {
            return java.util.HexFormat.of().formatHex(
                    java.security.MessageDigest.getInstance("SHA-256")
                            .digest(value.getBytes(StandardCharsets.UTF_8))
            );
        } catch (Exception error) {
            throw new AssertionError(error);
        }
    }

    private static long usedHeapAfterGc() {
        System.gc();
        System.gc();
        return usedHeap();
    }

    private static long usedHeap() {
        Runtime runtime = Runtime.getRuntime();
        return runtime.totalMemory() - runtime.freeMemory();
    }
}
