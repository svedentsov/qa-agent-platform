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
        .InputSchemaSnapshot;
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
        .SemanticCluster;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .RowClusterAssignment;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .SemanticRow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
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
import static com.svedentsov.qa.pushquality.domain
        .PushSemanticDuplicateContracts.EXACT_COSINE_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeout;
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
                                ClusteringStatus.NOT_APPLICABLE,
                                "SEMANTIC_CLUSTERING_USER_ID_NOT_AVAILABLE"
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
                ClusteringStatus.NOT_APPLICABLE,
                ClusteringStatus.NOT_CONFIGURED
        )) {
            StepVerifier.create(service.ensureCompleted(job()))
                    .assertNext(outcome -> assertThat(
                            outcome.receipt().status()
                    ).isEqualTo(expected))
                    .verifyComplete();
        }

        assertThat(profileSubscriptions).hasValue(0);
        verify(repository, times(5)).findReceipt(PROJECT_ID, RUN_ID);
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
    void missingUserIdsProduceNotApplicableWithoutEmbeddingOrSourceRead() {
        ProfileDocument document = document(validProfile(2));
        ClusteringReceipt notApplicable = receipt(
                ClusteringStatus.NOT_APPLICABLE,
                "SEMANTIC_CLUSTERING_USER_ID_NOT_AVAILABLE"
        );
        List<CorpusRow> corpus = List.of(
                new CorpusRow(ROW_1, 1, null, "1".repeat(64)),
                new CorpusRow(ROW_2, 2, null, "2".repeat(64)),
                new CorpusRow(ROW_3, 3, null, "3".repeat(64))
        );
        when(repository.findReceipt(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.empty());
        when(repository.loadProfileDocument(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(document));
        when(repository.start(any())).thenReturn(Mono.empty());
        when(evaluations.loadAggregationContext(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(context()));
        when(evaluations.loadCorpusRows(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(corpus));
        when(repository.loadEmbeddedContentHashes(any()))
                .thenReturn(Mono.just(Set.of()));
        when(repository.loadContentMemberships(any()))
                .thenReturn(Mono.just(List.of()));
        when(repository.recordNotApplicable(
                any(ClusteringStart.class),
                eq("SEMANTIC_CLUSTERING_USER_ID_NOT_AVAILABLE")
        )).thenReturn(Mono.just(notApplicable));

        StepVerifier.create(service.ensureCompleted(job()))
                .assertNext(outcome -> {
                    assertThat(outcome.receipt()).isSameAs(notApplicable);
                    assertThat(outcome.diagnosticCodes()).containsExactly(
                            "SEMANTIC_CLUSTERING_USER_ID_NOT_AVAILABLE"
                    );
                })
                .verifyComplete();

        verify(repository).recordNotApplicable(
                any(ClusteringStart.class),
                eq("SEMANTIC_CLUSTERING_USER_ID_NOT_AVAILABLE")
        );
        verifyNoInteractions(artifacts, parser, embeddings, analyzer);
    }

    @Test
    void mixedInputClustersOnlyRowsThatHaveUserIds() throws Exception {
        List<CsvRow> rows = List.of(
                new CsvRow(1, "user-a", null, null, "Первый", "Вариант"),
                new CsvRow(2, null, null, null, "Без id", "Не группировать"),
                new CsvRow(3, "user-a", null, null, "Второй", "Вариант")
        );
        String firstHash = contentHash(rows.get(0));
        String skippedHash = contentHash(rows.get(1));
        String thirdHash = contentHash(rows.get(2));
        List<CorpusRow> corpus = List.of(
                new CorpusRow(ROW_1, 1, USER, firstHash),
                new CorpusRow(ROW_2, 2, null, skippedHash),
                new CorpusRow(ROW_3, 3, USER, thirdHash)
        );
        List<ContentMembership> memberships = List.of(
                new ContentMembership(USER, firstHash,
                        List.of(new SemanticRow(ROW_1, 1))),
                new ContentMembership(USER, thirdHash,
                        List.of(new SemanticRow(ROW_3, 3)))
        );
        ProfileDocument document = document(validProfile(2));
        ClusteringReceipt completed = new ClusteringReceipt(
                PROJECT_ID, RUN_ID, CONFIG, ClusteringStatus.COMPLETED,
                "push-semantic-clustering-v1", INPUT,
                3, 2, 2, 2, 2, 2.0, null, Map.of()
        );
        AtomicReference<SemanticDuplicateRequest> analyzed =
                new AtomicReference<>();

        when(repository.findReceipt(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.empty());
        when(repository.loadProfileDocument(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(document));
        when(repository.start(any())).thenReturn(Mono.empty());
        when(evaluations.loadAggregationContext(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(context()));
        when(evaluations.loadCorpusRows(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(corpus));
        when(repository.loadEmbeddedContentHashes(any()))
                .thenReturn(Mono.just(Set.of(firstHash, thirdHash)));
        when(repository.loadContentMemberships(any()))
                .thenReturn(Mono.just(memberships));
        when(parser.rows(any(), any())).thenReturn(Flux.fromIterable(rows));
        when(artifacts.streamSource(eq(PROJECT_ID), eq(RUN_ID), any()))
                .thenReturn(Flux.empty());
        when(analyzer.analyze(any())).thenAnswer(invocation -> {
            SemanticDuplicateRequest request = invocation.getArgument(0);
            analyzed.set(request);
            return Mono.just(oneNearDuplicateCluster(request));
        });
        when(repository.complete(any(), any()))
                .thenReturn(Mono.just(completed));

        StepVerifier.create(service.ensureCompleted(job()))
                .assertNext(outcome -> assertThat(outcome.receipt())
                        .isSameAs(completed))
                .verifyComplete();

        assertThat(analyzed.get().contents().stream()
                .flatMap(content -> content.rows().stream())
                .map(SemanticRow::rowNumber)
                .toList())
                .containsExactly(1, 3);
        verify(embeddings, never()).embed(any(), anyList());
        verify(repository, never()).recordNotApplicable(any(), any());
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
        verify(embeddings, never()).verifyRuntime(any());
        verify(embeddings, never()).embed(any(), anyList());
        verifyNoInteractions(parser, analyzer);
    }

    @Test
    void runtimeVerificationFailureStopsBeforeSourceSubscription() {
        ProfileDocument document = document(validProfile(2));
        String failureCode = "SEMANTIC_EMBEDDING_RUNTIME_MISMATCH";
        ClusteringReceipt failed = receipt(
                ClusteringStatus.PARTIAL,
                failureCode
        );
        List<CorpusRow> corpus = List.of(
                new CorpusRow(ROW_1, 1, USER, "1".repeat(64)),
                new CorpusRow(ROW_2, 2, USER, "2".repeat(64)),
                new CorpusRow(ROW_3, 3, USER, "3".repeat(64))
        );
        when(repository.findReceipt(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.empty());
        when(repository.loadProfileDocument(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(document));
        when(repository.start(any())).thenReturn(Mono.empty());
        when(evaluations.loadAggregationContext(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(context()));
        when(evaluations.loadCorpusRows(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(corpus));
        when(repository.loadEmbeddedContentHashes(any()))
                .thenReturn(Mono.just(Set.of()));
        when(repository.loadContentMemberships(any()))
                .thenReturn(Mono.just(List.of()));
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

        verify(embeddings).verifyRuntime(any());
        verify(embeddings, never()).embed(any(), anyList());
        verify(repository).fail(
                eq(document),
                any(ClusteringStart.class),
                eq(failureCode),
                eq(0),
                eq(0),
                eq(Map.of(failureCode, 1L))
        );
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
                new CsvRow(1, "u1", "insight", "context", "existing", "body"),
                new CsvRow(2, "u2", "insight", "context", "alpha", "one"),
                new CsvRow(3, "u3", "insight", "context", "alpha", "one"),
                new CsvRow(4, "u4", "insight", "context", "beta", "two"),
                new CsvRow(5, "u5", "insight", "context", "alpha", "one"),
                new CsvRow(6, "u6", "insight", "context", "beta", "two"),
                new CsvRow(7, "u7", "insight", "context", "gamma", "three")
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
                new CsvRow(1, "u1", "insight", "context", "alpha", "one"),
                new CsvRow(2, "u2", "insight", "context", "beta", "two"),
                new CsvRow(3, "u3", "insight", "context", "gamma", "three"),
                new CsvRow(4, "u4", "insight", "context", "delta", "four")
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
                new NormalizedContent(
                        "alpha",
                        "one",
                        "insight",
                        "context"
                )
        );
        String hashB = normalizedContentHash(
                new NormalizedContent(
                        "beta",
                        "two",
                        "insight",
                        "context"
                )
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
                new CsvRow(1, "u1", "insight", "context", "alpha", "one"),
                new CsvRow(2, "u2", "insight", "context", "beta", "two"),
                new CsvRow(3, "u3", "insight", "context", "beta", "two")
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

    @Test
    void keepsSemanticClustersStrictlyInsideEachSubjectScope()
            throws Exception {
        int totalRows = 4;
        String subjectA = "1".repeat(64);
        String subjectB = "2".repeat(64);
        List<CsvRow> rows = List.of(
                new CsvRow(1, "subject-a", "Интерес", "Сигнал",
                        "Общее предложение", "Первый вариант"),
                new CsvRow(2, "subject-a", "Интерес", "Сигнал",
                        "Похожее предложение", "Второй вариант"),
                new CsvRow(3, "subject-b", "Интерес", "Сигнал",
                        "Общее предложение", "Первый вариант"),
                new CsvRow(4, "subject-b", "Интерес", "Сигнал",
                        "Другое предложение", "Третий вариант")
        );
        String sharedHash = contentHash(rows.get(0));
        String subjectAHash = contentHash(rows.get(1));
        String subjectBHash = contentHash(rows.get(3));
        assertThat(contentHash(rows.get(2))).isEqualTo(sharedHash);
        List<CorpusRow> corpus = List.of(
                new CorpusRow(ROW_1, 1, subjectA, sharedHash),
                new CorpusRow(ROW_2, 2, subjectA, subjectAHash),
                new CorpusRow(ROW_3, 3, subjectB, sharedHash),
                new CorpusRow(rowId(4), 4, subjectB, subjectBHash)
        );
        List<ContentMembership> memberships = List.of(
                new ContentMembership(subjectA, sharedHash,
                        List.of(new SemanticRow(ROW_1, 1))),
                new ContentMembership(subjectA, subjectAHash,
                        List.of(new SemanticRow(ROW_2, 2))),
                new ContentMembership(subjectB, sharedHash,
                        List.of(new SemanticRow(ROW_3, 3))),
                new ContentMembership(subjectB, subjectBHash,
                        List.of(new SemanticRow(rowId(4), 4)))
        );
        ProfileDocument document = document(validProfile(64), totalRows);
        List<SemanticDuplicateRequest> requests = new ArrayList<>();
        AtomicReference<SemanticDuplicateAnalysis> merged =
                new AtomicReference<>();
        ClusteringReceipt completed = new ClusteringReceipt(
                PROJECT_ID,
                RUN_ID,
                CONFIG,
                ClusteringStatus.COMPLETED,
                "push-semantic-clustering-v1",
                INPUT,
                totalRows,
                totalRows,
                totalRows,
                totalRows,
                totalRows,
                2.0,
                null,
                Map.of()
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
                .thenReturn(Mono.just(Set.of(
                        sharedHash,
                        subjectAHash,
                        subjectBHash
                )));
        when(repository.loadContentMemberships(any()))
                .thenReturn(Mono.just(memberships));
        when(parser.rows(any(), any())).thenReturn(Flux.fromIterable(rows));
        when(artifacts.streamSource(
                eq(PROJECT_ID),
                eq(RUN_ID),
                any()
        )).thenReturn(Flux.empty());
        when(analyzer.analyze(any())).thenAnswer(invocation -> {
            SemanticDuplicateRequest request = invocation.getArgument(0);
            requests.add(request);
            return Mono.just(oneNearDuplicateCluster(request));
        });
        when(repository.complete(any(), any())).thenAnswer(invocation -> {
            merged.set(invocation.getArgument(1));
            return Mono.just(completed);
        });
        when(repository.fail(
                any(), any(), any(), any(Integer.class),
                any(Integer.class), any()
        )).thenAnswer(invocation -> Mono.error(new AssertionError(
                "Unexpected clustering failure: " + invocation.getArgument(2)
        )));

        StepVerifier.create(service.ensureCompleted(job()))
                .assertNext(outcome -> assertThat(outcome.receipt())
                        .isSameAs(completed))
                .verifyComplete();

        assertThat(requests).hasSize(2);
        assertThat(requests)
                .extracting(request -> request.contents().stream()
                        .flatMap(content -> content.rows().stream())
                        .map(SemanticRow::rowNumber)
                        .sorted()
                        .toList())
                .containsExactly(List.of(1, 2), List.of(3, 4));
        assertThat(requests.stream()
                .filter(request -> request.contents().stream()
                        .anyMatch(content -> content.contentHash()
                                .equals(sharedHash))))
                .hasSize(2);
        assertThat(merged.get()).isNotNull();
        assertThat(merged.get().clusters())
                .extracting(cluster -> cluster.rows().stream()
                        .map(SemanticRow::rowNumber)
                        .sorted()
                        .toList())
                .containsExactly(List.of(1, 2), List.of(3, 4));
        verify(analyzer, times(2)).analyze(any());
        verify(embeddings, never()).embed(any(), anyList());
    }

    @Test
    void groupsMaximumRunRowsForOneSubjectWithinLinearPlanningBudget() {
        int maximumRows = 100_000;
        ProfileDocument document = document(validProfile(256), maximumRows);
        List<CorpusRow> corpus = new ArrayList<>(maximumRows);
        List<ContentMembership> memberships = new ArrayList<>(maximumRows);
        List<CsvRow> rows = new ArrayList<>(maximumRows);
        Set<String> hashes = new java.util.HashSet<>(maximumRows);
        for (int index = 1; index <= maximumRows; index++) {
            CsvRow row = new CsvRow(
                    index,
                    "synthetic-subject",
                    "Интерес",
                    "Синтетический сигнал " + index,
                    "Заголовок " + index,
                    "Текст " + index
            );
            String hash = contentHash(row);
            UUID rowId = rowId(index);
            rows.add(row);
            hashes.add(hash);
            corpus.add(new CorpusRow(rowId, index, USER, hash));
            memberships.add(new ContentMembership(
                    USER,
                    hash,
                    List.of(new SemanticRow(rowId, index))
            ));
        }
        SemanticDuplicateAnalysis analysis = mock(
                SemanticDuplicateAnalysis.class
        );
        ClusteringReceipt completed = new ClusteringReceipt(
                PROJECT_ID,
                RUN_ID,
                CONFIG,
                ClusteringStatus.COMPLETED,
                "push-semantic-clustering-v1",
                INPUT,
                maximumRows,
                maximumRows,
                maximumRows,
                maximumRows,
                maximumRows,
                (double) maximumRows,
                null,
                Map.of()
        );
        AtomicReference<SemanticDuplicateRequest> analyzed =
                new AtomicReference<>();

        when(repository.findReceipt(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.empty());
        when(repository.loadProfileDocument(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(document));
        when(repository.start(any())).thenReturn(Mono.empty());
        when(evaluations.loadAggregationContext(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(context(maximumRows)));
        when(evaluations.loadCorpusRows(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(corpus));
        when(repository.loadEmbeddedContentHashes(any()))
                .thenReturn(Mono.just(Set.copyOf(hashes)));
        when(repository.loadContentMemberships(any()))
                .thenReturn(Mono.just(memberships));
        when(parser.rows(any(), any())).thenReturn(Flux.fromIterable(rows));
        when(artifacts.streamSource(
                eq(PROJECT_ID),
                eq(RUN_ID),
                any()
        )).thenReturn(Flux.empty());
        when(analyzer.analyze(any())).thenAnswer(invocation -> {
            analyzed.set(invocation.getArgument(0));
            return Mono.just(analysis);
        });
        when(repository.complete(any(), eq(analysis)))
                .thenReturn(Mono.just(completed));
        when(repository.fail(
                any(), any(), any(), any(Integer.class),
                any(Integer.class), any()
        )).thenAnswer(invocation -> Mono.error(new AssertionError(
                "Unexpected clustering failure: " + invocation.getArgument(2)
        )));

        assertTimeout(Duration.ofSeconds(15), () ->
                StepVerifier.create(service.ensureCompleted(job()))
                        .assertNext(outcome -> assertThat(outcome.receipt())
                                .isSameAs(completed))
                        .verifyComplete()
        );

        assertThat(analyzed.get()).isNotNull();
        assertThat(analyzed.get().contents()).hasSize(maximumRows);
        verify(analyzer, times(1)).analyze(any());
        verify(embeddings, never()).embed(any(), anyList());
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
                InputSchemaSnapshot.v2(),
                expectedRows,
                1,
                CONFIG,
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
                .put("dimensions", 1_024)
                .put("embeddingBatchSize", embeddingBatchSize)
                .put("candidatePageSize", 2_048);
    }

    private static ContentMembership membership(
            String contentHash,
            SemanticRow... rows
    ) {
        return new ContentMembership(
            "a".repeat(64),
            contentHash,
            List.of(rows)
        );
    }

    private static SemanticDuplicateAnalysis oneNearDuplicateCluster(
            SemanticDuplicateRequest request
    ) {
        List<SemanticRow> rows = request.contents().stream()
                .flatMap(content -> content.rows().stream())
                .sorted(java.util.Comparator.comparingInt(
                        SemanticRow::rowNumber
                ))
                .toList();
        UUID clusterId = UUID.nameUUIDFromBytes(
                request.contents().getFirst().contentHash()
                        .getBytes(StandardCharsets.UTF_8)
        );
        List<String> contentHashes = request.contents().stream()
                .map(content -> content.contentHash())
                .toList();
        SemanticCluster cluster = new SemanticCluster(
                clusterId,
                rows.size(),
                contentHashes.size(),
                true,
                contentHashes,
                rows
        );
        List<RowClusterAssignment> assignments = rows.stream()
                .map(row -> new RowClusterAssignment(
                        row.rowId(),
                        row.rowNumber(),
                        clusterId,
                        rows.size(),
                        true
                ))
                .toList();
        return new SemanticDuplicateAnalysis(
                ANALYSIS_VERSION,
                request.profile().candidateIndexVersion(),
                request.profile().embeddingVersion(),
                request.profile().thresholdVersion(),
                EXACT_COSINE_VERSION,
                request.configFingerprint(),
                request.indexedInputFingerprint(),
                com.svedentsov.qa.pushquality.domain
                        .PushSemanticDuplicateContracts
                        .requestFingerprint(request),
                request.profile().cosineThreshold(),
                rows.size(),
                contentHashes.size(),
                1,
                1,
                rows.size(),
                rows.size(),
                1.0,
                List.of(cluster),
                assignments
        );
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
                row.pushTitle(),
                row.pushText(),
                row.insightTitle(),
                row.insightDescription()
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
