package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushSemanticNeighbourPort;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .NeighbourCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .NeighbourCandidatePage;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .NeighbourSearchReceipt;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .SemanticDuplicateRequest;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;

import static com.svedentsov.qa.pushquality.domain
        .PushSemanticDuplicateContracts.EXACT_COSINE_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushSemanticDuplicateContracts.MAX_CANDIDATE_PAGE_SIZE;

/**
 * Project/run/config-scoped pgvector HNSW candidate adapter.
 *
 * <p>The inner ordered query selects approximate nearest neighbours. The
 * outer expression recomputes the exact cosine distance for every selected
 * candidate before it crosses the application boundary.</p>
 */
@Component
public final class PostgresPushSemanticNeighbourAdapter
        implements PushSemanticNeighbourPort {

    private final DatabaseClient database;

    public PostgresPushSemanticNeighbourAdapter(DatabaseClient database) {
        this.database = database;
    }

    @Override
    public Mono<NeighbourCandidateStream> findCandidates(
            SemanticDuplicateRequest request
    ) {
        return verifyIndexedSnapshot(request)
                .map(indexedCount -> new NeighbourCandidateStream(
                        new NeighbourSearchReceipt(
                                request.profile().candidateIndexVersion(),
                                request.profile().embeddingVersion(),
                                EXACT_COSINE_VERSION,
                                request.neighbourRequestFingerprint(),
                                request.indexedInputFingerprint(),
                                indexedCount
                        ),
                        candidatePages(request)
                ));
    }

    private Mono<Integer> verifyIndexedSnapshot(
            SemanticDuplicateRequest request
    ) {
        return database.sql("""
                        SELECT count(embedding.content_hash) AS indexed_count,
                               bool_and(
                                   embedding.embedding_version =
                                       receipt.embedding_version
                                   AND embedding.embedding_model_digest =
                                       receipt.embedding_model_digest
                                   AND embedding.normalization_version =
                                       receipt.normalization_version
                                   AND embedding.dimensions = 1024
                               ) AS versions_match,
                               EXISTS (
                                   SELECT 1
                                     FROM pg_type
                                    WHERE typname = 'vector'
                               ) AS vector_available
                          FROM push_semantic_clustering_runs receipt
                          LEFT JOIN push_semantic_content_embeddings
                               embedding
                            ON embedding.project_id = receipt.project_id
                           AND embedding.run_id = receipt.run_id
                           AND embedding.config_fingerprint =
                               receipt.config_fingerprint
                         WHERE receipt.project_id = :projectId
                           AND receipt.run_id = :runId
                           AND receipt.config_fingerprint =
                               :configFingerprint
                           AND receipt.status = 'RUNNING'
                           AND receipt.candidate_index_version =
                               :candidateIndexVersion
                           AND receipt.embedding_version =
                               :embeddingVersion
                           AND receipt.input_fingerprint =
                               :indexedInputFingerprint
                         GROUP BY receipt.run_id
                        """)
                .bind("projectId", request.projectId())
                .bind("runId", request.runId())
                .bind("configFingerprint", request.configFingerprint())
                .bind(
                        "candidateIndexVersion",
                        request.profile().candidateIndexVersion()
                )
                .bind(
                        "embeddingVersion",
                        request.profile().embeddingVersion()
                )
                .bind(
                        "indexedInputFingerprint",
                        request.indexedInputFingerprint()
                )
                .map((row, metadata) -> new IndexedSnapshot(
                        number(row.get("indexed_count")),
                        Boolean.TRUE.equals(
                                row.get("versions_match", Boolean.class)
                        ),
                        Boolean.TRUE.equals(
                                row.get("vector_available", Boolean.class)
                        )
                ))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "SEMANTIC_CLUSTERING_INDEX_NOT_READY"
                )))
                .flatMap(snapshot -> snapshot.vectorAvailable()
                        && snapshot.versionsMatch()
                        && snapshot.indexedCount()
                        == request.contents().size()
                        ? Mono.just(snapshot.indexedCount())
                        : Mono.error(new IllegalStateException(
                                "SEMANTIC_CLUSTERING_INDEX_PROVENANCE_MISMATCH"
                        )));
    }

    private Flux<NeighbourCandidatePage> candidatePages(
            SemanticDuplicateRequest request
    ) {
        int sourcePageSize = Math.max(
                1,
                request.candidatePageSize()
                        / request.profile().maxCandidatesPerContent()
        );
        return Mono.defer(() -> loadPage(
                        request,
                        "",
                        sourcePageSize,
                        0
                ))
                .expand(state -> state.moreSources()
                        ? loadPage(
                                request,
                                state.lastSourceHash(),
                                sourcePageSize,
                                state.nextSequence()
                        )
                        : Mono.empty())
                .filter(state -> state.page() != null)
                .map(PageState::page);
    }

    private Mono<PageState> loadPage(
            SemanticDuplicateRequest request,
            String afterSourceHash,
            int sourcePageSize,
            long sequence
    ) {
        return loadSourceHashes(
                request,
                afterSourceHash,
                sourcePageSize
        ).flatMap(sourceHashes -> {
            if (sourceHashes.isEmpty()) {
                return Mono.just(PageState.terminal(
                        afterSourceHash,
                        sequence
                ));
            }
            String lastSourceHash = sourceHashes.get(
                    sourceHashes.size() - 1
            );
            boolean moreSources = sourceHashes.size() == sourcePageSize;
            return loadCandidates(
                    request,
                    afterSourceHash,
                    sourcePageSize
            ).map(candidates -> candidates.isEmpty()
                    ? new PageState(
                            null,
                            lastSourceHash,
                            moreSources,
                            sequence
                    )
                    : new PageState(
                            new NeighbourCandidatePage(
                                    sequence,
                                    candidates
                            ),
                            lastSourceHash,
                            moreSources,
                            sequence + 1
                    ));
        });
    }

    private Mono<List<String>> loadSourceHashes(
            SemanticDuplicateRequest request,
            String afterSourceHash,
            int sourcePageSize
    ) {
        return database.sql("""
                        SELECT content_hash
                          FROM push_semantic_content_embeddings
                         WHERE project_id = :projectId
                           AND run_id = :runId
                           AND config_fingerprint = :configFingerprint
                           AND content_hash > :afterSourceHash
                         ORDER BY content_hash
                         LIMIT :sourcePageSize
                        """)
                .bind("projectId", request.projectId())
                .bind("runId", request.runId())
                .bind("configFingerprint", request.configFingerprint())
                .bind("afterSourceHash", afterSourceHash)
                .bind("sourcePageSize", sourcePageSize)
                .map((row, metadata) ->
                        row.get("content_hash", String.class))
                .all()
                .collectList();
    }

    private Mono<List<NeighbourCandidate>> loadCandidates(
            SemanticDuplicateRequest request,
            String afterSourceHash,
            int sourcePageSize
    ) {
        return database.sql("""
                        WITH source_page AS MATERIALIZED (
                            SELECT content_hash, embedding
                              FROM push_semantic_content_embeddings
                             WHERE project_id = :projectId
                               AND run_id = :runId
                               AND config_fingerprint =
                                   :configFingerprint
                               AND content_hash > :afterSourceHash
                             ORDER BY content_hash
                             LIMIT :sourcePageSize
                        )
                        SELECT source.content_hash AS source_hash,
                               nearest.content_hash AS neighbour_hash,
                               1.0 - (
                                   source.embedding
                                       <=> nearest.embedding
                               ) AS exact_cosine
                          FROM source_page source
                          CROSS JOIN LATERAL (
                              SELECT candidate.content_hash,
                                     candidate.embedding
                                FROM push_semantic_content_embeddings
                                     candidate
                               WHERE candidate.project_id =
                                         :projectId
                                 AND candidate.run_id = :runId
                                 AND candidate.config_fingerprint =
                                     :configFingerprint
                                 AND candidate.content_hash
                                     <> source.content_hash
                               ORDER BY candidate.embedding
                                   <=> source.embedding
                               LIMIT :maxCandidates
                          ) nearest
                         ORDER BY source.content_hash,
                                  exact_cosine DESC,
                                  nearest.content_hash
                        """)
                .bind("projectId", request.projectId())
                .bind("runId", request.runId())
                .bind("configFingerprint", request.configFingerprint())
                .bind("afterSourceHash", afterSourceHash)
                .bind("sourcePageSize", sourcePageSize)
                .bind(
                        "maxCandidates",
                        request.profile().maxCandidatesPerContent()
                )
                .map((row, metadata) -> new NeighbourCandidate(
                        row.get("source_hash", String.class),
                        row.get("neighbour_hash", String.class),
                        doubleNumber(row.get("exact_cosine"))
                ))
                .all()
                .collectList()
                .flatMap(candidates ->
                        candidates.size() <= request.candidatePageSize()
                                ? Mono.just(List.copyOf(candidates))
                                : Mono.error(new IllegalStateException(
                                        "semantic candidate page overflow"
                                )));
    }

    private static int number(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        throw new IllegalStateException(
                "Expected semantic indexed content count"
        );
    }

    private static double doubleNumber(Object value) {
        if (value instanceof Number number) {
            double result = number.doubleValue();
            if (Double.isFinite(result)
                    && result >= -1.0
                    && result <= 1.0) {
                return result;
            }
        }
        throw new IllegalStateException(
                "Expected exact semantic cosine"
        );
    }

    private record IndexedSnapshot(
            int indexedCount,
            boolean versionsMatch,
            boolean vectorAvailable
    ) {
    }

    private record PageState(
            NeighbourCandidatePage page,
            String lastSourceHash,
            boolean moreSources,
            long nextSequence
    ) {

        private static PageState terminal(
                String lastSourceHash,
                long nextSequence
        ) {
            return new PageState(
                    null,
                    lastSourceHash,
                    false,
                    nextSequence
            );
        }
    }
}
