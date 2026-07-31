package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.pushquality.application.PushSemanticNeighbourPort
        .NeighbourCandidateStream;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .ClusteringProfile;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .ContentReference;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .NeighbourCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .NeighbourCandidatePage;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .NeighbourSearchReceipt;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .SemanticDuplicateAnalysis;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .SemanticDuplicateRequest;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .SemanticRow;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static com.svedentsov.qa.pushquality.domain
        .PushSemanticDuplicateContracts.EXACT_COSINE_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticDuplicateAnalyzerTest {

    private static final UUID PROJECT_ID =
            UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID RUN_ID =
            UUID.fromString("20000000-0000-0000-0000-000000000001");
    private static final String CONFIG = "a".repeat(64);
    private static final String INDEXED_INPUT = "b".repeat(64);
    private static final String HASH_A = "1".repeat(64);
    private static final String HASH_B = "2".repeat(64);
    private static final String HASH_C = "3".repeat(64);
    private static final String HASH_D = "4".repeat(64);

    @Test
    void reducesBoundedPagesAndBuildsStableExpandedClusters() {
        SemanticDuplicateRequest request = request();
        PushSemanticDuplicateAnalyzer analyzer = analyzer(
                request,
                List.of(List.of(candidate(HASH_A, HASH_B, 0.99)))
        );

        SemanticDuplicateAnalysis result =
                analyzer.analyze(request).block();

        assertThat(result).isNotNull();
        assertThat(result.analysisVersion())
                .isEqualTo("semantic-cluster-union-v1");
        assertThat(result.similarityVerificationVersion())
                .isEqualTo(EXACT_COSINE_VERSION);
        assertThat(result.indexedInputFingerprint())
                .isEqualTo(INDEXED_INPUT);
        assertThat(result.neighbourRequestFingerprint())
                .isEqualTo(request.neighbourRequestFingerprint());
        assertThat(result.totalRows()).isEqualTo(4);
        assertThat(result.uniqueContentCount()).isEqualTo(3);
        assertThat(result.clusterCount()).isEqualTo(2);
        assertThat(result.semanticClusterCount()).isEqualTo(1);
        assertThat(result.nearDuplicateRowCount()).isEqualTo(3);
        assertThat(result.topClusterSize()).isEqualTo(3);
        assertThat(result.effectiveVariantCount())
                .isCloseTo(1.754765, within(0.000001));
        assertThat(result.clusters().get(0).contentHashes())
                .containsExactly(HASH_A, HASH_B);
        assertThat(result.clusters().get(0).clusterSize()).isEqualTo(3);
        assertThat(result.rowAssignments())
                .extracting(assignment -> assignment.rowNumber())
                .containsExactly(1, 2, 3, 4);
        assertThat(result.rowAssignments().subList(0, 3))
                .allSatisfy(assignment -> assertThat(
                        assignment.semanticNearDuplicate()
                ).isTrue());
        assertThat(result.rowAssignments().get(3).semanticNearDuplicate())
                .isFalse();
    }

    @Test
    void isOrderIndependentAndJoinsTransitiveChains() {
        SemanticDuplicateRequest ordered = request();
        List<ContentReference> reversedContents =
                new ArrayList<>(ordered.contents());
        Collections.reverse(reversedContents);
        SemanticDuplicateRequest reversed = new SemanticDuplicateRequest(
                PROJECT_ID,
                RUN_ID,
                CONFIG,
                INDEXED_INPUT,
                profile(8),
                4_096,
                reversedContents
        );
        List<List<NeighbourCandidate>> forwardPages = List.of(
                List.of(candidate(HASH_A, HASH_B, 0.99)),
                List.of(candidate(HASH_B, HASH_C, 0.98))
        );
        List<List<NeighbourCandidate>> reversePages = List.of(
                List.of(
                        candidate(HASH_B, HASH_C, 0.98),
                        candidate(HASH_A, HASH_B, 0.99)
                )
        );

        SemanticDuplicateAnalysis first =
                analyzer(ordered, forwardPages).analyze(ordered).block();
        SemanticDuplicateAnalysis second =
                analyzer(reversed, reversePages).analyze(reversed).block();

        assertThat(first).isNotNull();
        assertThat(second).isEqualTo(first);
        assertThat(first.clusterCount()).isEqualTo(1);
        assertThat(first.clusters().get(0).contentHashes())
                .containsExactly(HASH_A, HASH_B, HASH_C);
        assertThat(first.clusters().get(0).clusterSize()).isEqualTo(4);
    }

    @Test
    void permitsHubWithHighIncomingDegree() {
        SemanticDuplicateRequest request = new SemanticDuplicateRequest(
                PROJECT_ID,
                RUN_ID,
                CONFIG,
                INDEXED_INPUT,
                profile(1),
                4_096,
                List.of(
                        content(HASH_A, row(1)),
                        content(HASH_B, row(2)),
                        content(HASH_C, row(3)),
                        content(HASH_D, row(4))
                )
        );
        List<NeighbourCandidate> hubCandidates = List.of(
                candidate(HASH_B, HASH_A, 0.99),
                candidate(HASH_C, HASH_A, 0.98),
                candidate(HASH_D, HASH_A, 0.97)
        );

        SemanticDuplicateAnalysis result = analyzer(
                request,
                List.of(hubCandidates)
        ).analyze(request).block();

        assertThat(result).isNotNull();
        assertThat(result.clusterCount()).isEqualTo(1);
        assertThat(result.nearDuplicateRowCount()).isEqualTo(4);
    }

    @Test
    void enforcesOutgoingAndGlobalCandidateBudgetsIncrementally() {
        SemanticDuplicateRequest request = new SemanticDuplicateRequest(
                PROJECT_ID,
                RUN_ID,
                CONFIG,
                INDEXED_INPUT,
                profile(1),
                4_096,
                List.of(
                        content(HASH_A, row(1)),
                        content(HASH_B, row(2)),
                        content(HASH_C, row(3))
                )
        );
        PushSemanticDuplicateAnalyzer analyzer = analyzer(
                request,
                List.of(
                        List.of(candidate(HASH_A, HASH_B, 0.99)),
                        List.of(candidate(HASH_A, HASH_C, 0.98))
                )
        );

        assertThatThrownBy(() -> analyzer.analyze(request).block())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("budget exceeded");
    }

    @Test
    void consumesCandidatePagesOneAtATime() {
        SemanticDuplicateRequest request = request();
        AtomicInteger subscribedPages = new AtomicInteger();
        AtomicLong maximumPageRequest = new AtomicLong();
        Flux<NeighbourCandidatePage> pages = Flux.range(0, 3)
                .concatMap(sequence -> Mono.defer(() -> {
                    subscribedPages.incrementAndGet();
                    return Mono.just(new NeighbourCandidatePage(
                            sequence,
                            List.of(candidate(
                                    HASH_A,
                                    HASH_B,
                                    0.40 + sequence * 0.01
                            ))
                    ));
                }), 1)
                .doOnRequest(requested -> maximumPageRequest.accumulateAndGet(
                        requested,
                        Math::max
                ));
        PushSemanticDuplicateAnalyzer analyzer =
                new PushSemanticDuplicateAnalyzer(ignored -> Mono.just(
                        new NeighbourCandidateStream(
                                receipt(request),
                                pages
                        )
                ));

        StepVerifier.create(analyzer.analyze(request))
                .assertNext(result -> {
                    assertThat(result.clusterCount()).isEqualTo(3);
                    assertThat(subscribedPages).hasValue(3);
                    assertThat(maximumPageRequest).hasValue(1);
                })
                .verifyComplete();
    }

    @Test
    void rejectsUnknownContentOrOutOfOrderPages() {
        SemanticDuplicateRequest request = request();
        String unknown = "9".repeat(64);
        assertThatThrownBy(() -> analyzer(
                request,
                List.of(List.of(candidate(HASH_A, unknown, 0.99)))
        ).analyze(request).block())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unknown content");

        PushSemanticDuplicateAnalyzer outOfOrder =
                new PushSemanticDuplicateAnalyzer(ignored -> Mono.just(
                        new NeighbourCandidateStream(
                                receipt(request),
                                Flux.just(new NeighbourCandidatePage(
                                        1,
                                        List.of(candidate(
                                                HASH_A,
                                                HASH_B,
                                                0.99
                                        ))
                                ))
                        )
                ));
        assertThatThrownBy(() -> outOfOrder.analyze(request).block())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("page sequence mismatch");
    }

    @Test
    void rejectsSearchFromAnotherInputVersionOrVectorSnapshot() {
        SemanticDuplicateRequest request = request();
        assertProvenanceRejected(request, new NeighbourSearchReceipt(
                "ann-test-v1",
                "embedding-test-v1",
                EXACT_COSINE_VERSION,
                "f".repeat(64),
                INDEXED_INPUT,
                request.contents().size()
        ));
        assertProvenanceRejected(request, new NeighbourSearchReceipt(
                "ann-test-v1",
                "embedding-test-v1",
                EXACT_COSINE_VERSION,
                request.neighbourRequestFingerprint(),
                "e".repeat(64),
                request.contents().size()
        ));
        assertProvenanceRejected(request, new NeighbourSearchReceipt(
                "ann-test-v1",
                "embedding-test-v1",
                "approximate-score-v1",
                request.neighbourRequestFingerprint(),
                INDEXED_INPUT,
                request.contents().size()
        ));
        assertProvenanceRejected(request, new NeighbourSearchReceipt(
                "ann-test-v1",
                "embedding-test-v1",
                EXACT_COSINE_VERSION,
                request.neighbourRequestFingerprint(),
                INDEXED_INPUT,
                request.contents().size() - 1
        ));
    }

    @Test
    void supportsAnEmptyCandidateStreamWithoutAPlaceholderPage() {
        SemanticDuplicateRequest request = request();
        PushSemanticDuplicateAnalyzer analyzer =
                new PushSemanticDuplicateAnalyzer(ignored -> Mono.just(
                        new NeighbourCandidateStream(
                                receipt(request),
                                Flux.empty()
                        )
                ));

        SemanticDuplicateAnalysis result =
                analyzer.analyze(request).block();

        assertThat(result).isNotNull();
        assertThat(result.clusterCount()).isEqualTo(3);
        assertThat(result.semanticClusterCount()).isZero();
        assertThat(result.nearDuplicateRowCount()).isZero();
    }

    @Test
    void inputIsReferenceOnlyAndAnalyzerIsNotAPlatformAgent() {
        assertThat(ContentReference.class.getRecordComponents())
                .extracting(component -> component.getName())
                .containsExactly("contentHash", "rows")
                .doesNotContain("embedding", "title", "description", "userId");
        assertThat(SemanticDuplicateRequest.class.getRecordComponents())
                .extracting(component -> component.getName())
                .doesNotContain(
                        "embedding",
                        "title",
                        "description",
                        "userId",
                        "finding",
                        "score",
                        "verdict"
                );
        assertThat(QaAgent.class.isAssignableFrom(
                PushSemanticDuplicateAnalyzer.class
        )).isFalse();
        assertThat(PushSemanticDuplicateAnalyzer.class.isAnnotationPresent(
                AgentMetadata.class
        )).isFalse();
    }

    @Test
    void candidatePageHasAHardSizeBound() {
        List<NeighbourCandidate> candidates = Collections.nCopies(
                4_097,
                candidate(HASH_A, HASH_B, 0.99)
        );

        assertThatThrownBy(() -> new NeighbourCandidatePage(
                0,
                candidates
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("page size");
    }

    @Test
    void rejectsPageAbovePinnedRequestBudget() {
        SemanticDuplicateRequest request =
                new SemanticDuplicateRequest(
                        PROJECT_ID,
                        RUN_ID,
                        CONFIG,
                        INDEXED_INPUT,
                        profile(1),
                        2,
                        List.of(
                                content(HASH_A, row(1)),
                                content(HASH_B, row(2)),
                                content(HASH_C, row(3)),
                                content(HASH_D, row(4))
                        )
                );
        PushSemanticDuplicateAnalyzer analyzer = analyzer(
                request,
                List.of(List.of(
                        candidate(HASH_B, HASH_A, 0.99),
                        candidate(HASH_C, HASH_A, 0.98),
                        candidate(HASH_D, HASH_A, 0.97)
                ))
        );

        assertThatThrownBy(() -> analyzer.analyze(request).block())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("page budget exceeded");
    }

    @Test
    void candidatePageSizeIsPartOfNeighbourRequestFingerprint() {
        SemanticDuplicateRequest baseline = request();
        SemanticDuplicateRequest smallerPage =
                new SemanticDuplicateRequest(
                        PROJECT_ID,
                        RUN_ID,
                        CONFIG,
                        INDEXED_INPUT,
                        profile(8),
                        2_048,
                        baseline.contents()
                );

        assertThat(smallerPage.neighbourRequestFingerprint())
                .isNotEqualTo(baseline.neighbourRequestFingerprint());
    }

    private static void assertProvenanceRejected(
            SemanticDuplicateRequest request,
            NeighbourSearchReceipt receipt
    ) {
        PushSemanticDuplicateAnalyzer analyzer =
                new PushSemanticDuplicateAnalyzer(ignored -> Mono.just(
                        new NeighbourCandidateStream(
                                receipt,
                                Flux.empty()
                        )
                ));
        assertThatThrownBy(() -> analyzer.analyze(request).block())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("provenance mismatch");
    }

    private static PushSemanticDuplicateAnalyzer analyzer(
            SemanticDuplicateRequest request,
            List<List<NeighbourCandidate>> pages
    ) {
        Flux<NeighbourCandidatePage> pageFlux = Flux.fromIterable(pages)
                .index()
                .map(indexed -> new NeighbourCandidatePage(
                        indexed.getT1(),
                        indexed.getT2()
                ));
        return new PushSemanticDuplicateAnalyzer(ignored -> Mono.just(
                new NeighbourCandidateStream(
                        receipt(request),
                        pageFlux
                )
        ));
    }

    private static NeighbourSearchReceipt receipt(
            SemanticDuplicateRequest request
    ) {
        return new NeighbourSearchReceipt(
                request.profile().candidateIndexVersion(),
                request.profile().embeddingVersion(),
                EXACT_COSINE_VERSION,
                request.neighbourRequestFingerprint(),
                request.indexedInputFingerprint(),
                request.contents().size()
        );
    }

    private static SemanticDuplicateRequest request() {
        return new SemanticDuplicateRequest(
                PROJECT_ID,
                RUN_ID,
                CONFIG,
                INDEXED_INPUT,
                profile(8),
                4_096,
                List.of(
                        content(HASH_A, row(1), row(2)),
                        content(HASH_B, row(3)),
                        content(HASH_C, row(4))
                )
        );
    }

    private static ClusteringProfile profile(int maxCandidates) {
        return new ClusteringProfile(
                "semantic-cluster-union-v1",
                "ann-test-v1",
                "embedding-test-v1",
                "threshold-test-v1",
                0.95,
                maxCandidates
        );
    }

    private static ContentReference content(
            String hash,
            SemanticRow... rows
    ) {
        return new ContentReference(hash, List.of(rows));
    }

    private static NeighbourCandidate candidate(
            String source,
            String neighbour,
            double similarity
    ) {
        return new NeighbourCandidate(source, neighbour, similarity);
    }

    private static SemanticRow row(int rowNumber) {
        return new SemanticRow(
                UUID.fromString(
                        "30000000-0000-0000-0000-"
                                + "%012d".formatted(rowNumber)
                ),
                rowNumber
        );
    }

    private static org.assertj.core.data.Offset<Double> within(
            double value
    ) {
        return org.assertj.core.data.Offset.offset(value);
    }
}
