package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushSemanticClusteringRepository;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts.*;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts.SemanticCluster;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts.SemanticDuplicateAnalysis;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts.SemanticRow;
import io.r2dbc.postgresql.codec.Json;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts.membersDigest;

@Repository
public class PostgresPushSemanticClusteringRepository
    implements PushSemanticClusteringRepository {

    private static final TypeReference<Map<String, Long>> REASON_COUNTS =
        new TypeReference<>() {
        };

    private final DatabaseClient database;
    private final TransactionalOperator transactions;
    private final ObjectMapper objectMapper;

    public PostgresPushSemanticClusteringRepository(
        DatabaseClient database,
        ReactiveTransactionManager transactionManager,
        ObjectMapper objectMapper
    ) {
        this.database = database;
        this.transactions = TransactionalOperator.create(
            transactionManager
        );
        this.objectMapper = objectMapper;
    }

    @Override
    public Mono<ProfileDocument> loadProfileDocument(
        UUID projectId,
        UUID runId
    ) {
        return database.sql("""
                SELECT run.project_id,
                       run.id AS run_id,
                       run.config_fingerprint,
                       run.input_snapshot_hash,
                       run.total_rows,
                       profile.thresholds_json,
                       run.source_expires_at
                  FROM push_evaluation_runs run
                  JOIN push_evaluation_profiles profile
                    ON profile.id = run.profile_id
                   AND profile.project_id = run.project_id
                   AND (
                       profile.version = run.profile_version
                       OR EXISTS (
                           SELECT 1
                             FROM push_evaluator_profile_publications exact_publication
                            WHERE exact_publication.project_id = run.project_id
                              AND exact_publication.profile_id = run.profile_id
                              AND exact_publication.profile_version = run.profile_version
                       )
                   )
                 WHERE run.project_id = :projectId
                   AND run.id = :runId
                   AND run.status = 'AGGREGATING'
                   AND run.source_state = 'AVAILABLE'
                   AND run.source_expires_at IS NULL
                """)
            .bind("projectId", projectId)
            .bind("runId", runId)
            .map((row, metadata) -> new ProfileDocument(
                row.get("project_id", UUID.class),
                row.get("run_id", UUID.class),
                row.get("config_fingerprint", String.class),
                row.get("input_snapshot_hash", String.class),
                number(row.get("total_rows")),
                jsonNode(row.get("thresholds_json")),
                nullableInstant(row.get("source_expires_at"))
            ))
            .one();
    }

    @Override
    public Mono<ClusteringReceipt> findReceipt(
        UUID projectId,
        UUID runId
    ) {
        return receipt("""
            SELECT *
              FROM push_semantic_clustering_runs
             WHERE project_id = :projectId
               AND run_id = :runId
            """, projectId, runId);
    }

    @Override
    public Mono<Void> start(ClusteringStart start) {
        var profile = start.profile();
        var analyzer = profile.analyzerProfile();
        DatabaseClient.GenericExecuteSpec insert = database.sql("""
                INSERT INTO push_semantic_clustering_runs (
                    run_id,
                    project_id,
                    config_fingerprint,
                    status,
                    profile_version,
                    algorithm_version,
                    candidate_index_version,
                    embedding_version,
                    embedding_model_digest,
                    normalization_version,
                    threshold_version,
                    cosine_threshold,
                    max_candidates_per_content,
                    input_fingerprint,
                    total_rows,
                    retention_deadline
                )
                VALUES (
                    :runId,
                    :projectId,
                    :configFingerprint,
                    'RUNNING',
                    :profileVersion,
                    :algorithmVersion,
                    :candidateIndexVersion,
                    :embeddingVersion,
                    :embeddingModelDigest,
                    :normalizationVersion,
                    :thresholdVersion,
                    :cosineThreshold,
                    :maxCandidates,
                    :inputFingerprint,
                    :totalRows,
                    :retentionDeadline
                )
                ON CONFLICT (run_id) DO NOTHING
                """)
            .bind("runId", start.runId())
            .bind("projectId", start.projectId())
            .bind("configFingerprint", start.configFingerprint())
            .bind("profileVersion", profile.profileVersion())
            .bind("algorithmVersion", analyzer.algorithmVersion())
            .bind(
                "candidateIndexVersion",
                analyzer.candidateIndexVersion()
            )
            .bind("embeddingVersion", analyzer.embeddingVersion())
            .bind(
                "embeddingModelDigest",
                profile.embeddingModelDigest()
            )
            .bind(
                "normalizationVersion",
                profile.normalizationVersion()
            )
            .bind("thresholdVersion", analyzer.thresholdVersion())
            .bind(
                "cosineThreshold",
                BigDecimal.valueOf(analyzer.cosineThreshold())
            )
            .bind(
                "maxCandidates",
                analyzer.maxCandidatesPerContent()
            )
            .bind("inputFingerprint", start.inputFingerprint())
            .bind("totalRows", start.totalRows());
        return bindRetentionDeadline(
            insert,
            start.retentionDeadline()
        )
            .fetch()
            .rowsUpdated()
            .then(verifyRunning(start));
    }

    @Override
    public Mono<ClusteringReceipt> recordNotConfigured(
        ProfileDocument document
    ) {
        DatabaseClient.GenericExecuteSpec insert = database.sql("""
                INSERT INTO push_semantic_clustering_runs (
                    run_id,
                    project_id,
                    config_fingerprint,
                    status,
                    input_fingerprint,
                    total_rows,
                    reason_counts_json,
                    failure_code,
                    completed_at,
                    retention_deadline
                )
                VALUES (
                    :runId,
                    :projectId,
                    :configFingerprint,
                    'NOT_CONFIGURED',
                    :inputFingerprint,
                    :totalRows,
                    '{"SEMANTIC_CLUSTERING_NOT_CONFIGURED":1}'::jsonb,
                    'SEMANTIC_CLUSTERING_NOT_CONFIGURED',
                    clock_timestamp(),
                    :retentionDeadline
                )
                ON CONFLICT (run_id) DO NOTHING
                """)
            .bind("runId", document.runId())
            .bind("projectId", document.projectId())
            .bind(
                "configFingerprint",
                document.configFingerprint()
            )
            .bind("inputFingerprint", document.inputFingerprint())
            .bind("totalRows", document.totalRows());
        return bindRetentionDeadline(
            insert,
            document.retentionDeadline()
        )
            .fetch()
            .rowsUpdated()
            .then(findReceipt(
                document.projectId(),
                document.runId()
            ));
    }

    @Override
    public Mono<ClusteringReceipt> recordNotApplicable(
        ClusteringStart start,
        String reasonCode
    ) {
        String code = code(reasonCode);
        return database.sql("""
                UPDATE push_semantic_clustering_runs
                   SET status = 'NOT_APPLICABLE',
                       eligible_rows = 0,
                       embedded_rows = 0,
                       clustered_rows = 0,
                       unique_content_count = 0,
                       semantic_cluster_count = 0,
                       near_duplicate_row_count = 0,
                       effective_variant_count = NULL,
                       reason_counts_json = CAST(:reasonCounts AS jsonb),
                       failure_code = :reasonCode,
                       completed_at = clock_timestamp()
                 WHERE project_id = :projectId
                   AND run_id = :runId
                   AND config_fingerprint = :configFingerprint
                   AND status = 'RUNNING'
                """)
            .bind("reasonCounts", json(Map.of(code, 1L)))
            .bind("reasonCode", code)
            .bind("projectId", start.projectId())
            .bind("runId", start.runId())
            .bind("configFingerprint", start.configFingerprint())
            .fetch()
            .rowsUpdated()
            .flatMap(updated -> updated == 1
                ? findReceipt(start.projectId(), start.runId())
                : Mono.error(new IllegalStateException(
                "semantic clustering not-applicable transition lost"
            )));
    }

    @Override
    public Mono<Set<String>> loadEmbeddedContentHashes(
        ClusteringStart start
    ) {
        return database.sql("""
                SELECT content_hash
                  FROM push_semantic_content_embeddings
                 WHERE project_id = :projectId
                   AND run_id = :runId
                   AND config_fingerprint = :configFingerprint
                 ORDER BY content_hash
                """)
            .bind("projectId", start.projectId())
            .bind("runId", start.runId())
            .bind("configFingerprint", start.configFingerprint())
            .map((row, metadata) ->
                row.get("content_hash", String.class))
            .all()
            .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    @Override
    public Mono<Void> persistEmbeddings(
        ClusteringStart start,
        List<EmbeddedContent> embeddings
    ) {
        embeddings = List.copyOf(embeddings);
        if (embeddings.isEmpty()
            || embeddings.size()
            > start.profile().embeddingBatchSize()) {
            return Mono.error(new IllegalArgumentException(
                "semantic embedding persistence batch is out of bounds"
            ));
        }
        return Flux.fromIterable(embeddings)
            .concatMap(embedding -> insertEmbedding(start, embedding))
            .then();
    }

    @Override
    public Mono<List<ContentMembership>> loadContentMemberships(
        ClusteringStart start
    ) {
        return database.sql("""
                SELECT source.user_id_hmac,
                       source.content_hash,
                       source.id AS row_id,
                       source.row_number
                  FROM push_evaluation_rows source
                  JOIN push_semantic_content_embeddings embedding
                    ON embedding.project_id = source.project_id
                   AND embedding.run_id = source.run_id
                   AND embedding.config_fingerprint =
                       :configFingerprint
                   AND embedding.content_hash =
                       source.content_hash
                 WHERE source.project_id = :projectId
                   AND source.run_id = :runId
                   AND source.user_id_hmac IS NOT NULL
                   AND source.initial_row_evaluation_id IS NOT NULL
                 ORDER BY source.user_id_hmac,
                          source.content_hash,
                          source.row_number
                """)
            .bind("configFingerprint", start.configFingerprint())
            .bind("projectId", start.projectId())
            .bind("runId", start.runId())
            .map((row, metadata) -> Map.entry(
                new SubjectContentKey(
                    row.get("user_id_hmac", String.class),
                    row.get("content_hash", String.class)
                ),
                new SemanticRow(
                    row.get("row_id", UUID.class),
                    number(row.get("row_number"))
                )
            ))
            .all()
            .collect(
                LinkedHashMap<SubjectContentKey, List<SemanticRow>>::new,
                (groups, entry) -> groups.computeIfAbsent(
                    entry.getKey(),
                    ignored -> new ArrayList<>()
                ).add(entry.getValue())
            )
            .map(groups -> groups.entrySet().stream()
                .map(entry -> new ContentMembership(
                    entry.getKey().subjectKeyHmac(),
                    entry.getKey().contentHash(),
                    entry.getValue()
                ))
                .toList());
    }

    @Override
    public Mono<ClusteringReceipt> complete(
        ClusteringStart start,
        SemanticDuplicateAnalysis analysis
    ) {
        if (!start.configFingerprint().equals(
            analysis.configFingerprint()
        )) {
            return Mono.error(new IllegalArgumentException(
                "semantic clustering analysis binding mismatch"
            ));
        }
        Mono<ClusteringReceipt> work = lockRunning(start)
            .thenMany(Flux.fromIterable(analysis.clusters()))
            .concatMap(cluster -> insertCluster(
                start,
                analysis,
                cluster
            ))
            .thenMany(Flux.fromIterable(analysis.rowAssignments()))
            .concatMap(assignment -> insertMembership(
                start,
                assignment.rowId(),
                assignment.clusterId(),
                assignment.semanticNearDuplicate()
            ))
            .then(projectMemberships(start, analysis.totalRows()))
            .then(completeReceipt(start, analysis))
            .then(findReceipt(start.projectId(), start.runId()));
        return work.as(transactions::transactional);
    }

    @Override
    public Mono<ClusteringReceipt> fail(
        ProfileDocument document,
        ClusteringStart start,
        String failureCode,
        int eligibleRows,
        int embeddedRows,
        Map<String, Long> reasonCounts
    ) {
        String code = code(failureCode);
        Map<String, Long> bounded = boundedReasonCounts(reasonCounts, code);
        if (start == null) {
            return insertFailed(document, code, bounded);
        }
        return database.sql("""
                UPDATE push_semantic_clustering_runs
                   SET status = 'PARTIAL',
                       eligible_rows = :eligibleRows,
                       embedded_rows = :embeddedRows,
                       clustered_rows = 0,
                       reason_counts_json =
                           CAST(:reasonCounts AS jsonb),
                       failure_code = :failureCode,
                       completed_at = clock_timestamp()
                 WHERE project_id = :projectId
                   AND run_id = :runId
                   AND config_fingerprint = :configFingerprint
                   AND status = 'RUNNING'
                """)
            .bind("eligibleRows", eligibleRows)
            .bind("embeddedRows", embeddedRows)
            .bind("reasonCounts", json(bounded))
            .bind("failureCode", code)
            .bind("projectId", start.projectId())
            .bind("runId", start.runId())
            .bind("configFingerprint", start.configFingerprint())
            .fetch()
            .rowsUpdated()
            .then(findReceipt(start.projectId(), start.runId()));
    }

    private Mono<Void> insertEmbedding(
        ClusteringStart start,
        EmbeddedContent embedding
    ) {
        var profile = start.profile();
        DatabaseClient.GenericExecuteSpec insert = database.sql("""
                INSERT INTO push_semantic_content_embeddings (
                    project_id,
                    run_id,
                    config_fingerprint,
                    content_hash,
                    embedding_version,
                    embedding_model_digest,
                    normalization_version,
                    dimensions,
                    retention_deadline,
                    embedding
                )
                SELECT :projectId,
                       :runId,
                       :configFingerprint,
                       :contentHash,
                       :embeddingVersion,
                       :embeddingModelDigest,
                       :normalizationVersion,
                       :dimensions,
                       :retentionDeadline,
                       CAST(:embedding AS vector)
                  FROM push_semantic_clustering_runs receipt
                 WHERE receipt.project_id = :projectId
                   AND receipt.run_id = :runId
                   AND receipt.config_fingerprint =
                       :configFingerprint
                   AND receipt.status = 'RUNNING'
                ON CONFLICT (
                    project_id,
                    run_id,
                    config_fingerprint,
                    content_hash
                ) DO NOTHING
                """)
            .bind("projectId", start.projectId())
            .bind("runId", start.runId())
            .bind("configFingerprint", start.configFingerprint())
            .bind("contentHash", embedding.contentHash())
            .bind(
                "embeddingVersion",
                profile.analyzerProfile().embeddingVersion()
            )
            .bind(
                "embeddingModelDigest",
                profile.embeddingModelDigest()
            )
            .bind(
                "normalizationVersion",
                profile.normalizationVersion()
            )
            .bind("dimensions", profile.dimensions())
            .bind("embedding", vector(embedding.embedding()));
        return bindRetentionDeadline(
            insert,
            start.retentionDeadline()
        )
            .fetch()
            .rowsUpdated()
            .then();
    }

    private Mono<Void> insertCluster(
        ClusteringStart start,
        SemanticDuplicateAnalysis analysis,
        SemanticCluster cluster
    ) {
        return database.sql("""
                INSERT INTO push_evaluation_clusters (
                    id,
                    project_id,
                    run_id,
                    algorithm_version,
                    candidate_index_version,
                    embedding_version,
                    threshold_version,
                    cosine_threshold,
                    config_fingerprint,
                    cluster_size,
                    unique_content_count,
                    semantic_near_duplicate,
                    members_fingerprint
                )
                VALUES (
                    :clusterId,
                    :projectId,
                    :runId,
                    :algorithmVersion,
                    :candidateIndexVersion,
                    :embeddingVersion,
                    :thresholdVersion,
                    :cosineThreshold,
                    :configFingerprint,
                    :clusterSize,
                    :uniqueContentCount,
                    :semanticNearDuplicate,
                    :membersFingerprint
                )
                ON CONFLICT (id) DO NOTHING
                """)
            .bind("clusterId", cluster.clusterId())
            .bind("projectId", start.projectId())
            .bind("runId", start.runId())
            .bind("algorithmVersion", analysis.analysisVersion())
            .bind(
                "candidateIndexVersion",
                analysis.candidateIndexVersion()
            )
            .bind("embeddingVersion", analysis.embeddingVersion())
            .bind("thresholdVersion", analysis.thresholdVersion())
            .bind(
                "cosineThreshold",
                BigDecimal.valueOf(analysis.cosineThreshold())
            )
            .bind("configFingerprint", analysis.configFingerprint())
            .bind("clusterSize", cluster.clusterSize())
            .bind(
                "uniqueContentCount",
                cluster.uniqueContentCount()
            )
            .bind(
                "semanticNearDuplicate",
                cluster.semanticNearDuplicate()
            )
            .bind(
                "membersFingerprint",
                clusterMembersDigest(cluster)
            )
            .fetch()
            .rowsUpdated()
            .then();
    }

    private static String clusterMembersDigest(SemanticCluster cluster) {
        List<String> members = new ArrayList<>(
            cluster.contentHashes().size() + cluster.rows().size()
        );
        cluster.contentHashes().stream()
            .map(contentHash -> "content:" + contentHash)
            .forEach(members::add);
        cluster.rows().stream()
            .map(row -> "row:" + row.rowId())
            .forEach(members::add);
        return membersDigest(members);
    }

    private Mono<Void> insertMembership(
        ClusteringStart start,
        UUID rowId,
        UUID clusterId,
        boolean semanticNearDuplicate
    ) {
        return database.sql("""
                INSERT INTO push_semantic_cluster_memberships (
                    project_id,
                    run_id,
                    cluster_id,
                    row_id,
                    content_hash,
                    semantic_near_duplicate
                )
                SELECT
                    :projectId,
                    :runId,
                    :clusterId,
                    :rowId,
                    source.content_hash,
                    :semanticNearDuplicate
                  FROM push_evaluation_rows source
                 WHERE source.project_id = :projectId
                   AND source.run_id = :runId
                   AND source.id = :rowId
                ON CONFLICT (run_id, row_id) DO NOTHING
                """)
            .bind("projectId", start.projectId())
            .bind("runId", start.runId())
            .bind("clusterId", clusterId)
            .bind("rowId", rowId)
            .bind("semanticNearDuplicate", semanticNearDuplicate)
            .fetch()
            .rowsUpdated()
            .then();
    }

    private Mono<Void> projectMemberships(
        ClusteringStart start,
        int eligibleRows
    ) {
        return database.sql("""
                WITH subject_cluster_counts AS (
                    SELECT source.user_id_hmac,
                           membership.cluster_id,
                           count(*)::double precision AS cluster_rows
                      FROM push_semantic_cluster_memberships membership
                      JOIN push_evaluation_rows source
                        ON source.project_id = membership.project_id
                       AND source.run_id = membership.run_id
                       AND source.id = membership.row_id
                     WHERE source.project_id = :projectId
                       AND source.run_id = :runId
                       AND source.user_id_hmac IS NOT NULL
                     GROUP BY source.user_id_hmac,
                              membership.cluster_id
                ), subject_metrics AS (
                    SELECT counts.user_id_hmac,
                           sum(counts.cluster_rows)::integer
                               AS candidate_count,
                           exp(-sum(
                               (counts.cluster_rows / totals.total_rows)
                               * ln(counts.cluster_rows / totals.total_rows)
                           )) AS effective_variant_count
                      FROM subject_cluster_counts counts
                      JOIN (
                          SELECT user_id_hmac,
                                 sum(cluster_rows) AS total_rows
                            FROM subject_cluster_counts
                           GROUP BY user_id_hmac
                      ) totals USING (user_id_hmac)
                     GROUP BY counts.user_id_hmac,
                              totals.total_rows
                )
                UPDATE push_evaluation_rows source
                   SET cluster_id = membership.cluster_id,
                       display_metrics_json =
                           source.display_metrics_json
                           || jsonb_build_object(
                               'semanticClusterId',
                               membership.cluster_id,
                               'semanticClusterSize',
                               cluster.cluster_size,
                               'semanticUniqueContentCount',
                               cluster.unique_content_count,
                               'semanticNearDuplicate',
                               membership
                                   .semantic_near_duplicate,
                               'semanticClusterAnalysisVersion',
                               cluster.algorithm_version,
                               'subjectCandidateCount',
                               subject_metrics.candidate_count,
                               'subjectEffectiveVariantCount',
                               subject_metrics.effective_variant_count,
                               'userPushFindingCodes',
                               COALESCE((
                                   SELECT jsonb_agg(code)
                                     FROM unnest(ARRAY[
                                         CASE WHEN membership
                                             .semantic_near_duplicate
                                             THEN 'USER_PUSH_NEAR_DUPLICATE'
                                         END,
                                         CASE WHEN subject_metrics
                                             .candidate_count > 1
                                             AND subject_metrics
                                             .effective_variant_count
                                             < :minimumEffectiveVariants
                                             THEN 'USER_EFFECTIVE_VARIANT_COUNT_LOW'
                                         END
                                     ]::text[]) code
                                    WHERE code IS NOT NULL
                               ), '[]'::jsonb)
                           ),
                       row_version = source.row_version + 1,
                       updated_at = clock_timestamp()
                  FROM push_semantic_cluster_memberships membership
                  JOIN push_evaluation_clusters cluster
                    ON cluster.id = membership.cluster_id
                   AND cluster.project_id =
                       membership.project_id
                   AND cluster.run_id = membership.run_id
                  JOIN subject_metrics ON TRUE
                 WHERE source.project_id = :projectId
                   AND source.run_id = :runId
                   AND membership.project_id = source.project_id
                   AND membership.run_id = source.run_id
                   AND membership.row_id = source.id
                   AND subject_metrics.user_id_hmac =
                       source.user_id_hmac
                   AND (
                       source.cluster_id IS NULL
                       OR source.cluster_id =
                           membership.cluster_id
                   )
                """)
            .bind("projectId", start.projectId())
            .bind("runId", start.runId())
            .bind(
                "minimumEffectiveVariants",
                start.profile().minimumEffectiveVariants()
            )
            .fetch()
            .rowsUpdated()
            .flatMap(updated -> updated == eligibleRows
                ? Mono.empty()
                : Mono.error(new IllegalStateException(
                "semantic cluster projection coverage mismatch"
            )));
    }

    private Mono<Void> completeReceipt(
        ClusteringStart start,
        SemanticDuplicateAnalysis analysis
    ) {
        return database.sql("""
                UPDATE push_semantic_clustering_runs
                   SET status = 'COMPLETED',
                       eligible_rows = :totalRows,
                       embedded_rows = :totalRows,
                       clustered_rows = :totalRows,
                       unique_content_count = :uniqueContents,
                       semantic_cluster_count = :semanticClusters,
                       near_duplicate_row_count =
                           :nearDuplicateRows,
                       effective_variant_count =
                           :effectiveVariants,
                       reason_counts_json = '{}'::jsonb,
                       failure_code = NULL,
                       completed_at = clock_timestamp()
                 WHERE project_id = :projectId
                   AND run_id = :runId
                   AND config_fingerprint = :configFingerprint
                   AND status = 'RUNNING'
                """)
            .bind("totalRows", analysis.totalRows())
            .bind(
                "uniqueContents",
                analysis.uniqueContentCount()
            )
            .bind(
                "semanticClusters",
                analysis.semanticClusterCount()
            )
            .bind(
                "nearDuplicateRows",
                analysis.nearDuplicateRowCount()
            )
            .bind(
                "effectiveVariants",
                analysis.effectiveVariantCount()
            )
            .bind("projectId", start.projectId())
            .bind("runId", start.runId())
            .bind("configFingerprint", start.configFingerprint())
            .fetch()
            .rowsUpdated()
            .flatMap(updated -> updated == 1
                ? Mono.empty()
                : Mono.error(new IllegalStateException(
                "semantic clustering receipt completion lost"
            )));
    }

    private Mono<ClusteringReceipt> insertFailed(
        ProfileDocument document,
        String failureCode,
        Map<String, Long> reasons
    ) {
        DatabaseClient.GenericExecuteSpec insert = database.sql("""
                INSERT INTO push_semantic_clustering_runs (
                    run_id,
                    project_id,
                    config_fingerprint,
                    status,
                    input_fingerprint,
                    total_rows,
                    reason_counts_json,
                    failure_code,
                    completed_at,
                    retention_deadline
                )
                VALUES (
                    :runId,
                    :projectId,
                    :configFingerprint,
                    'FAILED',
                    :inputFingerprint,
                    :totalRows,
                    CAST(:reasonCounts AS jsonb),
                    :failureCode,
                    clock_timestamp(),
                    :retentionDeadline
                )
                ON CONFLICT (run_id) DO NOTHING
                """)
            .bind("runId", document.runId())
            .bind("projectId", document.projectId())
            .bind(
                "configFingerprint",
                document.configFingerprint()
            )
            .bind("inputFingerprint", document.inputFingerprint())
            .bind("totalRows", document.totalRows())
            .bind("reasonCounts", json(reasons))
            .bind("failureCode", failureCode);
        return bindRetentionDeadline(
            insert,
            document.retentionDeadline()
        )
            .fetch()
            .rowsUpdated()
            .then(findReceipt(
                document.projectId(),
                document.runId()
            ));
    }

    private Mono<Void> verifyRunning(ClusteringStart start) {
        return database.sql("""
                SELECT count(*) AS matching
                  FROM push_semantic_clustering_runs
                 WHERE project_id = :projectId
                   AND run_id = :runId
                   AND config_fingerprint = :configFingerprint
                   AND status = 'RUNNING'
                   AND profile_version = :profileVersion
                   AND input_fingerprint = :inputFingerprint
                """)
            .bind("projectId", start.projectId())
            .bind("runId", start.runId())
            .bind("configFingerprint", start.configFingerprint())
            .bind("profileVersion", start.profile().profileVersion())
            .bind("inputFingerprint", start.inputFingerprint())
            .map((row, metadata) -> longNumber(row.get("matching")))
            .one()
            .flatMap(matching -> matching == 1
                ? Mono.empty()
                : Mono.error(new IllegalStateException(
                "semantic clustering receipt binding mismatch"
            )));
    }

    private Mono<Void> lockRunning(ClusteringStart start) {
        return database.sql("""
                SELECT 1 AS writable
                  FROM push_semantic_clustering_runs
                 WHERE project_id = :projectId
                   AND run_id = :runId
                   AND config_fingerprint = :configFingerprint
                   AND status = 'RUNNING'
                 FOR UPDATE
                """)
            .bind("projectId", start.projectId())
            .bind("runId", start.runId())
            .bind("configFingerprint", start.configFingerprint())
            .map((row, metadata) -> true)
            .one()
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "semantic clustering receipt is not writable"
            )))
            .then();
    }

    private Mono<ClusteringReceipt> receipt(
        String sql,
        UUID projectId,
        UUID runId
    ) {
        return database.sql(sql)
            .bind("projectId", projectId)
            .bind("runId", runId)
            .map((row, metadata) -> new ClusteringReceipt(
                row.get("project_id", UUID.class),
                row.get("run_id", UUID.class),
                row.get("config_fingerprint", String.class),
                ClusteringStatus.valueOf(
                    row.get("status", String.class)
                ),
                row.get("profile_version", String.class),
                row.get("input_fingerprint", String.class),
                number(row.get("total_rows")),
                number(row.get("eligible_rows")),
                number(row.get("embedded_rows")),
                number(row.get("clustered_rows")),
                number(row.get("near_duplicate_row_count")),
                nullableDouble(
                    row.get("effective_variant_count")
                ),
                row.get("failure_code", String.class),
                reasonCounts(row.get("reason_counts_json"))
            ))
            .one();
    }

    private Map<String, Long> reasonCounts(Object value) {
        JsonNode node = jsonNode(value);
        if (!node.isObject()) {
            return Map.of();
        }
        return objectMapper.convertValue(node, REASON_COUNTS);
    }

    private Json json(Object value) {
        try {
            return Json.of(objectMapper.writeValueAsString(value));
        } catch (Exception exception) {
            throw new IllegalStateException(
                "Could not serialize semantic clustering JSON",
                exception
            );
        }
    }

    private static JsonNode jsonNode(Object value) {
        try {
            if (value instanceof Json json) {
                return new ObjectMapper().readTree(
                    json.asString()
                );
            }
            if (value instanceof JsonNode node) {
                return node;
            }
            return new ObjectMapper().readTree(String.valueOf(value));
        } catch (Exception exception) {
            throw new IllegalStateException(
                "Could not decode semantic clustering JSON",
                exception
            );
        }
    }

    private static Map<String, Long> boundedReasonCounts(
        Map<String, Long> source,
        String fallback
    ) {
        Map<String, Long> values = new LinkedHashMap<>();
        if (source != null) {
            source.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .limit(16)
                .forEach(entry -> {
                    String key = code(entry.getKey());
                    long count = entry.getValue() == null
                        ? 0
                        : entry.getValue();
                    if (count > 0) {
                        values.put(key, count);
                    }
                });
        }
        if (values.isEmpty()) {
            values.put(fallback, 1L);
        }
        return Map.copyOf(values);
    }

    private static String vector(float[] value) {
        StringBuilder result = new StringBuilder(
            value.length * 12
        ).append('[');
        for (int index = 0; index < value.length; index++) {
            if (index > 0) {
                result.append(',');
            }
            result.append(Float.toString(value[index]));
        }
        return result.append(']').toString();
    }

    private static String code(String value) {
        if (value == null
            || !value.matches("[A-Z][A-Z0-9_]{0,79}")) {
            return "SEMANTIC_CLUSTERING_FAILED";
        }
        return value;
    }

    private static int number(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        throw new IllegalStateException(
            "Expected semantic clustering integer"
        );
    }

    private static long longNumber(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        throw new IllegalStateException(
            "Expected semantic clustering long"
        );
    }

    private static Double nullableDouble(Object value) {
        return value instanceof Number number
            ? number.doubleValue()
            : null;
    }

    private static Instant instant(Object value) {
        if (value instanceof OffsetDateTime timestamp) {
            return timestamp.toInstant();
        }
        if (value instanceof Instant timestamp) {
            return timestamp;
        }
        throw new IllegalStateException(
            "Expected semantic clustering timestamp"
        );
    }

    private static Instant nullableInstant(Object value) {
        return value == null ? null : instant(value);
    }

    private static DatabaseClient.GenericExecuteSpec bindRetentionDeadline(
        DatabaseClient.GenericExecuteSpec spec,
        Instant retentionDeadline
    ) {
        return retentionDeadline == null
            ? spec.bindNull("retentionDeadline", OffsetDateTime.class)
            : spec.bind(
            "retentionDeadline",
            timestamp(retentionDeadline)
        );
    }

    private static OffsetDateTime timestamp(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }

    private record SubjectContentKey(
        String subjectKeyHmac,
        String contentHash
    ) {
    }
}
