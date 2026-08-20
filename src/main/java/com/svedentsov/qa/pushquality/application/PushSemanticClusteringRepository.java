package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts.ClusteringReceipt;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts.ClusteringStart;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts.ContentMembership;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts.EmbeddedContent;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts.ProfileDocument;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts.SemanticDuplicateAnalysis;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public interface PushSemanticClusteringRepository {

    Mono<ProfileDocument> loadProfileDocument(
        UUID projectId,
        UUID runId
    );

    Mono<ClusteringReceipt> findReceipt(UUID projectId, UUID runId);

    Mono<Void> start(ClusteringStart start);

    Mono<ClusteringReceipt> recordNotConfigured(
        ProfileDocument document
    );

    Mono<ClusteringReceipt> recordNotApplicable(
        ClusteringStart start,
        String reasonCode
    );

    Mono<Set<String>> loadEmbeddedContentHashes(ClusteringStart start);

    Mono<Void> persistEmbeddings(
        ClusteringStart start,
        List<EmbeddedContent> embeddings
    );

    Mono<List<ContentMembership>> loadContentMemberships(
        ClusteringStart start
    );

    Mono<ClusteringReceipt> complete(
        ClusteringStart start,
        SemanticDuplicateAnalysis analysis
    );

    Mono<ClusteringReceipt> fail(
        ProfileDocument document,
        ClusteringStart start,
        String failureCode,
        int eligibleRows,
        int embeddedRows,
        Map<String, Long> reasonCounts
    );
}
