package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application
        .PushSemanticDuplicateAnalyzer;
import com.svedentsov.qa.pushquality.application.PushSemanticNeighbourPort
        .NeighbourCandidateStream;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .ClusteringReceipt;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .ClusteringStart;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .ClusteringStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .EmbeddedContent;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .ProfileDocument;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .RuntimeProfile;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .ClusteringProfile;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .ContentReference;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .NeighbourCandidate;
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
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain
        .PushSemanticClusteringContracts.EMBEDDING_DIMENSIONS;
import static com.svedentsov.qa.pushquality.domain
        .PushSemanticDuplicateContracts.ANALYSIS_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushSemanticDuplicateContracts.EXACT_COSINE_VERSION;
import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PostgresPushSemanticClusteringRepositoryPostgresTest {

    private static final String PGVECTOR_IMAGE =
            "pgvector/pgvector:pg16@sha256:"
                    + "1d533553fefe4f12e5d80c7b80622ba0c382abb5758856f"
                    + "52983d8789179f0fb";
    private static final UUID PROJECT_ID = UUID.fromString(
            "61000000-0000-0000-0000-000000000001"
    );
    private static final UUID OTHER_PROJECT_ID = UUID.fromString(
            "61000000-0000-0000-0000-000000000002"
    );
    private static final UUID RUN_ID = UUID.fromString(
            "62000000-0000-0000-0000-000000000001"
    );
    private static final UUID OTHER_RUN_ID = UUID.fromString(
            "62000000-0000-0000-0000-000000000002"
    );
    private static final UUID OTHER_PROJECT_RUN_ID = UUID.fromString(
            "62000000-0000-0000-0000-000000000003"
    );
    private static final UUID ACTIVE_RUN_ID = UUID.fromString(
            "62000000-0000-0000-0000-000000000004"
    );
    private static final UUID SUBJECT_SCOPED_RUN_ID = UUID.fromString(
            "62000000-0000-0000-0000-000000000006"
    );
    private static final UUID PROFILE_ID = UUID.fromString(
            "62000000-0000-0000-0000-000000000005"
    );
    private static final UUID ROW_A_ID = UUID.fromString(
            "63000000-0000-0000-0000-000000000001"
    );
    private static final UUID ROW_B_ID = UUID.fromString(
            "63000000-0000-0000-0000-000000000002"
    );
    private static final UUID ROW_C_ID = UUID.fromString(
            "63000000-0000-0000-0000-000000000003"
    );
    private static final UUID OTHER_RUN_ROW_ID = UUID.fromString(
            "63000000-0000-0000-0000-000000000004"
    );
    private static final UUID OTHER_PROJECT_ROW_ID = UUID.fromString(
            "63000000-0000-0000-0000-000000000005"
    );
    private static final UUID SUBJECT_A_ROW_ID = UUID.fromString(
            "63000000-0000-0000-0000-000000000006"
    );
    private static final UUID SUBJECT_B_ROW_ID = UUID.fromString(
            "63000000-0000-0000-0000-000000000007"
    );
    private static final UUID SUBJECT_A_CLUSTER_ID = UUID.fromString(
            "64000000-0000-0000-0000-000000000001"
    );
    private static final UUID SUBJECT_B_CLUSTER_ID = UUID.fromString(
            "64000000-0000-0000-0000-000000000002"
    );
    private static final String CONFIG_FINGERPRINT = "7".repeat(64);
    private static final String INPUT_FINGERPRINT = "6".repeat(64);
    private static final String MODEL_DIGEST = "8".repeat(64);
    private static final String HASH_A = "1".repeat(64);
    private static final String HASH_B = "2".repeat(64);
    private static final String HASH_C = "3".repeat(64);
    private static final String OTHER_PROJECT_HASH = "d".repeat(64);
    private static final String OTHER_RUN_HASH = "e".repeat(64);
    private static final Set<String> TARGET_HASHES =
            Set.of(HASH_A, HASH_B, HASH_C);
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(
                    DockerImageName.parse(PGVECTOR_IMAGE)
                            .asCompatibleSubstituteFor("postgres")
            )
                    .withDatabaseName("push_semantic_clustering_pgvector")
                    .withUsername("qa")
                    .withPassword("qa");

    private static PostgresPushSemanticClusteringRepository repository;
    private static PostgresPushSemanticNeighbourAdapter neighbourAdapter;

    @BeforeAll
    static void prepareDatabase() throws SQLException {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
            statement.execute("""
                    CREATE TABLE test_case_projects (
                        id UUID PRIMARY KEY,
                        name VARCHAR(255) NOT NULL,
                        created_by VARCHAR(255) NOT NULL
                    )
                    """);
            statement.executeUpdate("""
                    INSERT INTO test_case_projects(id, name, created_by)
                    VALUES
                        ('%s', 'Semantic pgvector target', 'pgvector-test'),
                        ('%s', 'Semantic pgvector decoy', 'pgvector-test')
                    """.formatted(PROJECT_ID, OTHER_PROJECT_ID));
            PushQualityMigrationPostgresTest
                    .createAuditBaseline(statement);
            PushQualityMigrationTestSupport
                    .createChatSourceBindingBaseline(statement);
        }

        Flyway flyway = Flyway.configure()
                .dataSource(
                        POSTGRES.getJdbcUrl(),
                        POSTGRES.getUsername(),
                        POSTGRES.getPassword()
                )
                .locations("classpath:db/migration")
                .baselineVersion("466")
                // This fixture contains only the Push Quality schema. The later J7
                // release-contract migrations are covered by AgentRuntimeMigrationGate
                // against a complete empty database.
                .target("872")
                .load();
        flyway.baseline();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);

        ConnectionFactory connectionFactory = ConnectionFactories.get(
                "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                        + POSTGRES.getPassword() + "@" + POSTGRES.getHost()
                        + ":" + POSTGRES.getMappedPort(5432) + "/"
                        + POSTGRES.getDatabaseName()
        );
        DatabaseClient database = DatabaseClient.create(connectionFactory);
        repository = new PostgresPushSemanticClusteringRepository(
                database,
                new R2dbcTransactionManager(connectionFactory),
                new ObjectMapper()
        );
        neighbourAdapter =
                new PostgresPushSemanticNeighbourAdapter(database);
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void persistsAndSearchesRealPgvectorIndexWithinExactScope()
            throws SQLException {
        assertPgvectorSchema();
        seedRun(PROJECT_ID, RUN_ID, 3);
        seedRun(PROJECT_ID, OTHER_RUN_ID, 1);
        seedRun(OTHER_PROJECT_ID, OTHER_PROJECT_RUN_ID, 1);
        seedRow(PROJECT_ID, RUN_ID, ROW_A_ID, 1, HASH_A);
        seedRow(PROJECT_ID, RUN_ID, ROW_B_ID, 2, HASH_B);
        seedRow(PROJECT_ID, RUN_ID, ROW_C_ID, 3, HASH_C);
        seedRow(
                PROJECT_ID,
                OTHER_RUN_ID,
                OTHER_RUN_ROW_ID,
                1,
                OTHER_RUN_HASH
        );
        seedRow(
                OTHER_PROJECT_ID,
                OTHER_PROJECT_RUN_ID,
                OTHER_PROJECT_ROW_ID,
                1,
                OTHER_PROJECT_HASH
        );

        ClusteringStart target = start(PROJECT_ID, RUN_ID, 3);
        ClusteringStart otherRun =
                start(PROJECT_ID, OTHER_RUN_ID, 1);
        ClusteringStart otherProject =
                start(OTHER_PROJECT_ID, OTHER_PROJECT_RUN_ID, 1);
        persist(
                target,
                List.of(
                        embedded(HASH_A, vector(1.0f, 0.0f, 0.0f)),
                        embedded(HASH_B, vector(1.0f, 0.01f, 0.0f)),
                        embedded(HASH_C, vector(0.0f, 0.0f, 1.0f))
                )
        );
        persist(
                otherRun,
                List.of(embedded(
                        OTHER_RUN_HASH,
                        vector(1.0f, 0.0f, 0.0f)
                ))
        );
        persist(
                otherProject,
                List.of(embedded(
                        OTHER_PROJECT_HASH,
                        vector(1.0f, 0.0f, 0.0f)
                ))
        );

        assertThat(repository.loadEmbeddedContentHashes(target).block())
                .containsExactlyInAnyOrderElementsOf(TARGET_HASHES);
        SemanticDuplicateRequest request = request();
        NeighbourCandidateStream stream =
                neighbourAdapter.findCandidates(request).block();
        assertThat(stream).isNotNull();
        assertThat(stream.receipt().indexedContentCount()).isEqualTo(3);
        assertThat(stream.receipt().similarityVerificationVersion())
                .isEqualTo(EXACT_COSINE_VERSION);
        assertThat(stream.receipt().requestFingerprint())
                .isEqualTo(request.neighbourRequestFingerprint());

        List<NeighbourCandidate> candidates = stream.pages()
                .flatMapIterable(page -> page.candidates())
                .collectList()
                .block();
        assertThat(candidates).isNotNull().hasSize(6);
        assertThat(candidates).allSatisfy(candidate -> {
            assertThat(candidate.sourceContentHash())
                    .isIn(TARGET_HASHES);
            assertThat(candidate.neighbourContentHash())
                    .isIn(TARGET_HASHES);
        });
        assertThat(candidates)
                .noneSatisfy(candidate -> assertThat(
                        candidate.neighbourContentHash()
                ).isIn(OTHER_RUN_HASH, OTHER_PROJECT_HASH));
        assertThat(candidates)
                .filteredOn(candidate ->
                        candidate.sourceContentHash().equals(HASH_A)
                                && candidate.neighbourContentHash()
                                .equals(HASH_B))
                .singleElement()
                .satisfies(candidate -> assertThat(
                        candidate.cosineSimilarity()
                ).isGreaterThan(0.99));

        SemanticDuplicateAnalysis analysis =
                new PushSemanticDuplicateAnalyzer(neighbourAdapter)
                        .analyze(request)
                        .block();
        assertThat(analysis).isNotNull();
        assertThat(analysis.clusterCount()).isEqualTo(2);
        assertThat(analysis.semanticClusterCount()).isOne();
        assertThat(analysis.nearDuplicateRowCount()).isEqualTo(2);
        SemanticCluster semanticCluster = analysis.clusters().stream()
                .filter(SemanticCluster::semanticNearDuplicate)
                .findFirst()
                .orElseThrow();
        assertThat(semanticCluster.contentHashes())
                .containsExactly(HASH_A, HASH_B);

        ClusteringReceipt receipt =
                repository.complete(target, analysis).block();
        assertThat(receipt).isNotNull();
        assertThat(receipt.status()).isEqualTo(ClusteringStatus.COMPLETED);
        assertThat(receipt.totalRows()).isEqualTo(3);
        assertThat(receipt.embeddedRows()).isEqualTo(3);
        assertThat(receipt.clusteredRows()).isEqualTo(3);
        assertThat(receipt.nearDuplicateRows()).isEqualTo(2);

        assertPersistedProjectionAndIsolation();
        assertHnswExplainEvidence();
    }

    @Test
    void startsFromActiveRunWithProvisionalRetentionDeadline()
            throws SQLException {
        seedActiveProfileAndRun();

        ProfileDocument document = repository.loadProfileDocument(
                PROJECT_ID,
                ACTIVE_RUN_ID
        ).block();

        assertThat(document).isNotNull();
        assertThat(document.retentionDeadline()).isNull();
        ClusteringStart start = new ClusteringStart(
                document.projectId(),
                document.runId(),
                document.configFingerprint(),
                runtimeProfile(),
                document.inputFingerprint(),
                document.totalRows(),
                document.retentionDeadline()
        );

        repository.start(start).block();
        repository.persistEmbeddings(
                start,
                List.of(embedded(HASH_A, vector(1.0f, 0.0f, 0.0f)))
        ).block();

        ClusteringReceipt receipt = repository.findReceipt(
                PROJECT_ID,
                ACTIVE_RUN_ID
        ).block();
        assertThat(receipt).isNotNull();
        assertThat(receipt.status()).isEqualTo(ClusteringStatus.RUNNING);
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_semantic_clustering_runs
                 WHERE project_id = '%s'
                   AND run_id = '%s'
                   AND retention_deadline IS NULL
                """.formatted(PROJECT_ID, ACTIVE_RUN_ID))).isOne();
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_semantic_content_embeddings
                 WHERE project_id = '%s'
                   AND run_id = '%s'
                   AND retention_deadline IS NULL
                """.formatted(PROJECT_ID, ACTIVE_RUN_ID))).isOne();

        execute("""
                UPDATE push_evaluation_runs
                   SET status = 'COMPLETED',
                       progress = 1,
                       completed_at = transition.occurred_at,
                       source_expires_at =
                           transition.occurred_at + interval '7 days',
                       metadata_expires_at =
                           transition.occurred_at + interval '365 days',
                       retention_deadline =
                           transition.occurred_at + interval '7 days',
                       updated_at = transition.occurred_at
                  FROM (
                      SELECT clock_timestamp() AS occurred_at
                  ) transition
                 WHERE project_id = '%s'
                   AND id = '%s'
                """.formatted(PROJECT_ID, ACTIVE_RUN_ID));

        assertThat(scalar("""
                SELECT count(*)
                  FROM push_semantic_clustering_runs receipt
                  JOIN push_evaluation_runs run
                    ON run.project_id = receipt.project_id
                   AND run.id = receipt.run_id
                 WHERE receipt.project_id = '%s'
                   AND receipt.run_id = '%s'
                   AND receipt.retention_deadline =
                       run.source_expires_at
                """.formatted(PROJECT_ID, ACTIVE_RUN_ID))).isOne();
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_semantic_content_embeddings embedding
                  JOIN push_evaluation_runs run
                    ON run.project_id = embedding.project_id
                   AND run.id = embedding.run_id
                 WHERE embedding.project_id = '%s'
                   AND embedding.run_id = '%s'
                   AND embedding.retention_deadline =
                       run.source_expires_at
                """.formatted(PROJECT_ID, ACTIVE_RUN_ID))).isOne();
    }

    @Test
    void persistsSubjectScopedClustersWithSharedContentHash()
            throws SQLException {
        seedRun(PROJECT_ID, SUBJECT_SCOPED_RUN_ID, 2);
        seedRow(
                PROJECT_ID,
                SUBJECT_SCOPED_RUN_ID,
                SUBJECT_A_ROW_ID,
                1,
                HASH_A,
                "a".repeat(64)
        );
        seedRow(
                PROJECT_ID,
                SUBJECT_SCOPED_RUN_ID,
                SUBJECT_B_ROW_ID,
                2,
                HASH_A,
                "b".repeat(64)
        );
        ClusteringStart start = start(PROJECT_ID, SUBJECT_SCOPED_RUN_ID, 2);
        repository.start(start).block();

        SemanticCluster subjectA = new SemanticCluster(
                SUBJECT_A_CLUSTER_ID,
                1,
                1,
                false,
                List.of(HASH_A),
                List.of(new SemanticRow(SUBJECT_A_ROW_ID, 1))
        );
        SemanticCluster subjectB = new SemanticCluster(
                SUBJECT_B_CLUSTER_ID,
                1,
                1,
                false,
                List.of(HASH_A),
                List.of(new SemanticRow(SUBJECT_B_ROW_ID, 2))
        );
        SemanticDuplicateAnalysis analysis = new SemanticDuplicateAnalysis(
                ANALYSIS_VERSION,
                clusteringProfile().candidateIndexVersion(),
                clusteringProfile().embeddingVersion(),
                clusteringProfile().thresholdVersion(),
                EXACT_COSINE_VERSION,
                CONFIG_FINGERPRINT,
                INPUT_FINGERPRINT,
                "5".repeat(64),
                clusteringProfile().cosineThreshold(),
                2,
                2,
                2,
                0,
                0,
                1,
                2.0,
                List.of(subjectA, subjectB),
                List.of(
                        new RowClusterAssignment(
                                SUBJECT_A_ROW_ID,
                                1,
                                SUBJECT_A_CLUSTER_ID,
                                1,
                                false
                        ),
                        new RowClusterAssignment(
                                SUBJECT_B_ROW_ID,
                                2,
                                SUBJECT_B_CLUSTER_ID,
                                1,
                                false
                        )
                )
        );

        ClusteringReceipt receipt = repository.complete(start, analysis).block();

        assertThat(receipt).isNotNull();
        assertThat(receipt.status()).isEqualTo(ClusteringStatus.COMPLETED);
        assertThat(receipt.clusteredRows()).isEqualTo(2);
        assertThat(scalar("""
                SELECT count(DISTINCT members_fingerprint)
                  FROM push_evaluation_clusters
                 WHERE project_id = '%s'
                   AND run_id = '%s'
                """.formatted(PROJECT_ID, SUBJECT_SCOPED_RUN_ID)))
                .isEqualTo(2);
    }

    private static void persist(
            ClusteringStart start,
            List<EmbeddedContent> embeddings
    ) {
        repository.start(start).block();
        repository.persistEmbeddings(start, embeddings).block();
    }

    private static ClusteringStart start(
            UUID projectId,
            UUID runId,
            int totalRows
    ) {
        return new ClusteringStart(
                projectId,
                runId,
                CONFIG_FINGERPRINT,
                runtimeProfile(),
                INPUT_FINGERPRINT,
                totalRows,
                Instant.now().plus(Duration.ofDays(7))
        );
    }

    private static RuntimeProfile runtimeProfile() {
        return new RuntimeProfile(
                "semantic-cluster-profile-v1",
                clusteringProfile(),
                MODEL_DIGEST,
                "push-title-body-nfc-l2-v1",
                EMBEDDING_DIMENSIONS,
                16,
                6
        );
    }

    private static ClusteringProfile clusteringProfile() {
        return new ClusteringProfile(
                "semantic-cluster-union-v1",
                "pgvector-hnsw-cosine-v1",
                "mxbai-embed-large:1.0.0",
                "push-near-duplicate-ru-v1",
                0.9,
                2
        );
    }

    private static SemanticDuplicateRequest request() {
        return new SemanticDuplicateRequest(
                PROJECT_ID,
                RUN_ID,
                CONFIG_FINGERPRINT,
                INPUT_FINGERPRINT,
                clusteringProfile(),
                6,
                List.of(
                        content(HASH_A, ROW_A_ID, 1),
                        content(HASH_B, ROW_B_ID, 2),
                        content(HASH_C, ROW_C_ID, 3)
                )
        );
    }

    private static ContentReference content(
            String contentHash,
            UUID rowId,
            int rowNumber
    ) {
        return new ContentReference(
                contentHash,
                List.of(new SemanticRow(rowId, rowNumber))
        );
    }

    private static EmbeddedContent embedded(
            String contentHash,
            float[] embedding
    ) {
        return new EmbeddedContent(contentHash, embedding);
    }

    private static float[] vector(
            float first,
            float second,
            float third
    ) {
        float[] vector = new float[EMBEDDING_DIMENSIONS];
        vector[0] = first;
        vector[1] = second;
        vector[2] = third;
        return vector;
    }

    private static void assertPgvectorSchema() throws SQLException {
        assertThat(text("""
                SELECT extversion
                  FROM pg_extension
                 WHERE extname = 'vector'
                """)).isNotBlank();
        assertThat(text("""
                SELECT format_type(attribute.atttypid, attribute.atttypmod)
                  FROM pg_attribute attribute
                  JOIN pg_class relation
                    ON relation.oid = attribute.attrelid
                 WHERE relation.relname =
                           'push_semantic_content_embeddings'
                   AND attribute.attname = 'embedding'
                """)).isEqualTo("vector(1024)");
        assertThat(text("""
                SELECT indexdef
                  FROM pg_indexes
                 WHERE schemaname = 'public'
                   AND indexname =
                       'idx_push_semantic_content_embeddings_hnsw'
                """))
                .containsIgnoringCase("USING hnsw")
                .containsIgnoringCase("vector_cosine_ops");
    }

    private static void assertPersistedProjectionAndIsolation()
            throws SQLException {
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_evaluation_clusters
                 WHERE project_id = '%s'
                   AND run_id = '%s'
                """.formatted(PROJECT_ID, RUN_ID))).isEqualTo(2);
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_semantic_cluster_memberships
                 WHERE project_id = '%s'
                   AND run_id = '%s'
                """.formatted(PROJECT_ID, RUN_ID))).isEqualTo(3);
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_evaluation_rows
                 WHERE project_id = '%s'
                   AND run_id = '%s'
                   AND cluster_id IS NOT NULL
                   AND display_metrics_json ?&
                       ARRAY[
                           'semanticClusterId',
                           'semanticClusterSize',
                           'semanticUniqueContentCount',
                           'semanticNearDuplicate',
                           'semanticClusterAnalysisVersion'
                       ]
                   AND display_metrics_json->>'semanticClusterId'
                       = cluster_id::text
                   AND display_metrics_json
                       ->>'semanticClusterAnalysisVersion'
                       = 'semantic-cluster-union-v1'
                   AND row_version = 1
                """.formatted(PROJECT_ID, RUN_ID))).isEqualTo(3);
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_evaluation_rows
                 WHERE project_id = '%s'
                   AND run_id = '%s'
                   AND (
                       display_metrics_json
                           ->>'semanticNearDuplicate'
                   )::boolean
                """.formatted(PROJECT_ID, RUN_ID))).isEqualTo(2);
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_evaluation_rows
                 WHERE id IN ('%s', '%s')
                   AND cluster_id IS NULL
                   AND NOT (
                       display_metrics_json
                           ? 'semanticClusterId'
                   )
                """.formatted(
                OTHER_RUN_ROW_ID,
                OTHER_PROJECT_ROW_ID
        ))).isEqualTo(2);
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_semantic_content_embeddings
                 WHERE (
                     project_id = '%s' AND run_id = '%s'
                 ) OR (
                     project_id = '%s' AND run_id = '%s'
                 )
                """.formatted(
                PROJECT_ID,
                OTHER_RUN_ID,
                OTHER_PROJECT_ID,
                OTHER_PROJECT_RUN_ID
        ))).isEqualTo(2);
    }

    private static void assertHnswExplainEvidence() throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute(
                    "ANALYZE push_semantic_content_embeddings"
            );
            statement.execute("SET enable_seqscan TO off");
            try (ResultSet result = statement.executeQuery("""
                    EXPLAIN (FORMAT JSON)
                    SELECT content_hash
                      FROM push_semantic_content_embeddings
                     ORDER BY embedding <=> CAST('%s' AS vector)
                     LIMIT 3
                    """.formatted(vectorLiteral(
                    vector(1.0f, 0.0f, 0.0f)
            )))) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString(1)).contains(
                        "idx_push_semantic_content_embeddings_hnsw"
                );
            } finally {
                statement.execute("RESET enable_seqscan");
            }
        }
    }

    private static String vectorLiteral(float[] embedding) {
        StringBuilder value = new StringBuilder(
                embedding.length * 4
        ).append('[');
        for (int index = 0; index < embedding.length; index++) {
            if (index > 0) {
                value.append(',');
            }
            value.append(embedding[index]);
        }
        return value.append(']').toString();
    }

    private static void seedRun(
            UUID projectId,
            UUID runId,
            int totalRows
    ) throws SQLException {
        execute("""
                INSERT INTO push_evaluation_runs (
                    id, project_id, owner_id, source_artifact_uri,
                    source_sha256, source_state, retention_deadline,
                    preflight_status, status, total_rows, run_type,
                    created_at, uploaded_at, updated_at
                ) VALUES (
                    '%s', '%s', 'pgvector-test',
                    'pushquality://source/%s', repeat('b', 64),
                    'AVAILABLE', clock_timestamp() + interval '7 days',
                    'READY', 'UPLOADED', %d, 'INITIAL',
                    clock_timestamp(), clock_timestamp(), clock_timestamp()
                )
                """.formatted(runId, projectId, runId, totalRows));
    }

    private static void seedActiveProfileAndRun() throws SQLException {
        execute("""
                INSERT INTO push_evaluation_profiles (
                    id, project_id, name, version, status,
                    profile_schema_version, platform_profile, brand_policy,
                    rules_json, thresholds_json, model_capability_profile,
                    config_fingerprint, created_by
                ) VALUES (
                    '%s', '%s', 'Semantic active profile', 1, 'PUBLISHED',
                    'push-profile-v1', '{}'::jsonb, '{}'::jsonb,
                    '{}'::jsonb,
                    '{
                      "semanticClustering": {
                        "enabled": true,
                        "profileVersion": "semantic-cluster-profile-v1",
                        "algorithmVersion": "semantic-cluster-union-v1",
                        "candidateIndexVersion": "pgvector-hnsw-cosine-v1",
                        "embeddingVersion": "mxbai-embed-large:1.0.0",
                        "thresholdVersion": "push-near-duplicate-ru-v1",
                        "cosineThreshold": 0.9,
                        "maxCandidatesPerContent": 2,
                        "embeddingModelDigest": "%s",
                        "normalizationVersion": "push-title-body-nfc-l2-v1",
                        "dimensions": 1024,
                        "embeddingBatchSize": 16,
                        "candidatePageSize": 6
                      }
                    }'::jsonb,
                    '{}'::jsonb, '%s', 'pgvector-test'
                );
                INSERT INTO push_evaluation_runs (
                    id, project_id, owner_id, source_artifact_uri,
                    source_sha256, source_state, retention_deadline,
                    preflight_status, column_mapping_json, profile_id,
                    profile_version, status, total_rows, processed_rows,
                    run_type, input_snapshot_json, input_snapshot_hash,
                    config_fingerprint, created_at, uploaded_at, started_at,
                    updated_at
                ) VALUES (
                    '%s', '%s', 'pgvector-test',
                    'pushquality://source/%s', repeat('b', 64),
                    'AVAILABLE', NULL, 'READY',
                    jsonb_build_object(
                        'userId', 'user_id',
                        'title', 'title',
                        'description', 'description'
                    ),
                    '%s', 1, 'AGGREGATING', 1, 1, 'INITIAL',
                    '{}'::jsonb, '%s', '%s',
                    clock_timestamp(), clock_timestamp(),
                    clock_timestamp(), clock_timestamp()
                )
                """.formatted(
                PROFILE_ID,
                PROJECT_ID,
                MODEL_DIGEST,
                CONFIG_FINGERPRINT,
                ACTIVE_RUN_ID,
                PROJECT_ID,
                ACTIVE_RUN_ID,
                PROFILE_ID,
                INPUT_FINGERPRINT,
                CONFIG_FINGERPRINT
        ));
    }

    private static void seedRow(
            UUID projectId,
            UUID runId,
            UUID rowId,
            int rowNumber,
            String contentHash
    ) throws SQLException {
        seedRow(
                projectId,
                runId,
                rowId,
                rowNumber,
                contentHash,
                "a".repeat(64)
        );
    }

    private static void seedRow(
            UUID projectId,
            UUID runId,
            UUID rowId,
            int rowNumber,
            String contentHash,
            String userIdHmac
    ) throws SQLException {
        execute("""
                INSERT INTO push_evaluation_rows (
                    id, project_id, run_id, row_number, origin_row_id,
                    user_id_hmac, content_hash, display_metrics_json,
                    created_at, updated_at
                ) VALUES (
                    '%s', '%s', '%s', %d, gen_random_uuid(),
                    '%s', '%s', '{}'::jsonb,
                    clock_timestamp(), clock_timestamp()
                )
                """.formatted(
                rowId,
                projectId,
                runId,
                rowNumber,
                userIdHmac,
                contentHash
        ));
    }

    private static void execute(String sql) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static long scalar(String sql) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static String text(String sql) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }
}
