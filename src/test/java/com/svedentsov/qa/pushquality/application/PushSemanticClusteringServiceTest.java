package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.application.port.artifact
        .PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation
        .PushCsvParserPort;
import com.svedentsov.qa.pushquality.application.port.evaluation
        .PushEvaluationRepositoryPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ColumnMapping;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .EvaluationContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts
        .ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts
        .StageFailure;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer
        .CorpusRow;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
        .NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .ClusteringReceipt;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .ClusteringStart;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .ClusteringStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .ContentMembership;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .EmbeddedContent;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .EmbeddingInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .ProfileDocument;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .SemanticDuplicateAnalysis;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .SemanticDuplicateRequest;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .SemanticRow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.svedentsov.qa.pushquality.domain.PushContentFingerprints
        .normalizedContentHash;
import static com.svedentsov.qa.pushquality.domain
        .PushSemanticDuplicateContracts.ANALYSIS_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PushSemanticClusteringServiceTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final UUID PROJECT_ID =
            UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID RUN_ID =
            UUID.fromString("20000000-0000-0000-0000-000000000001");
    private static final UUID ROW_1 =
            UUID.fromString("30000000-0000-0000-0000-000000000001");
    private static final UUID ROW_2 =
            UUID.fromString("30000000-0000-0000-0000-000000000002");
    private static final UUID ROW_3 =
            UUID.fromString("30000000-0000-0000-0000-000000000003");
    private static final String CONFIG = "a".repeat(64);
    private static final String INPUT = "b".repeat(64);
    private static final String MODEL = "c".repeat(64);
    private static final String CALIBRATION = "d".repeat(64);
    private static final String USER = "e".repeat(64);

    private final PushArtifactStorePort artifacts =
            mock(PushArtifactStorePort.class);
    private final PushCsvParserPort parser = mock(PushCsvParserPort.class);
    private final PushEvaluationRepositoryPort evaluations =
            mock(PushEvaluationRepositoryPort.class);
    private final PushSemanticClusteringRepository repository =
            mock(PushSemanticClusteringRepository.class);
    private final PushSemanticEmbeddingPort embeddings =
            mock(PushSemanticEmbeddingPort.class);
    private final PushSemanticDuplicateAnalyzer analyzer =
            mock(PushSemanticDuplicateAnalyzer.class);
    private final PushSemanticClusteringService service =
            new PushSemanticClusteringService(
                    artifacts,
                    parser,
                    evaluations,
                    repository,
                    new PushSemanticClusteringProfileResolver(),
                    embeddings,
                    analyzer
            );

    @BeforeEach
    void allowRuntimeVerificationByDefault() {
        when(embeddings.verifyRuntime(any())).thenReturn(Mono.empty());
    }

    @Test
    void terminalReceiptsAreReturnedWithoutResumingWork() {
        AtomicInteger profileSubscriptions = new AtomicInteger();
        when(repository.loadProfileDocument(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.defer(() -> {
                    profileSubscriptions.incrementAndGet();
                    return Mono.empty();
                }));
        when(repository.findReceipt(PROJECT_ID, RUN_ID))
                .thenReturn(
                        Mono.just(receipt(ClusteringStatus.COMPLETED, null)),
                        Mono.just(receipt(
                                ClusteringStatus.PARTIAL,
                                "VECTOR_INDEX_UNAVAILABLE"
                        )),
                        Mono.just(receipt(
                                ClusteringStatus.FAILED,
                                "SEMANTIC_CLUSTERING_FAILED"
                        )),
                        Mono.just(receipt(
                                ClusteringStatus.NOT_CONFIGURED,
                                null
                        ))
                );

        for (ClusteringStatus expected : List.of(
                ClusteringStatus.COMPLETED,
                ClusteringStatus.PARTIAL,
                ClusteringStatus.FAILED,
                ClusteringStatus.NOT_CONFIGURED
        )) {
            StepVerifier.create(service.ensureCompleted(job()))
                    .assertNext(outcome -> assertThat(
                            outcome.receipt().status()
                    ).isEqualTo(expected))
                    .verifyComplete();
        }

        assertThat(profileSubscriptions).hasValue(0);
        verify(repository, times(4)).findReceipt(PROJECT_ID, RUN_ID);
        verify(repository, never()).start(any());
        verifyNoInteractions(artifacts, parser, evaluations, embeddings,
                analyzer);
    }

    @Test
    void missingActiveProfileFailsClosedWithoutRetryStorm() {
        when(repository.findReceipt(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.empty());
        when(repository.loadProfileDocument(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.ensureCompleted(job()))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(StageFailure.class);
                    StageFailure failure = (StageFailure) error;
                    assertThat(failure.failureCode())
                            .isEqualTo(
                                    "SEMANTIC_CLUSTERING_PROFILE_NOT_FOUND"
                            );
                    assertThat(failure.retryable()).isFalse();
                })
                .verify();

        verify(repository, never()).start(any());
        verifyNoInteractions(artifacts, parser, evaluations, embeddings,
                analyzer);
    }

    @Test
    void invalidProfileFailsClosedBeforeStartingOrReadingArtifacts() {
        ProfileDocument document = document(
                JSON.createObjectNode()
                        .put("enabled", true)
                        .put("profileVersion", "profile-v1")
        );
        ClusteringReceipt failed = receipt(
                ClusteringStatus.FAILED,
                "SEMANTIC_CLUSTERING_PROFILE_INVALID"
        );
        when(repository.findReceipt(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.empty());
        when(repository.loadProfileDocument(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(document));
        when(repository.fail(
                eq(document),
                isNull(),
                eq("SEMANTIC_CLUSTERING_PROFILE_INVALID"),
                eq(0),
                eq(0),
                eq(Map.of("SEMANTIC_CLUSTERING_PROFILE_INVALID", 1L))
        )).thenReturn(Mono.just(failed));

        StepVerifier.create(service.ensureCompleted(job()))
                .assertNext(outcome -> {
                    assertThat(outcome.receipt()).isSameAs(failed);
                    assertThat(outcome.diagnosticCodes())
                            .containsExactly(
                                    "SEMANTIC_CLUSTERING_PROFILE_INVALID"
                            );
                })
                .verifyComplete();

        verify(repository, never()).start(any());
        verifyNoInteractions(artifacts, parser, evaluations, embeddings,
                analyzer);
    }

    @Test
    void disabledProfileProducesDurableNotConfiguredReceipt() {
        ProfileDocument document = document(
                JSON.createObjectNode().put("enabled", false)
        );
        ClusteringReceipt notConfigured = receipt(
                ClusteringStatus.NOT_CONFIGURED,
                null
        );
        when(repository.findReceipt(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.empty());
        when(repository.loadProfileDocument(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(document));
        when(repository.recordNotConfigured(document))
                .thenReturn(Mono.just(notConfigured));

        StepVerifier.create(service.ensureCompleted(job()))
                .assertNext(outcome -> {
                    assertThat(outcome.receipt()).isSameAs(notConfigured);
                    assertThat(outcome.diagnosticCodes())
                            .containsExactly(
                                    "SEMANTIC_CLUSTERING_NOT_CONFIGURED"
                            );
                })
                .verifyComplete();

        verify(repository).recordNotConfigured(document);
        verify(repository, never()).start(any());
        verifyNoInteractions(artifacts, parser, evaluations, embeddings,
                analyzer);
    }

    @Test
    void missingAggregationContextBecomesPartialReceiptAfterStart() {
        ProfileDocument document = document(validProfile(2));
        ClusteringReceipt failed = receipt(
                ClusteringStatus.PARTIAL,
                "SEMANTIC_CLUSTERING_CONTEXT_NOT_FOUND"
        );
        when(repository.findReceipt(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.empty());
        when(repository.loadProfileDocument(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(document));
        when(repository.start(any())).thenReturn(Mono.empty());
        when(evaluations.loadAggregationContext(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.empty());
        when(evaluations.loadCorpusRows(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(List.of()));
        when(repository.loadEmbeddedContentHashes(any()))
                .thenReturn(Mono.just(Set.of()));
        when(repository.loadContentMemberships(any()))
                .thenReturn(Mono.just(List.of()));
        when(repository.fail(
                eq(document),
                any(ClusteringStart.class),
                eq("SEMANTIC_CLUSTERING_CONTEXT_NOT_FOUND"),
                eq(0),
                eq(0),
                eq(Map.of(
                        "SEMANTIC_CLUSTERING_CONTEXT_NOT_FOUND",
                        1L
                ))
        )).thenReturn(Mono.just(failed));

        StepVerifier.create(service.ensureCompleted(job()))
                .assertNext(outcome -> assertThat(outcome.receipt())
                        .isSameAs(failed))
                .verifyComplete();

        verify(repository).start(any());
        verify(repository).fail(
                eq(document),
                any(ClusteringStart.class),
                eq("SEMANTIC_CLUSTERING_CONTEXT_NOT_FOUND"),
                eq(0),
                eq(0),
                any()
        );
        verify(artifacts, never()).streamSource(
                eq(PROJECT_ID),
                eq(RUN_ID),
                any()
        );
        verify(embeddings).verifyRuntime(any());
        verify(embeddings, never()).embed(any(), anyList());
        verifyNoInteractions(parser, analyzer);
    }

    @Test
    void runtimeVerificationFailureStopsBeforeInputSubscription() {
        ProfileDocument document = document(validProfile(2));
        String failureCode = "SEMANTIC_EMBEDDING_RUNTIME_MISMATCH";
        ClusteringReceipt failed = receipt(
                ClusteringStatus.PARTIAL,
                failureCode
        );
        AtomicInteger inputSubscriptions = new AtomicInteger();
        when(repository.findReceipt(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.empty());
        when(repository.loadProfileDocument(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(document));
        when(repository.start(any())).thenReturn(Mono.empty());
        when(evaluations.loadAggregationContext(PROJECT_ID, RUN_ID))
                .thenAnswer(ignored -> countedEmpty(inputSubscriptions));
        when(evaluations.loadCorpusRows(PROJECT_ID, RUN_ID))
                .thenAnswer(ignored -> countedEmpty(inputSubscriptions));
        when(repository.loadEmbeddedContentHashes(any()))
                .thenAnswer(ignored -> countedEmpty(inputSubscriptions));
        when(repository.loadContentMemberships(any()))
                .thenAnswer(ignored -> countedEmpty(inputSubscriptions));
        when(embeddings.verifyRuntime(any())).thenReturn(Mono.error(
                new IllegalStateException(failureCode)
        ));
        when(repository.fail(
                eq(document),
                any(ClusteringStart.class),
                eq(failureCode),
                eq(0),
                eq(0),
                eq(Map.of(failureCode, 1L))
        )).thenReturn(Mono.just(failed));

        StepVerifier.create(service.ensureCompleted(job()))
                .assertNext(outcome -> assertThat(outcome.receipt())
                        .isSameAs(failed))
                .verifyComplete();

        assertThat(inputSubscriptions).hasValue(0);
        verify(embeddings).verifyRuntime(any());
        verify(embeddings, never()).embed(any(), anyList());
        verifyNoInteractions(artifacts, parser, analyzer);
    }

    @Test
    void failureAfterFlushReportsOnlyPersistedRowCoverage()
            throws Exception {
        int totalRows = 7;
        String failureCode = "SEMANTIC_SOURCE_ABORTED";
        ProfileDocument document = document(
                validProfile(2),
                totalRows
        );
        List<CsvRow> rows = List.of(
                new CsvRow(1, "u1", "existing", "body"),
                new CsvRow(2, "u2", "alpha", "one"),
                new CsvRow(3, "u3", "alpha", "one"),
                new CsvRow(4, "u4", "beta", "two"),
                new CsvRow(5, "u5", "alpha", "one"),
                new CsvRow(6, "u6", "beta", "two"),
                new CsvRow(7, "u7", "gamma", "three")
        );
        List<CorpusRow> corpus = rows.stream()
                .map(row -> new CorpusRow(
                        rowId(Math.toIntExact(row.rowNumber())),
                        Math.toIntExact(row.rowNumber()),
                        USER,
                        contentHash(row)
                ))
                .toList();
        String existingHash = contentHash(rows.get(0));
        String alphaHash = contentHash(rows.get(1));
        String betaHash = contentHash(rows.get(3));
        ClusteringReceipt failed = partialReceipt(
                totalRows,
                totalRows,
                6,
                failureCode
        );
        List<List<EmbeddingInput>> batches = new ArrayList<>();

        when(repository.findReceipt(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.empty());
        when(repository.loadProfileDocument(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(document));
        when(repository.start(any())).thenReturn(Mono.empty());
        when(evaluations.loadAggregationContext(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(context(totalRows)));
        when(evaluations.loadCorpusRows(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(corpus));
        when(repository.loadEmbeddedContentHashes(any()))
                .thenReturn(Mono.just(Set.of(existingHash)));
        when(repository.loadContentMemberships(any()))
                .thenReturn(Mono.just(List.of()));
        when(parser.rows(any(), any())).thenReturn(Flux.concat(
                Flux.fromIterable(rows),
                Flux.error(new IllegalStateException(failureCode))
        ));
        when(embeddings.embed(any(), anyList()))
                .thenAnswer(invocation -> {
                    List<EmbeddingInput> inputs = invocation.getArgument(1);
                    batches.add(List.copyOf(inputs));
                    return inputs.stream()
                            .map(input -> new EmbeddedContent(
                                    input.contentHash(),
                                    unitVector()
                            ))
                            .toList();
                });
        when(repository.persistEmbeddings(any(), anyList()))
                .thenReturn(Mono.empty());
        when(repository.fail(
                eq(document),
                any(ClusteringStart.class),
                eq(failureCode),
                eq(totalRows),
                eq(6),
                eq(Map.of(failureCode, 1L))
        )).thenReturn(Mono.just(failed));
        when(artifacts.streamSource(
                eq(PROJECT_ID),
                eq(RUN_ID),
                any()
        )).thenReturn(Flux.empty());

        StepVerifier.create(service.ensureCompleted(job()))
                .assertNext(outcome -> {
                    assertThat(outcome.receipt()).isSameAs(failed);
                    assertThat(outcome.receipt().eligibleRows())
                            .isEqualTo(totalRows);
                    assertThat(outcome.receipt().embeddedRows())
                            .isEqualTo(6);
                })
                .verifyComplete();

        assertThat(batches).hasSize(1);
        assertThat(batches.get(0))
                .extracting(EmbeddingInput::contentHash)
                .containsExactly(alphaHash, betaHash);
        verify(repository).persistEmbeddings(any(), anyList());
        verify(repository).fail(
                eq(document),
                any(ClusteringStart.class),
                eq(failureCode),
                eq(totalRows),
                eq(6),
                eq(Map.of(failureCode, 1L))
        );
        verify(analyzer, never()).analyze(any());
    }

    @Test
    void embeddingPersistenceFailureStopsBeforeAccumulatingAnotherBatch()
            throws Exception {
        int totalRows = 4;
        String failureCode = "SEMANTIC_PERSIST_FAILED";
        ProfileDocument document = document(validProfile(2), totalRows);
        List<CsvRow> rows = List.of(
                new CsvRow(1, "u1", "alpha", "one"),
                new CsvRow(2, "u2", "beta", "two"),
                new CsvRow(3, "u3", "gamma", "three"),
                new CsvRow(4, "u4", "delta", "four")
        );
        List<CorpusRow> corpus = rows.stream()
                .map(row -> new CorpusRow(
                        rowId(Math.toIntExact(row.rowNumber())),
                        Math.toIntExact(row.rowNumber()),
                        USER,
                        contentHash(row)
                ))
                .toList();
        AtomicInteger consumed = new AtomicInteger();
        ClusteringReceipt failed = partialReceipt(
                totalRows,
                2,
                0,
                failureCode
        );

        when(repository.findReceipt(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.empty());
        when(repository.loadProfileDocument(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(document));
        when(repository.start(any())).thenReturn(Mono.empty());
        when(evaluations.loadAggregationContext(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(context(totalRows)));
        when(evaluations.loadCorpusRows(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(corpus));
        when(repository.loadEmbeddedContentHashes(any()))
                .thenReturn(Mono.just(Set.of()));
        when(repository.loadContentMemberships(any()))
                .thenReturn(Mono.just(List.of()));
        when(parser.rows(any(), any())).thenReturn(
                Flux.fromIterable(rows).doOnNext(ignored ->
                        consumed.incrementAndGet())
        );
        when(embeddings.embed(any(), anyList()))
                .thenAnswer(invocation -> invocation
                        .<List<EmbeddingInput>>getArgument(1)
                        .stream()
                        .map(input -> new EmbeddedContent(
                                input.contentHash(),
                                unitVector()
                        ))
                        .toList());
        when(repository.persistEmbeddings(any(), anyList()))
                .thenReturn(Mono.error(new IllegalStateException(
                        failureCode
                )));
        when(repository.fail(
                eq(document),
                any(ClusteringStart.class),
                eq(failureCode),
                eq(2),
                eq(0),
                eq(Map.of(failureCode, 1L))
        )).thenReturn(Mono.just(failed));
        when(artifacts.streamSource(
                eq(PROJECT_ID),
                eq(RUN_ID),
                any()
        )).thenReturn(Flux.empty());

        StepVerifier.create(service.ensureCompleted(job()))
                .assertNext(outcome -> assertThat(outcome.receipt())
                        .isSameAs(failed))
                .verifyComplete();

        assertThat(consumed.get()).isBetween(2, 3);
        verify(embeddings, times(1)).embed(any(), anyList());
        verify(repository, times(1))
                .persistEmbeddings(any(), anyList());
        verify(analyzer, never()).analyze(any());
    }

    @Test
    void resumesRunningReceiptAndEmbedsOnlyUnknownUniqueContent()
            throws Exception {
        ProfileDocument document = document(validProfile(1));
        String hashA = normalizedContentHash(
                new NormalizedContent("alpha", "one")
        );
        String hashB = normalizedContentHash(
                new NormalizedContent("beta", "two")
        );
        List<CorpusRow> corpus = List.of(
                new CorpusRow(ROW_1, 1, USER, hashA),
                new CorpusRow(ROW_2, 2, USER, hashB),
                new CorpusRow(ROW_3, 3, USER, hashB)
        );
        List<ContentMembership> existingMemberships = List.of(
                membership(hashA, new SemanticRow(ROW_1, 1))
        );
        List<ContentMembership> allMemberships = List.of(
                existingMemberships.get(0),
                membership(
                        hashB,
                        new SemanticRow(ROW_2, 2),
                        new SemanticRow(ROW_3, 3)
                )
        );
        ClusteringReceipt completed = receipt(
                ClusteringStatus.COMPLETED,
                null
        );
        SemanticDuplicateAnalysis analysis =
                mock(SemanticDuplicateAnalysis.class);
        List<List<EmbeddingInput>> batches = new ArrayList<>();
        AtomicReference<SemanticDuplicateRequest> analyzed =
                new AtomicReference<>();

        when(repository.findReceipt(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(receipt(
                        ClusteringStatus.RUNNING,
                        null
                )));
        when(repository.loadProfileDocument(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(document));
        when(repository.start(any())).thenReturn(Mono.empty());
        when(evaluations.loadAggregationContext(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(context()));
        when(evaluations.loadCorpusRows(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(corpus));
        when(repository.loadEmbeddedContentHashes(any()))
                .thenReturn(Mono.just(Set.of(hashA)));
        when(repository.loadContentMemberships(any()))
                .thenReturn(Mono.just(allMemberships));
        when(parser.rows(any(), any())).thenReturn(Flux.just(
                new CsvRow(1, "u1", "alpha", "one"),
                new CsvRow(2, "u2", "beta", "two"),
                new CsvRow(3, "u3", "beta", "two")
        ));
        when(embeddings.embed(any(), anyList()))
                .thenAnswer(invocation -> {
                    List<EmbeddingInput> inputs = invocation.getArgument(1);
                    batches.add(List.copyOf(inputs));
                    return inputs.stream()
                            .map(input -> new EmbeddedContent(
                                    input.contentHash(),
                                    unitVector()
                            ))
                            .toList();
                });
        when(repository.persistEmbeddings(any(), anyList()))
                .thenReturn(Mono.empty());
        when(analyzer.analyze(any())).thenAnswer(invocation -> {
            analyzed.set(invocation.getArgument(0));
            return Mono.just(analysis);
        });
        when(repository.complete(any(), eq(analysis)))
                .thenReturn(Mono.just(completed));
        when(repository.fail(
                any(),
                any(),
                any(),
                any(Integer.class),
                any(Integer.class),
                any()
        )).thenReturn(Mono.just(receipt(
                ClusteringStatus.PARTIAL,
                "SEMANTIC_CLUSTERING_FAILED"
        )));
        when(artifacts.streamSource(
                eq(PROJECT_ID),
                eq(RUN_ID),
                any()
        )).thenReturn(Flux.empty());

        StepVerifier.create(service.ensureCompleted(job()))
                .assertNext(outcome -> assertThat(outcome.receipt())
                        .isSameAs(completed))
                .verifyComplete();

        assertThat(batches).hasSize(1);
        assertThat(batches.get(0))
                .extracting(EmbeddingInput::contentHash)
                .containsExactly(hashB);
        assertThat(analyzed.get().contents())
                .extracting(content -> content.contentHash())
                .containsExactlyInAnyOrder(hashA, hashB);
        assertThat(analyzed.get().contents().stream()
                .filter(content -> content.contentHash().equals(hashB))
                .findFirst()
                .orElseThrow()
                .rows())
                .extracting(SemanticRow::rowNumber)
                .containsExactly(2, 3);
        verify(embeddings).verifyRuntime(any());
        verify(repository).persistEmbeddings(any(), anyList());
        verify(repository).complete(any(), eq(analysis));
        verify(repository, never()).fail(
                any(),
                any(),
                any(),
                any(Integer.class),
                any(Integer.class),
                any()
        );
    }

    private static ClaimedJob job() {
        return new ClaimedJob(
                RUN_ID,
                PROJECT_ID,
                RunStatus.AGGREGATING,
                0,
                1,
                "worker-1",
                UUID.fromString(
                        "40000000-0000-0000-0000-000000000001"
                ),
                Instant.parse("2026-07-30T12:05:00Z")
        );
    }

    private static EvaluationContext context() {
        return context(3);
    }

    private static EvaluationContext context(int expectedRows) {
        return new EvaluationContext(
                RUN_ID,
                PROJECT_ID,
                RUN_ID,
                null,
                RunType.INITIAL,
                "owner-1",
                new ColumnMapping("user_id", "title", "description"),
                expectedRows,
                1,
                CONFIG,
                null,
                false,
                Instant.parse("2026-07-30T12:00:00Z"),
                null,
                null
        );
    }

    private static ProfileDocument document(ObjectNode configuration) {
        return document(configuration, 3);
    }

    private static ProfileDocument document(
            ObjectNode configuration,
            int totalRows
    ) {
        ObjectNode thresholds = JSON.createObjectNode();
        thresholds.set("semanticClustering", configuration);
        return new ProfileDocument(
                PROJECT_ID,
                RUN_ID,
                CONFIG,
                INPUT,
                totalRows,
                thresholds,
                Instant.parse("2026-08-06T00:00:00Z")
        );
    }

    private static ObjectNode validProfile(int embeddingBatchSize) {
        return JSON.createObjectNode()
                .put("enabled", true)
                .put("profileVersion", "push-semantic-clustering-v1")
                .put("algorithmVersion", ANALYSIS_VERSION)
                .put(
                        "candidateIndexVersion",
                        "pgvector-hnsw-cosine-v1"
                )
                .put("embeddingVersion", "embedding-v1")
                .put("thresholdVersion", "threshold-v1")
                .put("cosineThreshold", 0.82)
                .put("maxCandidatesPerContent", 32)
                .put("embeddingModelDigest", MODEL)
                .put("normalizationVersion", "l2-normalization-v1")
                .put("calibrationManifestDigest", CALIBRATION)
                .put("dimensions", 1_024)
                .put("embeddingBatchSize", embeddingBatchSize)
                .put("candidatePageSize", 2_048);
    }

    private static ContentMembership membership(
            String contentHash,
            SemanticRow... rows
    ) {
        return new ContentMembership(contentHash, List.of(rows));
    }

    private static ClusteringReceipt receipt(
            ClusteringStatus status,
            String reason
    ) {
        boolean completed = status == ClusteringStatus.COMPLETED;
        String effectiveReason =
                status == ClusteringStatus.NOT_CONFIGURED
                        && reason == null
                        ? "SEMANTIC_CLUSTERING_NOT_CONFIGURED"
                        : reason;
        return new ClusteringReceipt(
                PROJECT_ID,
                RUN_ID,
                CONFIG,
                status,
                status == ClusteringStatus.NOT_CONFIGURED
                        ? null
                        : "push-semantic-clustering-v1",
                INPUT,
                3,
                completed ? 3 : 0,
                completed ? 3 : 0,
                completed ? 3 : 0,
                completed ? 2 : 0,
                completed ? 2.0 : null,
                effectiveReason,
                effectiveReason == null
                        ? Map.of()
                        : Map.of(effectiveReason, 1L)
        );
    }

    private static ClusteringReceipt partialReceipt(
            int totalRows,
            int eligibleRows,
            int embeddedRows,
            String reason
    ) {
        return new ClusteringReceipt(
                PROJECT_ID,
                RUN_ID,
                CONFIG,
                ClusteringStatus.PARTIAL,
                "push-semantic-clustering-v1",
                INPUT,
                totalRows,
                eligibleRows,
                embeddedRows,
                0,
                0,
                null,
                reason,
                Map.of(reason, 1L)
        );
    }

    private static float[] unitVector() {
        float[] vector = new float[1_024];
        vector[0] = 1.0f;
        return vector;
    }

    private static String contentHash(CsvRow row) {
        return normalizedContentHash(new NormalizedContent(
                row.title(),
                row.description()
        ));
    }

    private static UUID rowId(int rowNumber) {
        return UUID.fromString(
                "30000000-0000-0000-0000-"
                        + "%012d".formatted(rowNumber)
        );
    }

    private static <T> Mono<T> countedEmpty(AtomicInteger subscriptions) {
        return Mono.defer(() -> {
            subscriptions.incrementAndGet();
            return Mono.empty();
        });
    }
}
