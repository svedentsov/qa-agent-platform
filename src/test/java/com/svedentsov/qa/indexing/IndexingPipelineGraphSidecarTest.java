package com.svedentsov.qa.indexing;

import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.knowledgegraph.domain.GraphStorageService;
import com.svedentsov.qa.cognitive.KnowledgeGraphExtractorAgent;
import com.svedentsov.qa.indexing.model.KnowledgeSourceVersion;
import com.svedentsov.qa.ingestion.TextSplitterService;
import com.svedentsov.qa.ingestion.cleaning.DataCleaningService;
import com.svedentsov.qa.optimization.VectorStoreRepository;
import com.svedentsov.qa.rag.fast.FastRagFactIndexService;
import com.svedentsov.qa.shared.caching.VectorCacheService;
import com.svedentsov.qa.shared.processing.PiiRedactionService;
import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import reactor.test.scheduler.VirtualTimeScheduler;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IndexingPipelineGraphSidecarTest {

    private static final String DOCUMENT_ID = "kb::graph-sidecar";
    private static final String CONTENT = "Canonical answer for graph extraction";
    private static final IndexingRequest REQUEST = new IndexingRequest(
            DOCUMENT_ID,
            "knowledge.md",
            CONTENT,
            Map.of("doc_type", "knowledge")
    );

    @Mock private VectorStore vectorStore;
    @Mock private TextSplitterService textSplitterService;
    @Mock private VectorCacheService vectorCacheService;
    @Mock private DataCleaningService dataCleaningService;
    @Mock private PiiRedactionService piiRedactionService;
    @Mock private VectorStoreRepository vectorStoreRepository;
    @Mock private KnowledgeGraphExtractorAgent knowledgeGraphExtractor;
    @Mock private GraphStorageService graphStorageService;
    @Mock private KnowledgeVersionRepository knowledgeVersionRepository;
    @Mock private FastRagFactIndexService fastRagFactIndexService;
    @Mock private BackgroundAuthorizationService backgroundAuthorizationService;

    private SimpleMeterRegistry meterRegistry;
    private OrchestrationBackgroundProcessSupervisor backgroundTaskSupervisor;
    private IndexingPipelineService service;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        backgroundTaskSupervisor = new OrchestrationBackgroundProcessSupervisor();
        service = new IndexingPipelineService(
                vectorStore,
                textSplitterService,
                vectorCacheService,
                dataCleaningService,
                piiRedactionService,
                vectorStoreRepository,
                knowledgeGraphExtractor,
                graphStorageService,
                knowledgeVersionRepository,
                fastRagFactIndexService,
                meterRegistry,
                backgroundTaskSupervisor,
                backgroundAuthorizationService
        );
        lenient().when(backgroundAuthorizationService.currentLease()).thenReturn(Mono.empty());
        ReflectionTestUtils.setField(service, "graphExpansionEnabled", true);
        ReflectionTestUtils.setField(service, "graphEnrichmentTimeout", Duration.ofSeconds(5));
    }

    @AfterEach
    void tearDown() {
        service.cancelIndexing(DOCUMENT_ID);
        meterRegistry.close();
    }

    @Test
    void hungGraphExtractorDoesNotDelayMandatoryIndexingCompletion() {
        AtomicInteger graphSubscriptions = new AtomicInteger();
        stubMandatoryPreparation(List.of(parent("p1")));
        when(fastRagFactIndexService.replaceFacts(any(), any(), any(), any())).thenReturn(Mono.empty());
        when(knowledgeGraphExtractor.execute(any())).thenReturn(
                Mono.<AgentResult>never().doOnSubscribe(ignored -> graphSubscriptions.incrementAndGet())
        );

        StepVerifier.create(service.process(REQUEST))
                .expectComplete()
                .verify(Duration.ofSeconds(1));

        await().atMost(Duration.ofSeconds(1))
                .untilAsserted(() -> assertThat(graphSubscriptions).hasValue(1));
        verify(vectorStore).add(any());
        verify(fastRagFactIndexService).replaceFacts(any(), any(), any(), any());
    }

    @Test
    void successfulGraphSidecarRecordsSuccessOutcome() {
        stubMandatoryPreparation(List.of(parent("p1")));
        when(fastRagFactIndexService.replaceFacts(any(), any(), any(), any())).thenReturn(Mono.empty());
        when(knowledgeGraphExtractor.execute(any())).thenReturn(Mono.just(emptyGraphResult()));

        StepVerifier.create(service.process(REQUEST))
                .expectComplete()
                .verify(Duration.ofSeconds(1));

        awaitGraphOutcome("success", 1.0);
        assertThat(graphOutcome("failed")).isZero();
        assertThat(graphOutcome("timeout")).isZero();
        assertThat(graphOutcome("cancelled")).isZero();
    }

    @Test
    void graphExtractorFailureIsIsolatedFromMandatoryIndexingCompletion() {
        RuntimeException graphFailure = new RuntimeException("invalid graph payload");
        stubMandatoryPreparation(List.of(parent("p1")));
        when(fastRagFactIndexService.replaceFacts(any(), any(), any(), any())).thenReturn(Mono.empty());
        when(knowledgeGraphExtractor.execute(any())).thenReturn(Mono.error(graphFailure));

        StepVerifier.create(service.process(REQUEST))
                .expectComplete()
                .verify(Duration.ofSeconds(1));

        await().atMost(Duration.ofSeconds(1))
                .untilAsserted(() -> verify(knowledgeGraphExtractor).execute(any()));
        awaitGraphOutcome("failed", 1.0);
        assertThat(graphOutcome("success")).isZero();
        assertThat(graphOutcome("timeout")).isZero();
        assertThat(graphOutcome("cancelled")).isZero();
        verify(graphStorageService, never()).createNode(any());
        verify(graphStorageService, never()).createRelationship(any(), any(), any());
    }

    @Test
    void graphStorageFailureIsIsolatedFromMandatoryIndexingCompletion() {
        RuntimeException graphStorageFailure = new RuntimeException("graph write unavailable");
        KnowledgeGraphExtractorAgent.KnowledgeGraph graph = new KnowledgeGraphExtractorAgent.KnowledgeGraph(
                List.of(new KnowledgeGraphExtractorAgent.GraphNode(
                        "service-1",
                        "Service",
                        Map.of("entityId", "service-1")
                )),
                List.of()
        );
        stubMandatoryPreparation(List.of(parent("p1")));
        when(fastRagFactIndexService.replaceFacts(any(), any(), any(), any())).thenReturn(Mono.empty());
        when(knowledgeGraphExtractor.execute(any())).thenReturn(Mono.just(
                AgentResult.success("knowledge-graph-extractor", Map.of("knowledgeGraph", graph))
        ));
        when(graphStorageService.createNode(any())).thenReturn(Mono.error(graphStorageFailure));

        StepVerifier.create(service.process(REQUEST))
                .expectComplete()
                .verify(Duration.ofSeconds(1));

        await().atMost(Duration.ofSeconds(1))
                .untilAsserted(() -> verify(graphStorageService).createNode(any()));
        awaitGraphOutcome("failed", 1.0);
        assertThat(graphOutcome("success")).isZero();
        assertThat(graphOutcome("timeout")).isZero();
        assertThat(graphOutcome("cancelled")).isZero();
        verify(graphStorageService, never()).createRelationship(any(), any(), any());
    }

    @Test
    void vectorStoreFailureRemainsFailClosedAndDoesNotStartGraphSidecar() {
        RuntimeException vectorFailure = new RuntimeException("vector store unavailable");
        stubMandatoryPreparation(List.of(parent("p1")));
        doThrow(vectorFailure).when(vectorStore).add(any());

        StepVerifier.create(service.process(REQUEST))
                .expectErrorSatisfies(error -> assertThat(error).isSameAs(vectorFailure))
                .verify(Duration.ofSeconds(1));

        verify(fastRagFactIndexService, never()).replaceFacts(any(), any(), any(), any());
        verify(knowledgeGraphExtractor, never()).execute(any());
    }

    @Test
    void fastRagFailureRemainsFailClosedAndDoesNotStartGraphSidecar() {
        RuntimeException fastRagFailure = new RuntimeException("fact index unavailable");
        stubMandatoryPreparation(List.of(parent("p1")));
        when(fastRagFactIndexService.replaceFacts(any(), any(), any(), any()))
                .thenReturn(Mono.error(fastRagFailure));

        StepVerifier.create(service.process(REQUEST))
                .expectErrorSatisfies(error -> assertThat(error).isSameAs(fastRagFailure))
                .verify(Duration.ofSeconds(1));

        verify(knowledgeGraphExtractor, never()).execute(any());
    }

    @Test
    void reindexAndExplicitCancellationDisposeDetachedGraphJobs() {
        AtomicInteger graphSubscriptions = new AtomicInteger();
        AtomicInteger graphCancellations = new AtomicInteger();
        stubMandatoryPreparation(List.of(parent("p1")));
        when(fastRagFactIndexService.replaceFacts(any(), any(), any(), any())).thenReturn(Mono.empty());
        when(knowledgeGraphExtractor.execute(any())).thenAnswer(ignored -> Mono.<AgentResult>never()
                .doOnSubscribe(subscription -> graphSubscriptions.incrementAndGet())
                .doOnCancel(graphCancellations::incrementAndGet));

        StepVerifier.create(service.process(REQUEST))
                .expectComplete()
                .verify(Duration.ofSeconds(1));
        await().atMost(Duration.ofSeconds(1))
                .untilAsserted(() -> assertThat(graphSubscriptions).hasValue(1));

        StepVerifier.create(service.process(REQUEST))
                .expectComplete()
                .verify(Duration.ofSeconds(1));
        await().atMost(Duration.ofSeconds(1)).untilAsserted(() -> {
            assertThat(graphCancellations).hasValue(1);
            assertThat(graphSubscriptions).hasValue(2);
            assertThat(graphOutcome("cancelled")).isEqualTo(1.0);
        });

        service.cancelIndexing(DOCUMENT_ID);

        await().atMost(Duration.ofSeconds(1))
                .untilAsserted(() -> {
                    assertThat(graphCancellations).hasValue(2);
                    assertThat(graphOutcome("cancelled")).isEqualTo(2.0);
                });
        assertThat(graphOutcome("success")).isZero();
        assertThat(graphOutcome("failed")).isZero();
        assertThat(graphOutcome("timeout")).isZero();
        verify(knowledgeGraphExtractor, times(2)).execute(any());
    }

    @Test
    void enrichmentBudgetAppliesToWholeParentSequence() {
        VirtualTimeScheduler scheduler = VirtualTimeScheduler.getOrSet();
        AtomicInteger secondParentSubscriptions = new AtomicInteger();
        AtomicInteger secondParentCancellations = new AtomicInteger();
        try {
            ReflectionTestUtils.setField(service, "graphEnrichmentTimeout", Duration.ofSeconds(10));
            stubMandatoryPreparation(List.of(parent("p1"), parent("p2")));
            when(fastRagFactIndexService.replaceFacts(any(), any(), any(), any())).thenReturn(Mono.empty());
            when(knowledgeGraphExtractor.execute(any()))
                    .thenReturn(Mono.delay(Duration.ofSeconds(6)).thenReturn(emptyGraphResult()))
                    .thenReturn(Mono.<AgentResult>never()
                            .doOnSubscribe(subscription -> secondParentSubscriptions.incrementAndGet())
                            .doOnCancel(secondParentCancellations::incrementAndGet));

            StepVerifier.create(service.process(REQUEST))
                    .expectComplete()
                    .verify(Duration.ofSeconds(1));

            scheduler.advanceTimeBy(Duration.ofSeconds(6));
            assertThat(secondParentSubscriptions).hasValue(1);
            scheduler.advanceTimeBy(Duration.ofSeconds(3));
            assertThat(secondParentCancellations).hasValue(0);
            scheduler.advanceTimeBy(Duration.ofSeconds(1));
            assertThat(secondParentCancellations).hasValue(1);
            assertThat(graphOutcome("timeout")).isEqualTo(1.0);
            assertThat(graphOutcome("success")).isZero();
            assertThat(graphOutcome("failed")).isZero();
            assertThat(graphOutcome("cancelled")).isZero();
        } finally {
            VirtualTimeScheduler.reset();
        }
    }

    @Test
    void nonPositiveEnrichmentTimeoutIsRejectedAtStartupValidation() {
        for (Duration invalidTimeout : List.of(Duration.ZERO, Duration.ofMillis(-1))) {
            ReflectionTestUtils.setField(service, "graphEnrichmentTimeout", invalidTimeout);

            assertThatThrownBy(service::validateGraphEnrichmentTimeout)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("app.expansion.graph.enrichment-timeout must be positive");
        }
    }

    private void stubMandatoryPreparation(List<Document> parents) {
        KnowledgeSourceVersion version = KnowledgeSourceVersion.builder()
                .id(73)
                .documentId(DOCUMENT_ID)
                .sourceName(REQUEST.sourceName())
                .sourceMetadata(REQUEST.metadata())
                .build();
        when(knowledgeVersionRepository.save(any())).thenReturn(Mono.just(version));
        when(vectorStoreRepository.deleteByDocumentIds(List.of(DOCUMENT_ID))).thenReturn(Mono.just(0L));
        when(piiRedactionService.redact(CONTENT)).thenReturn(CONTENT);
        when(dataCleaningService.cleanDocumentText(CONTENT)).thenReturn(CONTENT);
        when(textSplitterService.splitHierarchical(any(Document.class))).thenReturn(
                new TextSplitterService.SplitResult(parents, List.of(child()))
        );
    }

    private Document parent(String chunkId) {
        return new Document("Parent " + chunkId, Map.of("chunkId", chunkId));
    }

    private Document child() {
        return new Document("Child", Map.of("chunkId", "c1", "documentId", DOCUMENT_ID));
    }

    private AgentResult emptyGraphResult() {
        KnowledgeGraphExtractorAgent.KnowledgeGraph graph =
                new KnowledgeGraphExtractorAgent.KnowledgeGraph(List.of(), List.of());
        return AgentResult.success("knowledge-graph-extractor", Map.of("knowledgeGraph", graph));
    }

    private void awaitGraphOutcome(String outcome, double expectedCount) {
        await().atMost(Duration.ofSeconds(1))
                .untilAsserted(() -> assertThat(graphOutcome(outcome)).isEqualTo(expectedCount));
    }

    private double graphOutcome(String outcome) {
        var counter = meterRegistry.find("indexing.graph.enrichment")
                .tag("outcome", outcome)
                .counter();
        return counter == null ? 0.0 : counter.count();
    }
}
