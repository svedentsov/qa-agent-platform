package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticNeighbourPort
        .NeighbourCandidateStream;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .ContentReference;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .NeighbourCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .NeighbourCandidatePage;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .NeighbourSearchReceipt;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .RowClusterAssignment;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .SemanticCluster;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .SemanticDuplicateAnalysis;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .SemanticDuplicateRequest;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .SemanticRow;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain
        .PushSemanticDuplicateContracts.ANALYSIS_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushSemanticDuplicateContracts.EXACT_COSINE_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushSemanticDuplicateContracts.membersDigest;

/**
 * Incremental reducer from bounded ANN candidate pages to stable clusters.
 *
 * <p>Embeddings and ANN result materialization remain behind the neighbour
 * port. The reducer keeps only content/row references, union-find state and
 * the final result. Candidate similarity must be exact-scored by the adapter
 * after approximate retrieval and is bound by immutable search provenance.</p>
 */
public final class PushSemanticDuplicateAnalyzer {

    private final PushSemanticNeighbourPort neighbours;

    public PushSemanticDuplicateAnalyzer(
            PushSemanticNeighbourPort neighbours
    ) {
        this.neighbours = Objects.requireNonNull(neighbours, "neighbours");
    }

    public Mono<SemanticDuplicateAnalysis> analyze(
            SemanticDuplicateRequest request
    ) {
        Objects.requireNonNull(request, "request");
        return Mono.defer(() -> {
            Mono<NeighbourCandidateStream> search = Objects.requireNonNull(
                    neighbours.findCandidates(request),
                    "semantic neighbour candidate publisher"
            );
            return search
                    .switchIfEmpty(Mono.error(new IllegalArgumentException(
                            "semantic neighbour search returned no receipt"
                    )))
                    .flatMap(stream -> reduce(request, stream));
        });
    }

    private Mono<SemanticDuplicateAnalysis> reduce(
            SemanticDuplicateRequest request,
            NeighbourCandidateStream stream
    ) {
        validateReceipt(request, stream.receipt());
        Reduction reduction = new Reduction(request, stream.receipt());
        return stream.pages()
                .index()
                .concatMap(indexedPage -> Mono.fromRunnable(() -> {
                    NeighbourCandidatePage page = indexedPage.getT2();
                    if (page.sequence() != indexedPage.getT1()) {
                        throw new IllegalArgumentException(
                                "semantic neighbour page sequence mismatch"
                        );
                    }
                    reduction.accept(page);
                }), 1)
                .then(Mono.fromSupplier(reduction::finish));
    }

    private static void validateReceipt(
            SemanticDuplicateRequest request,
            NeighbourSearchReceipt receipt
    ) {
        if (!request.profile().candidateIndexVersion().equals(
                receipt.candidateIndexVersion()
        ) || !request.profile().embeddingVersion().equals(
                receipt.embeddingVersion()
        ) || !EXACT_COSINE_VERSION.equals(
                receipt.similarityVerificationVersion()
        ) || !request.neighbourRequestFingerprint().equals(
                receipt.requestFingerprint()
        ) || !request.indexedInputFingerprint().equals(
                receipt.indexedInputFingerprint()
        ) || receipt.indexedContentCount() != request.contents().size()) {
            throw new IllegalArgumentException(
                    "semantic neighbour search provenance mismatch"
            );
        }
    }

    private static SemanticCluster cluster(
            SemanticDuplicateRequest request,
            List<ContentReference> group
    ) {
        List<String> hashes = group.stream()
                .map(ContentReference::contentHash)
                .sorted()
                .toList();
        List<SemanticRow> rows = group.stream()
                .flatMap(content -> content.rows().stream())
                .sorted(Comparator.comparingInt(SemanticRow::rowNumber))
                .toList();
        String membersFingerprint = membersDigest(hashes);
        UUID clusterId = PushStableIds.forFact(
                request.runId(),
                "semantic-cluster:" + request.configFingerprint(),
                membersFingerprint
        );
        return new SemanticCluster(
                clusterId,
                rows.size(),
                hashes.size(),
                hashes.size() > 1,
                hashes,
                rows
        );
    }

    private static int firstRow(SemanticCluster cluster) {
        return cluster.rows().get(0).rowNumber();
    }

    private static double effectiveVariantCount(
            List<SemanticCluster> clusters,
            int totalRows
    ) {
        double entropy = 0;
        for (SemanticCluster cluster : clusters) {
            double share = cluster.clusterSize() / (double) totalRows;
            entropy -= share * Math.log(share);
        }
        return Math.exp(entropy);
    }

    private static final class Reduction {

        private final SemanticDuplicateRequest request;
        private final NeighbourSearchReceipt receipt;
        private final Map<String, Integer> indexByHash;
        private final int[] outgoingCandidateCounts;
        private final DisjointSet sets;
        private final long maximumCandidates;
        private long candidateCount;

        private Reduction(
                SemanticDuplicateRequest request,
                NeighbourSearchReceipt receipt
        ) {
            this.request = request;
            this.receipt = receipt;
            List<ContentReference> contents = request.contents();
            indexByHash = new HashMap<>();
            for (int index = 0; index < contents.size(); index++) {
                indexByHash.put(contents.get(index).contentHash(), index);
            }
            outgoingCandidateCounts = new int[contents.size()];
            sets = new DisjointSet(contents.size());
            maximumCandidates = Math.multiplyExact(
                    (long) contents.size(),
                    request.profile().maxCandidatesPerContent()
            );
        }

        private void accept(NeighbourCandidatePage page) {
            if (page.candidates().size()
                    > request.candidatePageSize()) {
                throw new IllegalArgumentException(
                        "semantic neighbour candidate page budget exceeded"
                );
            }
            for (NeighbourCandidate candidate : page.candidates()) {
                accept(candidate);
            }
        }

        private void accept(NeighbourCandidate candidate) {
            candidateCount++;
            if (candidateCount > maximumCandidates) {
                throw new IllegalArgumentException(
                        "semantic neighbour candidate budget exceeded"
                );
            }
            Integer sourceIndex = indexByHash.get(
                    candidate.sourceContentHash()
            );
            Integer neighbourIndex = indexByHash.get(
                    candidate.neighbourContentHash()
            );
            if (sourceIndex == null || neighbourIndex == null) {
                throw new IllegalArgumentException(
                        "semantic neighbour references unknown content"
                );
            }
            int outgoing = ++outgoingCandidateCounts[sourceIndex];
            if (outgoing
                    > request.profile().maxCandidatesPerContent()) {
                throw new IllegalArgumentException(
                        "semantic neighbour candidate budget exceeded"
                );
            }
            if (candidate.cosineSimilarity()
                    >= request.profile().cosineThreshold()) {
                sets.union(sourceIndex, neighbourIndex);
            }
        }

        private SemanticDuplicateAnalysis finish() {
            List<ContentReference> contents = request.contents();
            Map<Integer, List<ContentReference>> grouped =
                    new LinkedHashMap<>();
            for (int index = 0; index < contents.size(); index++) {
                grouped.computeIfAbsent(
                        sets.find(index),
                        ignored -> new ArrayList<>()
                ).add(contents.get(index));
            }
            List<SemanticCluster> clusters = grouped.values().stream()
                    .map(group -> cluster(request, group))
                    .sorted(Comparator
                            .comparingInt(
                                    PushSemanticDuplicateAnalyzer::firstRow
                            )
                            .thenComparing(SemanticCluster::clusterId))
                    .toList();
            List<RowClusterAssignment> assignments = clusters.stream()
                    .flatMap(cluster -> cluster.rows().stream()
                            .map(row -> new RowClusterAssignment(
                                    row.rowId(),
                                    row.rowNumber(),
                                    cluster.clusterId(),
                                    cluster.clusterSize(),
                                    cluster.semanticNearDuplicate()
                            )))
                    .sorted(Comparator.comparingInt(
                            RowClusterAssignment::rowNumber
                    ))
                    .toList();
            int totalRows = assignments.size();
            int nearDuplicateRows = clusters.stream()
                    .filter(SemanticCluster::semanticNearDuplicate)
                    .mapToInt(SemanticCluster::clusterSize)
                    .sum();
            int topClusterSize = clusters.stream()
                    .mapToInt(SemanticCluster::clusterSize)
                    .max()
                    .orElseThrow();
            return new SemanticDuplicateAnalysis(
                    ANALYSIS_VERSION,
                    receipt.candidateIndexVersion(),
                    receipt.embeddingVersion(),
                    request.profile().thresholdVersion(),
                    receipt.similarityVerificationVersion(),
                    request.configFingerprint(),
                    receipt.indexedInputFingerprint(),
                    receipt.requestFingerprint(),
                    request.profile().cosineThreshold(),
                    totalRows,
                    contents.size(),
                    clusters.size(),
                    Math.toIntExact(clusters.stream()
                            .filter(SemanticCluster::semanticNearDuplicate)
                            .count()),
                    nearDuplicateRows,
                    topClusterSize,
                    effectiveVariantCount(clusters, totalRows),
                    clusters,
                    assignments
            );
        }
    }

    private static final class DisjointSet {

        private final int[] parent;
        private final byte[] rank;

        private DisjointSet(int size) {
            parent = new int[size];
            rank = new byte[size];
            for (int index = 0; index < size; index++) {
                parent[index] = index;
            }
        }

        private int find(int value) {
            int root = value;
            while (parent[root] != root) {
                root = parent[root];
            }
            while (parent[value] != value) {
                int next = parent[value];
                parent[value] = root;
                value = next;
            }
            return root;
        }

        private void union(int left, int right) {
            int leftRoot = find(left);
            int rightRoot = find(right);
            if (leftRoot == rightRoot) {
                return;
            }
            if (rank[leftRoot] < rank[rightRoot]) {
                parent[leftRoot] = rightRoot;
            } else if (rank[leftRoot] > rank[rightRoot]) {
                parent[rightRoot] = leftRoot;
            } else {
                parent[rightRoot] = leftRoot;
                rank[leftRoot]++;
            }
        }
    }
}
