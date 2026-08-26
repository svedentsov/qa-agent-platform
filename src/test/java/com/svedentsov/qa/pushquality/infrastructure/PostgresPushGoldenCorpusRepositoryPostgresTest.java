package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenCorpusPort;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenCorpusRepository;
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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PostgresPushGoldenCorpusRepositoryPostgresTest {

    private static final String PGVECTOR_IMAGE =
        "pgvector/pgvector:pg16@sha256:"
            + "1d533553fefe4f12e5d80c7b80622ba0c382abb5758856f"
            + "52983d8789179f0fb";
    private static final UUID PROJECT = UUID.fromString(
        "76020000-0000-4000-8000-000000000001"
    );
    private static final UUID OTHER_PROJECT = UUID.fromString(
        "76020000-0000-4000-8000-000000000002"
    );
    private static final UUID PROFILE = UUID.fromString(
        "76020000-0000-4000-8000-000000000003"
    );
    private static final UUID PUBLICATION = UUID.fromString(
        "76020000-0000-4000-8000-000000000004"
    );
    private static final UUID PROGRAM = UUID.fromString(
        "76020000-0000-4000-8000-000000000010"
    );
    private static final UUID REVIEW_PROGRAM = UUID.fromString(
        "76020000-0000-4000-8000-000000000020"
    );
    private static final Instant CUTOFF = Instant.parse(
        "2026-08-31T20:00:00Z"
    );
    private static final Instant SOURCE_CREATED = Instant.parse(
        "2026-08-31T21:00:00Z"
    );
    private static final Instant IMPORTED = Instant.parse(
        "2026-08-31T21:10:00Z"
    );

    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>(
            DockerImageName.parse(PGVECTOR_IMAGE)
                .asCompatibleSubstituteFor("postgres")
        )
            .withDatabaseName("push_golden_corpus_v760")
            .withUsername("qa")
            .withPassword("qa");

    private static final ObjectMapper MAPPER =
        new ObjectMapper().findAndRegisterModules();
    private static PostgresPushGoldenCorpusRepository repository;

    @BeforeAll
    static void migrateAndSeedFrozenPrograms() throws Exception {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
        Flyway flyway = Flyway.configure()
            .dataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
                POSTGRES.getPassword()
            )
            .locations("classpath:db/migration")
            .outOfOrder(true)
            .validateOnMigrate(false)
            .load();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);
        flyway.validate();
        seedFrozenPrograms();

        ConnectionFactory factory = ConnectionFactories.get(
            "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                + POSTGRES.getPassword() + "@" + POSTGRES.getHost()
                + ":" + POSTGRES.getMappedPort(5432) + "/"
                + POSTGRES.getDatabaseName()
        );
        repository = new PostgresPushGoldenCorpusRepository(
            DatabaseClient.create(factory), MAPPER,
            new R2dbcTransactionManager(factory)
        );
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void importsAndReplaysOneCompleteHashOnlyCorpusAtomically() throws Exception {
        PushGoldenCorpusPort.ImportCorpus command = importCommand(
            PROGRAM, "regular", false
        );

        PushGoldenCorpusPort.CorpusImportReceipt first = repository
            .importCorpus(command).block(Duration.ofSeconds(20));
        PushGoldenCorpusPort.CorpusImportReceipt replay = repository
            .importCorpus(command).block(Duration.ofSeconds(20));

        assertThat(first).isNotNull();
        assertThat(first.status()).isEqualTo("IMPORTED");
        assertThat(first.rowCount()).isEqualTo(120);
        assertThat(first.eligibleCount()).isEqualTo(120);
        assertThat(first.pendingNearSourceCount()).isZero();
        assertThat(first.programRevision()).isEqualTo(2);
        assertThat(first.idempotentReplay()).isFalse();
        assertThat(replay).isNotNull();
        assertThat(replay.id()).isEqualTo(first.id());
        assertThat(replay.idempotentReplay()).isTrue();
        assertThat(count("push_quality_golden_corpus_imports", PROGRAM))
            .isEqualTo(1);
        assertThat(count("push_quality_golden_source_items", PROGRAM))
            .isEqualTo(120);
        assertThat(repository.listOverlapCandidates(
            OTHER_PROJECT, PROGRAM, false
        ).collectList().block(Duration.ofSeconds(10))).isEmpty();
    }

    @Test
    void persistsAndResolvesInternalNearMatchWithAppendOnlyReview()
        throws Exception {
        PushGoldenCorpusPort.ImportCorpus command = importCommand(
            REVIEW_PROGRAM, "review", true
        );
        PushGoldenCorpusPort.CorpusImportReceipt receipt = repository
            .importCorpus(command).block(Duration.ofSeconds(20));
        PushGoldenCorpusPort.OverlapCandidate candidate = repository
            .listOverlapCandidates(PROJECT, REVIEW_PROGRAM, true)
            .single().block(Duration.ofSeconds(10));

        assertThat(receipt).isNotNull();
        assertThat(receipt.status()).isEqualTo("NEAR_REVIEW_REQUIRED");
        assertThat(receipt.pendingNearSourceCount()).isEqualTo(1);
        assertThat(candidate).isNotNull();
        assertThat(candidate.candidateScope()).isEqualTo("IMPORT_CORPUS");
        String requestFingerprint = sha256("review-request");
        var snapshot = MAPPER.createObjectNode()
            .put("schemaVersion", "push-quality-golden-near-match-review-v1")
            .put("requestFingerprint", requestFingerprint)
            .put("decision", "ACCEPT_NOT_DUPLICATE");
        PushGoldenCorpusPort.ReviewNearMatch review =
            new PushGoldenCorpusPort.ReviewNearMatch(
                UUID.randomUUID(), UUID.randomUUID(), PROJECT,
                REVIEW_PROGRAM, candidate.id(), 1,
                "ACCEPT_NOT_DUPLICATE",
                "Ручная проверка подтвердила самостоятельный смысл строки.",
                snapshot, requestFingerprint, "golden-curator",
                UUID.randomUUID(), IMPORTED.plusSeconds(60)
            );

        PushGoldenCorpusPort.NearMatchDecision decision = repository
            .reviewNearMatch(review).block(Duration.ofSeconds(20));
        PushGoldenCorpusPort.NearMatchDecision replay = repository
            .reviewNearMatch(review).block(Duration.ofSeconds(20));

        assertThat(decision).isNotNull();
        assertThat(decision.decision()).isEqualTo("ACCEPT_NOT_DUPLICATE");
        assertThat(decision.sourceEligibilityStatus()).isEqualTo("ELIGIBLE");
        assertThat(decision.remainingCandidatesForSource()).isZero();
        assertThat(decision.remainingSourcesForProgram()).isZero();
        assertThat(decision.candidateRevision()).isEqualTo(2);
        assertThat(decision.programRevision()).isEqualTo(3);
        assertThat(replay).isNotNull();
        assertThat(replay.idempotentReplay()).isTrue();
        assertThat(count("push_quality_golden_overlap_reviews", REVIEW_PROGRAM))
            .isEqualTo(1);
    }

    private static PushGoldenCorpusPort.ImportCorpus importCommand(
        UUID programId,
        String discriminator,
        boolean withNearMatch
    ) {
        UUID importId = UUID.nameUUIDFromBytes(
            ("import:" + discriminator).getBytes(StandardCharsets.UTF_8)
        );
        List<PushGoldenCorpusPort.ImportSourceItem> items = new ArrayList<>();
        for (int ordinal = 1; ordinal <= 120; ordinal++) {
            UUID itemId = UUID.nameUUIDFromBytes(
                ("source:" + discriminator + ":" + ordinal)
                    .getBytes(StandardCharsets.UTF_8)
            );
            items.add(new PushGoldenCorpusPort.ImportSourceItem(
                itemId, ordinal, discriminator + "-source-" + ordinal,
                SOURCE_CREATED,
                "pushquality://projects/" + PROJECT + "/golden/"
                    + programId + "/source/" + itemId,
                sha256("content:" + discriminator + ":" + ordinal),
                sha256("normalized:" + discriminator + ":" + ordinal),
                MAPPER.createArrayNode().add("BASE"),
                withNearMatch && ordinal == 2
            ));
        }
        List<PushGoldenCorpusPort.NearMatchCandidate> nearMatches;
        if (withNearMatch) {
            PushGoldenCorpusPort.ImportSourceItem source = items.get(1);
            PushGoldenCorpusPort.ImportSourceItem candidate = items.get(0);
            nearMatches = List.of(new PushGoldenCorpusPort.NearMatchCandidate(
                UUID.nameUUIDFromBytes(
                    ("near:" + discriminator).getBytes(StandardCharsets.UTF_8)
                ),
                source.id(), "IMPORT_CORPUS",
                "golden-source:" + candidate.id(),
                candidate.contentSha256(), 0.91
            ));
        } else {
            nearMatches = List.of();
        }
        var manifest = MAPPER.createObjectNode()
            .put("schemaVersion", "push-quality-golden-import-manifest-v1")
            .put("artifactSha256", sha256("artifact:" + discriminator))
            .put("rowCount", 120)
            .put("nearCandidateCount", nearMatches.size());
        return new PushGoldenCorpusPort.ImportCorpus(
            importId, UUID.nameUUIDFromBytes(
                ("event:" + discriminator).getBytes(StandardCharsets.UTF_8)
            ),
            programId, PROJECT, 1, discriminator + ".csv",
            sha256("artifact:" + discriminator), 10_000,
            SOURCE_CREATED, sha256("request:" + discriminator),
            sha256("idempotency:" + discriminator), "golden-curator",
            UUID.randomUUID(), IMPORTED, manifest, items, nearMatches
        );
    }

    private static void seedFrozenPrograms() throws Exception {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            statement.executeUpdate("""
                INSERT INTO test_case_projects (id, name, status, created_by)
                VALUES
                    ('76020000-0000-4000-8000-000000000001',
                     'V760 corpus project', 'ACTIVE', 'golden-test'),
                    ('76020000-0000-4000-8000-000000000002',
                     'V760 IDOR project', 'ACTIVE', 'golden-test')
                """);
            statement.executeUpdate("""
                INSERT INTO push_evaluation_profiles (
                    id, project_id, name, version, status,
                    profile_schema_version, platform_profile, brand_policy,
                    rules_json, thresholds_json, model_capability_profile,
                    config_fingerprint, created_by
                ) VALUES (
                    '76020000-0000-4000-8000-000000000003',
                    '76020000-0000-4000-8000-000000000001',
                    'V760 Golden profile', 1, 'PUBLISHED',
                    'push-evaluation-profile-v1', '{}', '{}', '{}', '{}', '{}',
                    repeat('a', 64), 'golden-test'
                )
                """);
            statement.executeUpdate("""
                WITH bindings AS MATERIALIZED (
                    SELECT jsonb_agg(jsonb_build_object(
                               'evaluatorCode', definition.evaluator_code,
                               'evaluatorVersionId', version.id,
                               'evaluatorVersion', version.version_number,
                               'definitionDigest', version.content_digest,
                               'executionConfiguration',
                                   version.runtime_configuration_json
                           ) ORDER BY definition.evaluator_code) AS value
                      FROM push_evaluator_template_definitions definition
                      JOIN push_evaluator_template_versions version
                        ON version.id = definition.production_version_id
                       AND version.evaluator_code = definition.evaluator_code
                     WHERE definition.lifecycle_state = 'ACTIVE'
                )
                INSERT INTO push_evaluator_profile_publications (
                    id, project_id, profile_id, profile_version,
                    publication_version, evaluator_bindings_json,
                    execution_plan_digest, published_by, published_at
                ) SELECT '76020000-0000-4000-8000-000000000004',
                         '76020000-0000-4000-8000-000000000001',
                         '76020000-0000-4000-8000-000000000003', 1,
                         'push-evaluator-profile-v1-publication-v1', value,
                         repeat('b', 64), 'golden-test', now()
                    FROM bindings
                """);
            statement.execute("""
                ALTER TABLE push_quality_golden_programs
                    DISABLE TRIGGER trg_push_quality_golden_program_insert
                """);
            statement.execute("""
                ALTER TABLE push_quality_golden_programs
                    DISABLE TRIGGER trg_push_quality_golden_program_event
                """);
            statement.executeUpdate("""
                INSERT INTO push_quality_golden_programs (
                    id, project_id, profile_publication_id, profile_id,
                    profile_version, execution_plan_digest,
                    active_catalog_digest, expected_evaluator_count,
                    status, registry_hash, initial_target_per_evaluator,
                    target_increment, maximum_target_per_evaluator,
                    minimum_oracle_positive, minimum_oracle_negative,
                    minimum_slice_size, minimum_agreement_alpha,
                    maximum_agreement_ci_half_width, source_cutoff_at,
                    overlap_status, aggregate_revision,
                    created_by, created_at, updated_by, updated_at,
                    idempotency_key_hash, request_fingerprint
                ) VALUES
                    ('76020000-0000-4000-8000-000000000010',
                     '76020000-0000-4000-8000-000000000001',
                     '76020000-0000-4000-8000-000000000004',
                     '76020000-0000-4000-8000-000000000003', 1,
                     repeat('b', 64), repeat('c', 64), 1,
                     'REGISTRY_FROZEN', repeat('d', 64), 120, 60, 600,
                     60, 60, 20, 0.8, 0.05,
                     '2026-08-31T20:00:00Z', 'PENDING', 1,
                     'golden-test', '2026-08-31T19:00:00Z',
                     'golden-test', '2026-08-31T19:00:00Z',
                     repeat('1', 64), repeat('2', 64)),
                    ('76020000-0000-4000-8000-000000000020',
                     '76020000-0000-4000-8000-000000000001',
                     '76020000-0000-4000-8000-000000000004',
                     '76020000-0000-4000-8000-000000000003', 1,
                     repeat('b', 64), repeat('e', 64), 1,
                     'REGISTRY_FROZEN', repeat('f', 64), 120, 60, 600,
                     60, 60, 20, 0.8, 0.05,
                     '2026-08-31T20:00:00Z', 'PENDING', 1,
                     'golden-test', '2026-08-31T19:00:00Z',
                     'golden-test', '2026-08-31T19:00:00Z',
                     repeat('3', 64), repeat('4', 64))
                """);
            statement.execute("""
                ALTER TABLE push_quality_golden_programs
                    ENABLE TRIGGER trg_push_quality_golden_program_event
                """);
            statement.execute("""
                ALTER TABLE push_quality_golden_programs
                    ENABLE TRIGGER trg_push_quality_golden_program_insert
                """);
            connection.commit();
            connection.setAutoCommit(true);
        }
    }

    private static int count(String table, UUID programId) throws Exception {
        try (Connection connection = POSTGRES.createConnection("");
             java.sql.PreparedStatement statement = connection.prepareStatement(
                 "SELECT count(*) FROM " + table + " WHERE program_id = ?"
             )) {
            statement.setObject(1, programId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getInt(1);
            }
        }
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
