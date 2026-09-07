package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application
    .PushEvaluatorUsageAttributionPort.SharedCommand;
import com.svedentsov.qa.pushquality.application
    .PushEvaluatorUsageAttributionPort.WriteDisposition;
import io.r2dbc.spi.ConnectionFactories;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.configuration.ClassicConfiguration;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@Tag("push-quality-postgres")
class PushEvaluatorQualityLineageReleaseV753PostgresTest {

    private static final UUID PROJECT = uuid(1);
    private static final UUID PROFILE = uuid(2);
    private static final UUID PUBLICATION = uuid(3);
    private static final UUID POLICY = uuid(4);
    private static final UUID GOLDEN_DATASET = uuid(5);
    private static final UUID GOLDEN_REVISION = uuid(6);
    private static final UUID PRODUCTION_DATASET = uuid(7);
    private static final UUID PRODUCTION_REVISION = uuid(8);
    private static final UUID LEGACY_BATCH = uuid(9);
    private static final UUID LEGACY_COMPARISON = uuid(10);
    private static final UUID LEGACY_DECISION = uuid(11);
    private static final UUID OPERATIONAL_PUBLICATION = uuid(12);

    private static final UUID ADJUDICATED_DATASET = uuid(50);
    private static final UUID ADJUDICATED_REVISION = uuid(51);
    private static final UUID ADJUDICATED_BATCH = uuid(52);
    private static final UUID ADJUDICATED_UNIT = uuid(53);
    private static final UUID NON_ADJUDICATED_DATASET = uuid(54);
    private static final UUID NON_ADJUDICATED_REVISION = uuid(55);
    private static final UUID NON_ADJUDICATED_BATCH = uuid(56);
    private static final UUID NON_ADJUDICATED_UNIT = uuid(57);

    private static final UUID OPERATIONAL_RUN = uuid(20);
    private static final UUID OPERATIONAL_ROW = uuid(21);
    private static final UUID OPERATIONAL_ORIGIN = uuid(22);
    private static final UUID OPERATIONAL_CONTENT = uuid(23);
    private static final UUID OPERATIONAL_EVALUATION = uuid(24);
    private static final UUID OPERATIONAL_BATCH = uuid(25);
    private static final UUID ATTRIBUTION_ATTEMPT = uuid(26);
    private static final UUID UNCONFIRMED_ATTEMPT = uuid(27);
    private static final UUID ALLOCATION_ATTEMPT = uuid(28);
    private static final UUID UNSAFE_HISTORY_ATTEMPT = uuid(29);
    private static final UUID NOT_CONFIGURED_ATTEMPT = uuid(34);
    private static final UUID SHARED_ADAPTER_ATTEMPT = uuid(35);
    private static final UUID ATTRIBUTION_RATE_CARD = uuid(30);
    private static final UUID EXPIRED_RATE_CARD = uuid(31);
    private static final UUID ALLOCATION_BATCH = uuid(32);

    private static final UUID ROTATION_CARD_ONE = uuid(40);
    private static final UUID ROTATION_CARD_TWO = uuid(41);
    private static final UUID ROTATION_OVERLAP = uuid(42);
    private static final UUID UNSAFE_ROTATION_CARD = uuid(43);
    private static final UUID LEGACY_USAGE_CARD = uuid(440);
    private static final UUID LEGACY_USAGE_ROTATION = uuid(441);
    private static final UUID LEGACY_USAGE_FACT = uuid(442);
    private static final UUID LEGACY_USAGE_ATTEMPT = uuid(443);
    private static final UUID NOT_CONFIGURED_USAGE_FACT = uuid(444);
    private static final UUID NOT_CONFIGURED_USAGE_ATTEMPT = uuid(445);
    private static final UUID NOT_CONFIGURED_BACKDATED_CARD = uuid(446);

    private static final UUID DERIVED_PUBLICATION = uuid(60);
    private static final UUID INCOMPATIBLE_PUBLICATION = uuid(61);
    private static final UUID DERIVED_GOLDEN_RUN = uuid(62);
    private static final UUID DERIVED_PRODUCTION_RUN = uuid(63);
    private static final UUID INCOMPATIBLE_RUN = uuid(64);
    private static final UUID DERIVED_GOLDEN_OBSERVATION = uuid(65);
    private static final UUID DERIVED_PRODUCTION_OBSERVATION = uuid(66);
    private static final UUID EXPLORATORY_COMPARISON = uuid(67);
    private static final UUID EXPLORATORY_GOLDEN_SLOT = uuid(68);
    private static final UUID EXPLORATORY_PRODUCTION_SLOT = uuid(69);
    private static final UUID WRONG_CANDIDATE_SLOT = uuid(70);
    private static final UUID INITIAL_BASELINE_SLOT = uuid(71);
    private static final String RUNTIME_DEFINITION_DIGEST = hash(500);
    private static final String INCOMPATIBLE_DEFINITION_DIGEST = hash(501);

    private static final Instant NOW = Instant.parse("2026-08-30T12:00:00Z");
    private static final String ATTRIBUTION_PROVIDER = "AUTHORITATIVE_PROVIDER";
    private static final String ATTRIBUTION_MODEL = "quality-model-v753";
    private static final String NO_RATE_PROVIDER = "NO_RATE_PROVIDER";
    private static final String NO_RATE_MODEL = "no-rate-model-v753";
    private static final String CURRENCY = "USD";
    private static final String ROTATION_PROVIDER = "ROTATION_PROVIDER";
    private static final String ROTATION_MODEL = "rotation-model-v753";

    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16")
                .asCompatibleSubstituteFor("postgres")
        ).withDatabaseName("qa_evaluator_quality_v753_lineage")
            .withUsername("qa").withPassword("qa");

    private static String evaluator;
    private static VersionRef versionOne;
    private static VersionRef versionTwo;
    private static VersionRef allocationVersionTwo;
    private static VersionRef allocationVersionThree;

    private record VersionRef(
        String code,
        UUID id,
        int number,
        String digest,
        String author,
        String runtimeConfiguration
    ) {
    }

    @BeforeAll
    static void prepare() throws SQLException {
        POSTGRES.start();
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }

        Flyway flyway = Flyway.configure()
            .dataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
                POSTGRES.getPassword()
            )
            .locations("classpath:db/migration")
            .load();

        migrateCatalogToV751(flyway);
        resolveEvaluatorVersions();
        seedLegacyApprovalBeforeV752();
        Flyway throughV755 = migrateTo(flyway, "755");
        PushQualityMigrationTestSupport.assertRepeatIsNoOp(throughV755);

        attestLegacyGoldenClean();
        seedOperationalAttributionAuthority();
        seedAnnotationPublicationFixture();
        seedExactRunDefinitionDigestFixture();
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @Test
    void fencedRateCardRotationClosesOnlyTheOpenCardAndProtectsHistory()
        throws SQLException {
        assertThat(rotateRateCard(
            ROTATION_CARD_ONE, ROTATION_PROVIDER, ROTATION_MODEL,
            "2026-01-01T00:00:00Z", 'a'
        )).isEqualTo(ROTATION_CARD_ONE);
        assertThat(rotateRateCard(
            ROTATION_CARD_ONE, ROTATION_PROVIDER, ROTATION_MODEL,
            "2026-01-01T00:00:00Z", 'a'
        )).isEqualTo(ROTATION_CARD_ONE);
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_quality_rate_card_versions
             WHERE provider = '%s' AND model = '%s'
            """.formatted(ROTATION_PROVIDER, ROTATION_MODEL))).isOne();

        assertSqlRejected("""
            UPDATE push_evaluator_quality_rate_card_versions
               SET effective_until = '2026-02-01T00:00:00Z'
             WHERE id = '%s'
            """.formatted(ROTATION_CARD_ONE), "outside fenced rotation");

        assertThat(rotateRateCard(
            ROTATION_CARD_TWO, ROTATION_PROVIDER, ROTATION_MODEL,
            "2026-02-01T00:00:00Z", 'b'
        )).isEqualTo(ROTATION_CARD_TWO);
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_quality_rate_card_versions
             WHERE id = '%s'
               AND effective_until = TIMESTAMPTZ '2026-02-01T00:00:00Z'
            """.formatted(ROTATION_CARD_ONE))).isOne();
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_quality_rate_card_versions
             WHERE id = '%s' AND effective_until IS NULL
            """.formatted(ROTATION_CARD_TWO))).isOne();

        assertSqlRejected("""
            INSERT INTO push_evaluator_quality_rate_card_versions (
                id, provider, model, currency, input_token_rate,
                output_token_rate, effective_from, effective_until,
                content_hash, created_by, created_at
            ) VALUES (
                '%s', '%s', '%s', 'USD', 1, 2,
                '2026-01-15T00:00:00Z', '2026-02-15T00:00:00Z',
                repeat('c', 64), 'qa-rate-owner', '%s'
            )
            """.formatted(
            ROTATION_OVERLAP, ROTATION_PROVIDER, ROTATION_MODEL, NOW
        ), "intervals overlap");

        Throwable unsafeHistory = catchThrowable(() -> rotateRateCard(
            UNSAFE_ROTATION_CARD, ATTRIBUTION_PROVIDER, ATTRIBUTION_MODEL,
            "2026-08-01T00:00:00Z", 'd'
        ));
        assertThat(rootMessage(unsafeHistory))
            .contains("would invalidate attributed history");
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_quality_rate_card_versions
             WHERE id = '%s'
            """.formatted(UNSAFE_ROTATION_CARD))).isZero();
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_quality_rate_card_versions
             WHERE id = '%s' AND effective_until IS NULL
            """.formatted(ATTRIBUTION_RATE_CARD))).isOne();

        assertThat(rotateRateCard(
            LEGACY_USAGE_CARD, "LEGACY_USAGE_PROVIDER", "legacy-model",
            "2026-01-01T00:00:00Z", 'e'
        )).isEqualTo(LEGACY_USAGE_CARD);
        withStatement(statement -> statement.executeUpdate(
            legacyUsageFactSql(
                LEGACY_USAGE_FACT, LEGACY_USAGE_ATTEMPT, "EXACT",
                "LEGACY_USAGE_PROVIDER", "legacy-model", LEGACY_USAGE_CARD,
                "2026-03-01T00:00:00Z"
            )
        ));
        Throwable legacyUsageClose = catchThrowable(() -> rotateRateCard(
            LEGACY_USAGE_ROTATION, "LEGACY_USAGE_PROVIDER", "legacy-model",
            "2026-02-01T00:00:00Z", 'f'
        ));
        assertThat(rootMessage(legacyUsageClose))
            .contains("would invalidate attributed history");
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_quality_rate_card_versions
             WHERE id = '%s' AND effective_until IS NULL
            """.formatted(LEGACY_USAGE_CARD))).isOne();
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_quality_rate_card_versions
             WHERE id = '%s'
            """.formatted(LEGACY_USAGE_ROTATION))).isZero();

        withStatement(statement -> statement.executeUpdate(
            legacyUsageFactSql(
                NOT_CONFIGURED_USAGE_FACT, NOT_CONFIGURED_USAGE_ATTEMPT,
                "NOT_CONFIGURED", "UNPRICED_PROVIDER", "unpriced-model",
                null, "2026-03-01T00:00:00Z"
            )
        ));
        Throwable rewrittenNotConfigured = catchThrowable(() ->
            rotateRateCard(
                NOT_CONFIGURED_BACKDATED_CARD, "UNPRICED_PROVIDER",
                "unpriced-model", "2026-01-01T00:00:00Z", '0'
            )
        );
        assertThat(rootMessage(rewrittenNotConfigured))
            .contains("would rewrite NOT_CONFIGURED history");
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_quality_rate_card_versions
             WHERE id = '%s'
            """.formatted(NOT_CONFIGURED_BACKDATED_CARD))).isZero();
    }

    @Test
    void exactAttemptAttributionRequiresExchangePublicationAndRateCardLineage()
        throws SQLException {
        assertThat(booleanScalar("""
            SELECT exchange.token_usage_confirmed
                   AND exchange.input_tokens = 100
                   AND exchange.output_tokens = 20
                   AND member.allocation_method = 'SINGLE'
                   AND member.allocation_fraction = 1
                   AND member.evaluator_version_id = '%s'
              FROM push_semantic_llm_exchanges exchange
              JOIN push_evaluator_quality_attempt_members member
                ON member.project_id = exchange.project_id
               AND member.run_id = exchange.run_id
               AND member.attempt_id = exchange.attempt_id
              JOIN push_semantic_stage_attempts attempt
                ON attempt.id = exchange.attempt_id
              JOIN push_evaluation_runs run
                ON run.id = attempt.run_id
              JOIN push_evaluator_profile_publications publication
                ON publication.project_id = run.project_id
               AND publication.profile_id = run.profile_id
               AND publication.profile_version = run.profile_version
             CROSS JOIN LATERAL jsonb_array_elements(
                 publication.evaluator_bindings_json
             ) binding
             WHERE exchange.attempt_id = '%s'
               AND binding ->> 'evaluatorVersionId' = '%s'
               AND binding ->> 'taskType' = attempt.semantic_task_type
            """.formatted(
            versionOne.id(), ATTRIBUTION_ATTEMPT, versionOne.id()
        )))
            .as("pre-call membership and confirmed usage survive connection recovery")
            .isTrue();
        assertThat(booleanScalar("""
            SELECT NOT token_usage_confirmed
                   AND input_tokens IS NULL
                   AND output_tokens IS NULL
              FROM push_semantic_llm_exchanges
             WHERE attempt_id = '%s'
            """.formatted(UNCONFIRMED_ATTEMPT))).isTrue();
        assertSqlRejected("""
            UPDATE push_semantic_llm_exchanges
               SET input_tokens = NULL
             WHERE attempt_id = '%s'
            """.formatted(ATTRIBUTION_ATTEMPT),
            "ck_push_semantic_llm_exchange_tokens_v753");
        assertSqlRejected("""
            UPDATE push_semantic_llm_exchanges
               SET input_tokens = 1
             WHERE attempt_id = '%s'
            """.formatted(UNCONFIRMED_ATTEMPT),
            "ck_push_semantic_llm_exchange_tokens_v753");

        assertSqlRejected(attributionSql(
            UNCONFIRMED_ATTEMPT, versionOne.id(), ATTRIBUTION_PROVIDER,
            ATTRIBUTION_MODEL, ATTRIBUTION_RATE_CARD, "EXACT"
        ), "does not match authoritative usage and rate card");
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            assertThat(statement.executeUpdate(unavailableAttributionSql()))
                .isOne();
            assertThat(statement.executeUpdate(
                unavailableAttributionSql() + " ON CONFLICT DO NOTHING"
            )).isZero();
        }
        assertThat(scalar("""
            SELECT count(*)
             FROM push_evaluator_quality_attempt_attributions
             WHERE attempt_id = '%s'
               AND attribution_status = 'UNAVAILABLE'
               AND rate_card_version_id IS NULL
            """.formatted(UNCONFIRMED_ATTEMPT))).isOne();

        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            assertThat(statement.executeUpdate(attributionSql(
                NOT_CONFIGURED_ATTEMPT, versionOne.id(), NO_RATE_PROVIDER,
                NO_RATE_MODEL, null, "NOT_CONFIGURED"
            ))).isOne();
            assertThat(statement.executeUpdate(attributionSql(
                NOT_CONFIGURED_ATTEMPT, versionOne.id(), NO_RATE_PROVIDER,
                NO_RATE_MODEL, null, "NOT_CONFIGURED"
            ) + " ON CONFLICT DO NOTHING")).isZero();
        }
        assertThat(booleanScalar("""
            SELECT attribution.attribution_status = 'NOT_CONFIGURED'
                   AND attribution.rate_card_version_id IS NULL
                   AND exchange.token_usage_confirmed
              FROM push_evaluator_quality_attempt_attributions attribution
              JOIN push_semantic_llm_exchanges exchange
                ON exchange.attempt_id = attribution.attempt_id
             WHERE attribution.attempt_id = '%s'
            """.formatted(NOT_CONFIGURED_ATTEMPT))).isTrue();

        assertSqlRejected(attributionSql(
            ATTRIBUTION_ATTEMPT, versionOne.id(), "OTHER_PROVIDER",
            ATTRIBUTION_MODEL, ATTRIBUTION_RATE_CARD, "EXACT"
        ), "lacks exchange-backed membership authority");
        assertSqlRejected(attributionSql(
            ATTRIBUTION_ATTEMPT, versionOne.id(), ATTRIBUTION_PROVIDER,
            "other-model", ATTRIBUTION_RATE_CARD, "EXACT"
        ), "lacks exchange-backed membership authority");
        assertSqlRejected(attributionSql(
            ATTRIBUTION_ATTEMPT, versionOne.id(), ATTRIBUTION_PROVIDER,
            ATTRIBUTION_MODEL, EXPIRED_RATE_CARD, "EXACT"
        ), "does not match authoritative usage and rate card");

        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            assertThat(statement.executeUpdate(attributionSql(
                ATTRIBUTION_ATTEMPT, versionOne.id(), ATTRIBUTION_PROVIDER,
                ATTRIBUTION_MODEL, ATTRIBUTION_RATE_CARD, "EXACT"
            ))).isOne();
            assertThat(statement.executeUpdate(attributionSql(
                ATTRIBUTION_ATTEMPT, versionOne.id(), ATTRIBUTION_PROVIDER,
                ATTRIBUTION_MODEL, ATTRIBUTION_RATE_CARD, "EXACT"
            ) + " ON CONFLICT DO NOTHING")).isZero();
        }
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_quality_attempt_attributions
             WHERE attempt_id = '%s'
               AND evaluator_version_id = '%s'
               AND attribution_status = 'EXACT'
            """.formatted(ATTRIBUTION_ATTEMPT, versionOne.id()))).isOne();

        assertSqlRejected(attributionSql(
            ATTRIBUTION_ATTEMPT, versionTwo.id(), ATTRIBUTION_PROVIDER,
            ATTRIBUTION_MODEL, ATTRIBUTION_RATE_CARD, "EXACT"
        ), "lacks exchange-backed membership authority");
    }

    @Test
    void forwardCompatibleAllocatedAttributionInvariantIsAtomicAndNotProductionReachability()
        throws SQLException {
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_profile_publications publication
             CROSS JOIN LATERAL jsonb_array_elements(
                 publication.evaluator_bindings_json
             ) binding
             WHERE publication.id = '%s'
               AND binding ->> 'taskType' = 'CLAIM_EXTRACT'
            """.formatted(OPERATIONAL_PUBLICATION)))
            .as("forward-compatible DB fixture; production calls one evaluator")
            .isEqualTo(3);
        assertSqlRejected(
            sharedSemanticExchangeSql(),
            "requires complete pre-call evaluator membership"
        );

        Throwable incompleteMembership = catchThrowable(() -> {
            try (Connection connection = connection();
                 Statement statement = connection.createStatement()) {
                connection.setAutoCommit(false);
                statement.executeUpdate(singleAllocationMemberSql());
                connection.commit();
            }
        });
        assertThat(rootMessage(incompleteMembership))
            .contains("membership must use one method and sum to one");
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_quality_attempt_members
             WHERE attempt_id = '%s'
            """.formatted(ALLOCATION_ATTEMPT))).isZero();

        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            assertThat(statement.executeUpdate(allocationMembersSql()))
                .isEqualTo(3);
            connection.commit();
        }
        assertThat(booleanScalar("""
            SELECT sum(allocation_fraction) = 1
               AND count(*) FILTER (
                       WHERE allocation_fraction = 0.3333333333333333
                   ) = 2
               AND (
                   SELECT allocation_fraction
                     FROM push_evaluator_quality_attempt_members tail
                    WHERE tail.attempt_id = '%s'
                    ORDER BY evaluator_version_id DESC
                    LIMIT 1
               ) = 0.3333333333333334
              FROM push_evaluator_quality_attempt_members
             WHERE attempt_id = '%s'
            """.formatted(ALLOCATION_ATTEMPT, ALLOCATION_ATTEMPT)))
            .as("N=3 deterministic remainder must close the exact unit sum")
            .isTrue();
        withStatement(statement ->
            statement.executeUpdate(sharedSemanticExchangeSql())
        );

        assertSqlRejected(attributionSql(
            ALLOCATION_ATTEMPT, versionOne.id(), ATTRIBUTION_PROVIDER,
            ATTRIBUTION_MODEL, ATTRIBUTION_RATE_CARD, "EXACT"
        ), "does not match authoritative usage and rate card");

        Throwable incompleteAllocation = catchThrowable(() -> {
            try (Connection connection = connection();
                 Statement statement = connection.createStatement()) {
                connection.setAutoCommit(false);
                statement.executeUpdate(attributionSql(
                    ALLOCATION_ATTEMPT, versionOne.id(), ATTRIBUTION_PROVIDER,
                    ATTRIBUTION_MODEL, ATTRIBUTION_RATE_CARD,
                    "ALLOCATED"
                ));
                connection.commit();
            }
        });
        assertThat(rootMessage(incompleteAllocation))
            .contains("must cover every reserved member atomically");
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_quality_attempt_attributions
             WHERE attempt_id = '%s'
            """.formatted(ALLOCATION_ATTEMPT))).isZero();

        try (Connection connection = connection();
            Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            assertThat(statement.executeUpdate(allocationAttributionSql()))
                .isEqualTo(3);
            connection.commit();
        }
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            assertThat(statement.executeUpdate(
                allocationAttributionSql() + " ON CONFLICT DO NOTHING"
            )).isZero();
        }
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_quality_attempt_attributions
             WHERE attempt_id = '%s'
               AND attribution_status = 'ALLOCATED'
            """.formatted(ALLOCATION_ATTEMPT))).isEqualTo(3);
        assertThat(booleanScalar("""
            SELECT count(*) = 3
                   AND sum(member.allocation_fraction) = 1
              FROM push_evaluator_quality_attempt_attributions attribution
              JOIN push_evaluator_quality_attempt_members member
                USING (
                    project_id, run_id, attempt_id, evaluator_version_id
                )
             WHERE attribution.attempt_id = '%s'
               AND attribution.attribution_status = 'ALLOCATED'
            """.formatted(ALLOCATION_ATTEMPT)))
            .as("durable read aggregation reuses authoritative membership")
            .isTrue();
    }

    @Test
    void adapterReservesAndRecordsRealSharedConfigurableCallFromPublication()
        throws Exception {
        verifySharedConfigurableCall(false);
    }

    static void verifyCurrentHeadSharedConfigurableCall() throws Exception {
        try {
            prepare();
            Flyway head = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration").load();
            PushQualityMigrationTestSupport.migrateAllPending(head);
            PushQualityMigrationTestSupport.assertRepeatIsNoOp(head);
            new PushEvaluatorQualityLineageReleaseV753PostgresTest().verifySharedConfigurableCall(true);
        } finally {
            stop();
        }
    }

    private void verifySharedConfigurableCall(boolean currentHead) throws Exception {
        // Explicit V755 baseline + additive V788 compatibility; not a full-head runtime claim.
        if (!currentHead) {
            String subjectMigration=java.nio.file.Files.readString(java.nio.file.Path.of(
                "src/main/resources/db/migration/V788__Persist_exact_evaluator_attempt_subjects_and_results.sql"));
            withStatement(statement -> statement.execute(subjectMigration));
        }
        PostgresPushEvaluatorUsageAttributionAdapter usage =
            new PostgresPushEvaluatorUsageAttributionAdapter(
                DatabaseClient.create(ConnectionFactories.get(r2dbcUrl())),
                CURRENCY
            );
        SharedCommand command = new SharedCommand(
            PROJECT, OPERATIONAL_RUN, OPERATIONAL_BATCH,
            SHARED_ADAPTER_ATTEMPT,
            List.of(versionOne.code(), allocationVersionTwo.code())
        );

        assertSqlRejected(
            sharedConfigurableExchangeSql(),
            "requires complete pre-call evaluator membership"
        );

        reactor.core.publisher.Flux.range(0, 16)
            .flatMap(index -> usage.reserveSharedCall(command), 16)
            .then().block(java.time.Duration.ofSeconds(30));
        usage.reserveSharedCall(new SharedCommand(
            PROJECT, OPERATIONAL_RUN, OPERATIONAL_BATCH,
            SHARED_ADAPTER_ATTEMPT,
            List.of(allocationVersionTwo.code(), versionOne.code())
        )).block();

        var subjectDatabase=DatabaseClient.create(ConnectionFactories.get(r2dbcUrl()));
        var subjects=new PostgresPushEvaluatorAttemptLineageAdapter(subjectDatabase,
            new com.fasterxml.jackson.databind.ObjectMapper(),
            new org.springframework.r2dbc.connection.R2dbcTransactionManager(subjectDatabase.getConnectionFactory()));
        var subjectCommand=new com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptLineagePort.Reservation(
            PROJECT,OPERATIONAL_RUN,OPERATIONAL_BATCH,SHARED_ADAPTER_ATTEMPT,List.of(
                new com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptLineagePort.Subject(
                    OPERATIONAL_EVALUATION,versionOne.code(),"first-member",hash(950)),
                new com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptLineagePort.Subject(
                    OPERATIONAL_EVALUATION,allocationVersionTwo.code(),"second-member",hash(950))));
        subjects.reserve(subjectCommand).block();

        assertThat(booleanScalar("""
            SELECT count(*) = 2
                   AND count(*) FILTER (
                       WHERE allocation_method
                           = 'EQUAL_BY_BOUND_EVALUATOR_V1'
                         AND allocation_fraction = 0.5
                   ) = 2
                   AND sum(allocation_fraction) = 1
                   AND array_agg(
                       evaluator_version_id ORDER BY evaluator_version_id
                   ) = (
                       SELECT array_agg(expected_id ORDER BY expected_id)
                         FROM unnest(ARRAY[
                             '%s'::UUID, '%s'::UUID
                         ]) expected(expected_id)
                   )
              FROM push_evaluator_quality_attempt_members
             WHERE project_id = '%s'
               AND run_id = '%s'
               AND attempt_id = '%s'
            """.formatted(
            versionOne.id(), allocationVersionTwo.id(),
            PROJECT, OPERATIONAL_RUN, SHARED_ADAPTER_ATTEMPT
        ))).isTrue();

        assertThat(rootMessage(catchThrowable(() ->
            usage.reserveSharedCall(new SharedCommand(
                PROJECT, OPERATIONAL_RUN, OPERATIONAL_BATCH,
                SHARED_ADAPTER_ATTEMPT,
                List.of(versionOne.code(), allocationVersionThree.code())
            )).block()
        ))).contains("replay does not match immutable membership");
        assertSqlRejected("""
            UPDATE push_evaluator_quality_attempt_members
               SET allocation_fraction = 0.4
             WHERE attempt_id = '%s'
            """.formatted(SHARED_ADAPTER_ATTEMPT), "append-only");

        withStatement(statement ->
            statement.executeUpdate(sharedConfigurableExchangeSql())
        );

        var concurrentWrites = reactor.core.publisher.Flux.range(0, 16)
            .flatMap(index -> usage.recordSharedCall(command), 16)
            .collectList().block(java.time.Duration.ofSeconds(30));
        assertThat(concurrentWrites).hasSize(16);
        assertThat(concurrentWrites.stream().filter(value -> value.disposition() == WriteDisposition.STORED).count())
            .as("one physical shared call is accounted once across concurrent writers").isEqualTo(1);
        assertThat(concurrentWrites.stream().filter(value -> value.disposition() == WriteDisposition.REPLAYED).count())
            .isEqualTo(15);
        var stored = concurrentWrites.stream().filter(value -> value.disposition() == WriteDisposition.STORED).findFirst().orElseThrow();
        var replayed = usage.recordSharedCall(command).block();
        subjects.reserve(subjectCommand).block();
        assertThat(stored).isNotNull();
        assertThat(stored.disposition()).isEqualTo(WriteDisposition.STORED);
        assertThat(stored.tokenUsageConfirmed()).isTrue();
        assertThat(stored.inputTokens()).isEqualTo(100);
        assertThat(stored.outputTokens()).isEqualTo(20);
        assertThat(replayed).isNotNull();
        assertThat(replayed.disposition())
            .isEqualTo(WriteDisposition.REPLAYED);
        assertThat(replayed.inputTokens()).isEqualTo(100);
        assertThat(replayed.outputTokens()).isEqualTo(20);
        assertThat(rootMessage(catchThrowable(() ->
            usage.recordSharedCall(new SharedCommand(
                PROJECT, OPERATIONAL_RUN, OPERATIONAL_BATCH,
                SHARED_ADAPTER_ATTEMPT,
                List.of(versionOne.code(), allocationVersionThree.code())
            )).block()
        ))).contains("does not match immutable reserved membership");

        assertThat(booleanScalar("""
            SELECT count(*) = 2
                   AND count(*) FILTER (
                       WHERE attribution.attribution_status = 'ALLOCATED'
                         AND attribution.rate_card_version_id = '%s'
                         AND attribution.provider = '%s'
                         AND attribution.model = '%s'
                   ) = 2
                   AND sum(member.allocation_fraction) = 1
              FROM push_evaluator_quality_attempt_attributions attribution
              JOIN push_evaluator_quality_attempt_members member
                USING (
                    project_id, run_id, attempt_id, evaluator_version_id
                )
             WHERE attribution.attempt_id = '%s'
            """.formatted(
            ATTRIBUTION_RATE_CARD, ATTRIBUTION_PROVIDER,
            ATTRIBUTION_MODEL, SHARED_ADAPTER_ATTEMPT
        ))).isTrue();
        assertThat(booleanScalar("""
            SELECT count(DISTINCT exchange.attempt_id)=1
                AND sum(exchange.input_tokens*member.allocation_fraction)=max(exchange.input_tokens)
                AND sum(exchange.output_tokens*member.allocation_fraction)=max(exchange.output_tokens)
                AND min(jsonb_array_length(subjects.subjects_json))=2
            FROM push_semantic_llm_exchanges exchange
            JOIN push_evaluator_quality_attempt_members member ON member.project_id=exchange.project_id
                AND member.run_id=exchange.run_id AND member.attempt_id=exchange.attempt_id
            JOIN push_evaluator_quality_attempt_subjects subjects ON subjects.project_id=exchange.project_id
                AND subjects.run_id=exchange.run_id AND subjects.attempt_id=exchange.attempt_id
            WHERE exchange.attempt_id='%s'
            """.formatted(SHARED_ADAPTER_ATTEMPT))).isTrue();
        if (currentHead) {
            var history = new PostgresPushEvaluatorExecutionHistoryRepository(subjectDatabase,
                new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules());
            var first = history.findAttemptLineage(PROJECT, OPERATIONAL_RUN, versionOne.id())
                .filter(value -> value.attemptId().equals(SHARED_ADAPTER_ATTEMPT)).collectList().block();
            var second = history.findAttemptLineage(PROJECT, OPERATIONAL_RUN, allocationVersionTwo.id())
                .filter(value -> value.attemptId().equals(SHARED_ADAPTER_ATTEMPT)).collectList().block();
            assertThat(first).singleElement().satisfies(value -> {
                assertThat(value.members()).extracting(member -> member.evaluatorVersionId())
                    .containsExactlyInAnyOrder(versionOne.id(), allocationVersionTwo.id());
                assertThat(value.subjects()).extracting(subject -> subject.itemRef())
                    .containsExactlyInAnyOrder("first-member", "second-member");
                assertThat(value.subjects()).allSatisfy(subject ->
                    assertThat(subject.rowEvaluationId()).isEqualTo(OPERATIONAL_EVALUATION));
                assertThat(value.rowResultLineageStatus()).isEqualTo("SUBJECTS_RECORDED");
                assertThat(value.stageResultId()).isNull();
            });
            assertThat(second).isEqualTo(first);
            assertThat(history.findAttemptLineage(UUID.randomUUID(), OPERATIONAL_RUN, versionOne.id())
                .collectList().block()).isEmpty();
        }
    }

    @Test
    void exactRunDefinitionDigestCanDifferFromImmutableTemplateDigest()
        throws SQLException {
        assertThat(RUNTIME_DEFINITION_DIGEST)
            .isNotEqualTo(versionOne.digest());
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_quality_comparison_run_slots
             WHERE comparison_id = '%s'
               AND status = 'RESERVED'
               AND test_run_id IS NULL
            """.formatted(EXPLORATORY_COMPARISON))).isEqualTo(2);

        assertSqlRejected(reservedExactSlotSql(
            WRONG_CANDIDATE_SLOT, "GOLDEN", "CANDIDATE",
            GOLDEN_DATASET, GOLDEN_REVISION, versionTwo, 876
        ), "Candidate slot does not match immutable comparison lineage");
        assertSqlRejected(reservedExactSlotSql(
            INITIAL_BASELINE_SLOT, "GOLDEN", "BASELINE",
            GOLDEN_DATASET, GOLDEN_REVISION, versionOne, 877
        ), "Baseline slot does not match immutable comparison lineage");

        assertSqlRejected("""
            UPDATE push_evaluator_quality_comparison_run_slots
               SET status = 'QUEUED', test_run_id = '%s',
                   aggregate_revision = 2,
                   updated_at = '2026-08-30T13:01:00Z'
             WHERE id = '%s'
            """.formatted(INCOMPATIBLE_RUN, EXPLORATORY_GOLDEN_SLOT),
            "publication derivation is not exact");
        assertThat(text("""
            SELECT status
              FROM push_evaluator_quality_comparison_run_slots
             WHERE id = '%s'
            """.formatted(EXPLORATORY_GOLDEN_SLOT))).isEqualTo("RESERVED");

        bindSlotThroughCompleted(
            EXPLORATORY_GOLDEN_SLOT, DERIVED_GOLDEN_RUN
        );
        bindSlotThroughCompleted(
            EXPLORATORY_PRODUCTION_SLOT, DERIVED_PRODUCTION_RUN
        );
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            advanceComparison(
                statement, EXPLORATORY_COMPARISON,
                "EVIDENCE_RUNS_QUEUED", 2,
                "2026-08-30T13:03:10Z"
            );
            advanceComparison(
                statement, EXPLORATORY_COMPARISON,
                "EVIDENCE_RUNNING", 3,
                "2026-08-30T13:03:20Z"
            );
            advanceComparison(
                statement, EXPLORATORY_COMPARISON,
                "OBSERVATIONS_PROJECTING", 4,
                "2026-08-30T13:03:30Z"
            );
            advanceComparison(
                statement, EXPLORATORY_COMPARISON,
                "CALCULATING", 5,
                "2026-08-30T13:03:40Z"
            );
            assertThat(statement.executeUpdate("""
                UPDATE push_evaluator_quality_comparisons
                   SET status = 'READY', content_hash = '%s',
                       metric_snapshot_hash = '%s',
                       recommendation = 'INITIAL_BASELINE_READY',
                       recommendation_reasons = '[]', aggregate_revision = 6,
                       updated_at = '2026-08-30T13:04:00Z',
                       ready_at = '2026-08-30T13:04:00Z'
                 WHERE id = '%s'
                """.formatted(
                hash(630), hash(631), EXPLORATORY_COMPARISON
            ))).isOne();
        }
        assertThat(text("""
            SELECT status
              FROM push_evaluator_quality_comparisons
             WHERE id = '%s'
            """.formatted(EXPLORATORY_COMPARISON))).isEqualTo("READY");
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_quality_comparison_run_slots slot
              JOIN push_quality_dataset_test_runs run
                ON run.id = slot.test_run_id
              JOIN push_evaluator_profile_publications publication
                ON publication.id = run.profile_publication_id
              JOIN push_quality_dataset_test_run_bindings binding
                ON binding.run_id = run.id
               AND binding.evaluator_code = slot.evaluator_code
             CROSS JOIN LATERAL jsonb_array_elements(
                  publication.evaluator_bindings_json
             ) actual_binding
             WHERE slot.comparison_id = '%s'
               AND slot.artifact_digest = '%s'
               AND binding.artifact_digest = '%s'
               AND actual_binding ->> 'definitionDigest'
                   = binding.artifact_digest
            """.formatted(
            EXPLORATORY_COMPARISON, versionOne.digest(),
            RUNTIME_DEFINITION_DIGEST
        ))).isEqualTo(2);

        assertThat(booleanScalar("""
            SELECT push_evaluator_quality_comparison_release_eligible(
                '%s', '%s', '%s'
            )
            """.formatted(PROJECT, evaluator, EXPLORATORY_COMPARISON)))
            .isFalse();
        assertSqlRejected("""
            INSERT INTO push_evaluator_quality_decisions (
                id, comparison_id, project_id, evaluator_code, verdict,
                decision_subtype, actor_id, recommendation_snapshot,
                comparison_content_hash, aggregate_revision,
                baseline_head_revision, idempotency_key_hash,
                correlation_id, decided_at
            ) VALUES (
                '%s', '%s', '%s', '%s', 'APPROVED', 'INITIAL_BASELINE',
                'exploratory-qa-lead', 'INITIAL_BASELINE_READY', '%s', 6, 1,
                '%s', '%s', '2026-08-30T13:05:00Z'
            )
            """.formatted(
            uuid(632), EXPLORATORY_COMPARISON, PROJECT, evaluator,
            hash(630), hash(632), uuid(633)
        ), "Exploratory comparison cannot be approved");
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_quality_decisions
             WHERE comparison_id = '%s'
            """.formatted(EXPLORATORY_COMPARISON))).isZero();
        assertThat(text("""
            SELECT approved_decision_id::TEXT
              FROM push_evaluator_quality_baseline_heads
             WHERE project_id = '%s' AND evaluator_code = '%s'
            """.formatted(PROJECT, evaluator)))
            .isEqualTo(LEGACY_DECISION.toString());
    }

    @Test
    void annotationPublicationRequiresEverySelectedUnitToBeAdjudicated()
        throws SQLException {
        assertSqlRejected("""
            UPDATE push_quality_annotation_batches
               SET status = 'READY_TO_PUBLISH', aggregate_revision = 2,
                   updated_at = '2026-08-30T13:10:00Z'
             WHERE id = '%s'
            """.formatted(NON_ADJUDICATED_BATCH),
            "requires a complete adjudicated oracle");
        assertThat(text("""
            SELECT status
              FROM push_quality_annotation_batches
             WHERE id = '%s'
            """.formatted(NON_ADJUDICATED_BATCH))).isEqualTo("LABELING");

        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            assertThat(statement.executeUpdate("""
                UPDATE push_quality_annotation_batches
                   SET status = 'READY_TO_PUBLISH', aggregate_revision = 2,
                       updated_at = '2026-08-30T13:10:00Z'
                 WHERE id = '%s'
                """.formatted(ADJUDICATED_BATCH))).isOne();
            assertThat(statement.executeUpdate("""
                UPDATE push_quality_annotation_batches
                   SET status = 'PUBLISHED', published_dataset_id = '%s',
                       published_revision_id = '%s', aggregate_revision = 3,
                       updated_at = '2026-08-30T13:11:00Z'
                 WHERE id = '%s'
                """.formatted(
                ADJUDICATED_DATASET, ADJUDICATED_REVISION,
                ADJUDICATED_BATCH
            ))).isOne();
        }
        assertThat(scalar("""
            SELECT count(*)
              FROM push_quality_annotation_batches batch
              JOIN push_quality_annotation_units unit
                ON unit.batch_id = batch.id
               AND unit.project_id = batch.project_id
              JOIN push_quality_dataset_revision_items revision_item
                ON revision_item.revision_id = batch.published_revision_id
               AND revision_item.item_id = unit.id
             WHERE batch.id = '%s'
               AND batch.status = 'PUBLISHED'
               AND batch.selected_size = batch.adjudicated_size
               AND unit.assignment_state = 'ADJUDICATED'
            """.formatted(ADJUDICATED_BATCH))).isOne();
    }

    @Test
    void eligibleApprovalViewMasksLegacyApprovalWithoutReadyPilotAuthority()
        throws SQLException {
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_quality_decisions
             WHERE id = '%s' AND verdict = 'APPROVED'
            """.formatted(LEGACY_DECISION))).isOne();
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_quality_comparison_slices golden
              JOIN push_evaluator_quality_dataset_revision_evidence revision
                ON revision.id = golden.dataset_revision_id
               AND revision.project_id = golden.project_id
               AND revision.dataset_id = golden.dataset_id
              JOIN push_evaluator_quality_comparison_slices production
                ON production.comparison_id = golden.comparison_id
               AND production.source_type = 'PRODUCTION'
              JOIN push_quality_annotation_batches batch
                ON batch.project_id = production.project_id
               AND batch.evaluator_code = production.evaluator_code
               AND batch.published_dataset_id = production.dataset_id
               AND batch.published_revision_id = production.dataset_revision_id
              JOIN push_quality_dataset_revisions production_revision
                ON production_revision.id = batch.published_revision_id
               AND production_revision.dataset_id = batch.published_dataset_id
              JOIN push_quality_datasets production_dataset
                ON production_dataset.id = production_revision.dataset_id
               AND production_dataset.project_id = production_revision.project_id
             WHERE golden.comparison_id = '%s'
               AND golden.source_type = 'GOLDEN'
               AND revision.purpose = 'HELD_OUT'
               AND revision.contamination_status = 'CLEAN'
               AND batch.status = 'PUBLISHED'
               AND batch.source_type = 'PRODUCTION_MONITORING'
               AND production_revision.purpose = 'PRODUCTION_MONITORING'
               AND production_dataset.purpose = 'PRODUCTION_MONITORING'
               AND batch.pilot_snapshot_id IS NULL
            """.formatted(LEGACY_COMPARISON))).isOne();
        assertThat(booleanScalar("""
            SELECT push_evaluator_quality_comparison_release_eligible(
                '%s', '%s', '%s'
            )
            """.formatted(PROJECT, evaluator, LEGACY_COMPARISON))).isFalse();
        assertThat(scalar("""
            SELECT count(*)
              FROM push_evaluator_quality_eligible_approvals
             WHERE decision_id = '%s'
            """.formatted(LEGACY_DECISION))).isZero();

        String definition = text("""
            SELECT pg_get_functiondef(
                'push_evaluator_quality_comparison_release_eligible(
                    uuid,character varying,uuid
                )'::regprocedure
            )
            """).toUpperCase();
        assertThat(definition)
            .contains("PRODUCTION_REVISION.PURPOSE = 'PRODUCTION_MONITORING'")
            .contains("PRODUCTION_DATASET.PURPOSE = 'PRODUCTION_MONITORING'")
            .contains("BATCH.PUBLISHED_REVISION_ID = PRODUCTION.DATASET_REVISION_ID")
            .contains("BATCH.PUBLISHED_DATASET_ID = PRODUCTION.DATASET_ID")
            .contains("PILOT.STATUS = 'READY'");
    }

    private static void migrateCatalogToV751(Flyway flyway)
        throws SQLException {
        migrateTo(flyway, "637");
        withStatement(statement ->
            PushQualityMigrationPostgresTest
                .insertExternallyPublishedGlobalEvaluatorBases(statement));

        migrateTo(flyway, "642");
        withStatement(statement -> {
            PushQualityMigrationPostgresTest
                .normalizeExternalCatalogPublicationTimes(statement);
            PushQualityMigrationPostgresTest
                .insertExternallyPublishedCurrentVersions(statement);
        });

        migrateTo(flyway, "656");
        withStatement(statement ->
            PushQualityMigrationPostgresTest
                .insertExternallyCompactedUserBenefitVersion(statement));
        migrateTo(flyway, "751");
    }

    private static Flyway migrateTo(Flyway source, String target) {
        ClassicConfiguration configuration = new ClassicConfiguration(
            source.getConfiguration()
        );
        configuration.setTarget(MigrationVersion.fromVersion(target));
        Flyway targeted = new Flyway(configuration);
        MigrateResult result = targeted.migrate();
        assertThat(result.success)
            .as("migration stage through V%s must succeed", target)
            .isTrue();
        return targeted;
    }

    private static void resolveEvaluatorVersions() throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                 SELECT version.evaluator_code, version.id,
                        version.version_number, version.content_digest,
                        version.created_by,
                        version.runtime_configuration_json::TEXT
                   FROM push_evaluator_template_versions version
                  WHERE version.evaluator_code = (
                      SELECT evaluator_code
                        FROM push_evaluator_template_versions
                       WHERE runtime_configuration_json ->> 'mechanism' = 'LLM'
                         AND push_numeric_v2_runtime_eligible(
                             runtime_configuration_json
                         )
                       GROUP BY evaluator_code
                      HAVING count(*) >= 2
                       ORDER BY evaluator_code
                       LIMIT 1
                  )
                     AND version.runtime_configuration_json ->> 'mechanism'
                         = 'LLM'
                    AND push_numeric_v2_runtime_eligible(
                        version.runtime_configuration_json
                    )
                  ORDER BY version.version_number
                  LIMIT 2
                 """)) {
            assertThat(rows.next()).isTrue();
            evaluator = rows.getString("evaluator_code");
            versionOne = version(rows);
            assertThat(rows.next()).isTrue();
            versionTwo = version(rows);
        }
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                 SELECT evaluator_code, id, version_number, content_digest,
                        created_by, runtime_configuration_json::TEXT
                   FROM (
                       SELECT DISTINCT ON (evaluator_code)
                              evaluator_code, id, version_number,
                              content_digest, created_by,
                              runtime_configuration_json
                         FROM push_evaluator_template_versions
                        WHERE evaluator_code <> '%s'
                          AND push_numeric_v2_runtime_eligible(
                              runtime_configuration_json
                          )
                        ORDER BY evaluator_code, version_number DESC
                   ) latest
                  ORDER BY evaluator_code
                  LIMIT 2
                 """.formatted(evaluator))) {
            assertThat(rows.next()).isTrue();
            allocationVersionTwo = version(rows);
            assertThat(rows.next()).isTrue();
            allocationVersionThree = version(rows);
            assertThat(rows.next()).isFalse();
        }
    }

    private static VersionRef version(ResultSet rows) throws SQLException {
        return new VersionRef(
            rows.getString("evaluator_code"),
            rows.getObject("id", UUID.class),
            rows.getInt("version_number"),
            rows.getString("content_digest"),
            rows.getString("created_by"),
            rows.getString("runtime_configuration_json")
        );
    }

    private static void seedLegacyApprovalBeforeV752() throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                INSERT INTO test_case_projects(id, name, created_by)
                VALUES ('%s', 'V753 lineage regression', 'qa-owner')
                """.formatted(PROJECT));
            statement.executeUpdate("""
                INSERT INTO push_evaluation_profiles (
                    id, project_id, name, version, status,
                    profile_schema_version, platform_profile, brand_policy,
                    rules_json, thresholds_json, model_capability_profile,
                    config_fingerprint, created_by
                ) VALUES (
                    '%s', '%s', 'v753-lineage-profile', 1, 'PUBLISHED',
                    'push-evaluation-profile-v1', '{}', '{}', '{}', '{}',
                    '{}', '%s', 'profile-owner'
                )
                """.formatted(PROFILE, PROJECT, hash(100)));
            statement.executeUpdate("""
                INSERT INTO push_evaluator_profile_publications (
                    id, project_id, profile_id, profile_version,
                    publication_version, evaluator_bindings_json,
                    execution_plan_digest, published_by, published_at
                ) VALUES (
                    '%s', '%s', '%s', 1,
                    'push-evaluator-profile-v1-publication-v1',
                    '[{"evaluatorCode":"%s","evaluatorVersionId":"%s",
                       "evaluatorVersion":%d,"definitionDigest":"%s",
                       "executionConfiguration":%s}]',
                    '%s', 'profile-owner', '2026-08-30T10:00:00Z'
                )
                """.formatted(
                PUBLICATION, PROJECT, PROFILE, evaluator, versionOne.id(),
                versionOne.number(), versionOne.digest(),
                sqlJson(versionOne.runtimeConfiguration()), hash(101)
            ));
            statement.executeUpdate("""
                INSERT INTO push_evaluator_profile_publications (
                    id, project_id, profile_id, profile_version,
                    publication_version, evaluator_bindings_json,
                    execution_plan_digest, published_by, published_at
                ) VALUES (
                    '%s', '%s', '%s', 4,
                    'push-evaluator-profile-v1-publication-v1',
                    '[{"evaluatorCode":"%s","evaluatorVersionId":"%s",
                       "evaluatorVersion":%d,"definitionDigest":"%s",
                       "taskType":"CONFIGURABLE_EVALUATOR_EXECUTE",
                       "executionConfiguration":%s},
                      {"evaluatorCode":"%s","evaluatorVersionId":"%s",
                       "evaluatorVersion":%d,"definitionDigest":"%s",
                       "taskType":"CLAIM_EXTRACT",
                       "executionConfiguration":%s},
                      {"evaluatorCode":"%s","evaluatorVersionId":"%s",
                       "evaluatorVersion":%d,"definitionDigest":"%s",
                       "taskType":"CLAIM_EXTRACT",
                       "executionConfiguration":%s},
                      {"evaluatorCode":"%s","evaluatorVersionId":"%s",
                       "evaluatorVersion":%d,"definitionDigest":"%s",
                       "taskType":"CLAIM_EXTRACT",
                       "executionConfiguration":%s},
                      {"evaluatorCode":"%s","evaluatorVersionId":"%s",
                       "evaluatorVersion":%d,"definitionDigest":"%s",
                       "taskType":"CONFIGURABLE_EVALUATOR_EXECUTE",
                       "executionConfiguration":%s},
                      {"evaluatorCode":"%s","evaluatorVersionId":"%s",
                       "evaluatorVersion":%d,"definitionDigest":"%s",
                       "taskType":"CONFIGURABLE_EVALUATOR_EXECUTE",
                       "executionConfiguration":%s}]',
                    '%s', 'profile-owner', '2026-08-30T10:00:01Z'
                )
                """.formatted(
                OPERATIONAL_PUBLICATION, PROJECT, PROFILE,
                evaluator, versionOne.id(), versionOne.number(),
                versionOne.digest(), sqlJson(versionOne.runtimeConfiguration()),
                evaluator, versionOne.id(), versionOne.number(),
                versionOne.digest(), sqlJson(versionOne.runtimeConfiguration()),
                allocationVersionTwo.code(), allocationVersionTwo.id(),
                allocationVersionTwo.number(), allocationVersionTwo.digest(),
                sqlJson(allocationVersionTwo.runtimeConfiguration()),
                allocationVersionThree.code(), allocationVersionThree.id(),
                allocationVersionThree.number(),
                allocationVersionThree.digest(),
                sqlJson(allocationVersionThree.runtimeConfiguration()),
                allocationVersionTwo.code(), allocationVersionTwo.id(),
                allocationVersionTwo.number(), allocationVersionTwo.digest(),
                sqlJson(allocationVersionTwo.runtimeConfiguration()),
                allocationVersionThree.code(), allocationVersionThree.id(),
                allocationVersionThree.number(),
                allocationVersionThree.digest(),
                sqlJson(allocationVersionThree.runtimeConfiguration()),
                hash(103)
            ));
            statement.executeUpdate("""
                INSERT INTO push_evaluator_quality_policy_versions (
                    id, project_id, evaluator_code, version_number, status,
                    task_type, risk_mode, primary_metric, policy_json,
                    content_hash, author_id, created_at, published_at
                ) VALUES (
                    '%s', '%s', '%s', 1, 'PUBLISHED', 'BINARY', 'BALANCED',
                    'F1', '{}', '%s', 'policy-owner',
                    '2026-08-30T10:00:00Z', '2026-08-30T10:01:00Z'
                )
                """.formatted(POLICY, PROJECT, evaluator, hash(102)));

            seedDataset(
                statement, GOLDEN_DATASET, GOLDEN_REVISION, "HELD_OUT", 110
            );
            seedDataset(
                statement, PRODUCTION_DATASET, PRODUCTION_REVISION,
                "PRODUCTION_MONITORING", 120
            );
            seedDatasetWithItem(
                statement, ADJUDICATED_DATASET, ADJUDICATED_REVISION,
                ADJUDICATED_UNIT, 121
            );
            seedDatasetWithItem(
                statement, NON_ADJUDICATED_DATASET,
                NON_ADJUDICATED_REVISION, NON_ADJUDICATED_UNIT, 122
            );
            seedLegacyLabelingBatch(
                statement, ADJUDICATED_BATCH, 1, 123
            );
            seedLegacyLabelingBatch(
                statement, NON_ADJUDICATED_BATCH, 0, 124
            );
            statement.executeUpdate("""
                INSERT INTO push_quality_annotation_batches (
                    id, project_id, evaluator_code, policy_version_id,
                    source_type, status, sampling_frame_snapshot,
                    sampling_frame_hash, selected_sample_manifest,
                    selected_sample_hash, sampling_design_digest,
                    target_size, selected_size, adjudicated_size,
                    remaining_labels, retention_policy_version,
                    raw_content_retention_until, retention_hold_active,
                    published_dataset_id, published_revision_id,
                    aggregate_revision, created_by, created_at, updated_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', 'PRODUCTION_MONITORING',
                    'PUBLISHED', '{}', '%s', '{}', '%s', '%s',
                    1, 1, 1, 0, 'production-content-retention-v1',
                    '2027-08-30T10:00:00Z', TRUE, '%s', '%s', 7,
                    'annotation-owner', '2026-08-30T10:00:00Z',
                    '2026-08-30T10:10:00Z'
                )
                """.formatted(
                LEGACY_BATCH, PROJECT, evaluator, POLICY, hash(130),
                hash(131), hash(132), PRODUCTION_DATASET,
                PRODUCTION_REVISION
            ));

            UUID goldenRun = uuid(140);
            UUID productionRun = uuid(141);
            UUID goldenObservation = uuid(142);
            UUID productionObservation = uuid(143);
            seedDatasetRun(
                statement, goldenRun, GOLDEN_DATASET, GOLDEN_REVISION,
                "HELD_OUT", 140
            );
            seedDatasetRun(
                statement, productionRun, PRODUCTION_DATASET,
                PRODUCTION_REVISION, "PRODUCTION_MONITORING", 150
            );
            seedObservation(
                statement, goldenObservation, goldenRun, GOLDEN_DATASET,
                GOLDEN_REVISION, "GOLDEN", null, 160
            );
            seedObservation(
                statement, productionObservation, productionRun,
                PRODUCTION_DATASET, PRODUCTION_REVISION, "PRODUCTION",
                LEGACY_BATCH, 170
            );

            statement.executeUpdate("""
                INSERT INTO push_evaluator_quality_comparisons (
                    id, project_id, evaluator_code, purpose, comparison_type,
                    candidate_version_id, candidate_version_number,
                    candidate_artifact_digest, candidate_author_id,
                    policy_version_id, status, request_fingerprint,
                    idempotency_key_hash, baseline_head_revision_at_creation,
                    aggregate_revision, created_by, created_at, updated_at
                ) VALUES (
                    '%s', '%s', '%s', 'APPROVAL', 'INITIAL_BASELINE',
                    '%s', %d, '%s', '%s', '%s', 'RUN_SLOTS_RESERVED', '%s', '%s',
                    0, 1, 'comparison-owner', '2026-08-30T10:20:00Z',
                    '2026-08-30T10:20:00Z'
                )
                """.formatted(
                LEGACY_COMPARISON, PROJECT, evaluator, versionOne.id(),
                versionOne.number(), versionOne.digest(), versionOne.author(),
                POLICY, hash(180), hash(181)
            ));
            seedComparisonSlot(
                statement, uuid(182), "GOLDEN", GOLDEN_DATASET,
                GOLDEN_REVISION, goldenRun, 182
            );
            seedComparisonSlot(
                statement, uuid(183), "PRODUCTION", PRODUCTION_DATASET,
                PRODUCTION_REVISION, productionRun, 183
            );
            seedComparisonSlice(
                statement, uuid(184), "GOLDEN", GOLDEN_DATASET,
                GOLDEN_REVISION, goldenObservation, goldenRun, 184
            );
            seedComparisonSlice(
                statement, uuid(185), "PRODUCTION", PRODUCTION_DATASET,
                PRODUCTION_REVISION, productionObservation, productionRun, 185
            );
            advanceComparison(
                statement, LEGACY_COMPARISON, "EVIDENCE_RUNS_QUEUED", 2,
                "2026-08-30T10:20:40Z"
            );
            advanceComparison(
                statement, LEGACY_COMPARISON, "EVIDENCE_RUNNING", 3,
                "2026-08-30T10:20:45Z"
            );
            advanceComparison(
                statement, LEGACY_COMPARISON, "OBSERVATIONS_PROJECTING", 4,
                "2026-08-30T10:20:50Z"
            );
            advanceComparison(
                statement, LEGACY_COMPARISON, "CALCULATING", 5,
                "2026-08-30T10:20:55Z"
            );
            statement.executeUpdate("""
                UPDATE push_evaluator_quality_comparisons
                   SET status = 'READY', content_hash = '%s',
                       metric_snapshot_hash = '%s',
                       recommendation = 'INITIAL_BASELINE_READY',
                       recommendation_reasons = '[]', aggregate_revision = 6,
                       updated_at = '2026-08-30T10:21:00Z',
                       ready_at = '2026-08-30T10:21:00Z'
                 WHERE id = '%s'
                """.formatted(hash(186), hash(187), LEGACY_COMPARISON));
            connection.setAutoCommit(false);
            statement.executeUpdate("""
                INSERT INTO push_evaluator_quality_decisions (
                    id, comparison_id, project_id, evaluator_code, verdict,
                    decision_subtype, actor_id, recommendation_snapshot,
                    comparison_content_hash, aggregate_revision,
                    baseline_head_revision, idempotency_key_hash,
                    correlation_id, decided_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', 'APPROVED', 'INITIAL_BASELINE',
                    'legacy-qa-lead', 'INITIAL_BASELINE_READY', '%s', 1, 0,
                    '%s', '%s', '2026-08-30T10:22:00Z'
                )
                """.formatted(
                LEGACY_DECISION, LEGACY_COMPARISON, PROJECT, evaluator,
                hash(186), hash(188), uuid(189)
            ));
            statement.executeUpdate("""
                INSERT INTO push_evaluator_quality_baseline_heads (
                    project_id, evaluator_code, aggregate_revision,
                    monotonic_sequence, updated_by, updated_at
                ) VALUES (
                    '%s', '%s', 0, 0, 'legacy-qa-lead',
                    '2026-08-30T10:22:00Z'
                )
                """.formatted(PROJECT, evaluator));
            statement.executeUpdate("""
                UPDATE push_evaluator_quality_baseline_heads
                   SET approved_version_id = '%s',
                       approved_version_number = %d,
                       approved_artifact_digest = '%s',
                       approved_decision_id = '%s', aggregate_revision = 1,
                       monotonic_sequence = 1, updated_by = 'legacy-qa-lead',
                       updated_at = '2026-08-30T10:22:01Z'
                 WHERE project_id = '%s' AND evaluator_code = '%s'
                """.formatted(
                versionOne.id(), versionOne.number(), versionOne.digest(),
                LEGACY_DECISION, PROJECT, evaluator
            ));
            statement.executeUpdate("""
                INSERT INTO push_evaluator_quality_baseline_events (
                    id, project_id, evaluator_code, baseline_kind,
                    event_type, monotonic_sequence, aggregate_revision,
                    evaluator_version_id, evaluator_version_number,
                    artifact_digest, comparison_id, decision_id,
                    evidence_metadata, actor_id, idempotency_key_hash,
                    correlation_id, occurred_at
                ) VALUES (
                    '%s', '%s', '%s', 'PREVIOUS_APPROVED', 'PROMOTED', 1, 1,
                    '%s', %d, '%s', '%s', '%s', '{}', 'legacy-qa-lead',
                    '%s', '%s', '2026-08-30T10:22:01Z'
                )
                """.formatted(
                uuid(190), PROJECT, evaluator, versionOne.id(),
                versionOne.number(), versionOne.digest(), LEGACY_COMPARISON,
                LEGACY_DECISION, hash(190), uuid(191)
            ));
            connection.commit();
        }
    }

    private static void seedDataset(
        Statement statement,
        UUID dataset,
        UUID revision,
        String purpose,
        int seed
    ) throws SQLException {
        statement.executeUpdate("""
            INSERT INTO push_quality_datasets (
                id, project_id, name, description, purpose, status, revision,
                created_by, created_at, updated_by, updated_at
            ) VALUES (
                '%s', '%s', 'Dataset %s', '', '%s', 'ACTIVE', 1,
                'dataset-owner', '2026-08-30T10:00:00Z',
                'dataset-owner', '2026-08-30T10:00:00Z'
            )
            """.formatted(dataset, PROJECT, dataset, purpose));
        statement.executeUpdate("""
            INSERT INTO push_quality_dataset_revisions (
                id, project_id, dataset_id, revision_number,
                dataset_revision, purpose, item_count, content_sha256,
                created_by, created_at
            ) VALUES (
                '%s', '%s', '%s', 1, 1, '%s', 1, '%s',
                'dataset-owner', '2026-08-30T10:00:00Z'
            )
            """.formatted(revision, PROJECT, dataset, purpose, hash(seed)));
    }

    private static void seedDatasetWithItem(
        Statement statement,
        UUID dataset,
        UUID revision,
        UUID item,
        int seed
    ) throws SQLException {
        seedDataset(
            statement, dataset, revision, "PRODUCTION_MONITORING", seed
        );
        statement.executeUpdate("""
            INSERT INTO push_quality_dataset_items (
                id, project_id, dataset_id, item_name, push_title, push_body,
                locale, platform, campaign_type, overall_verdict,
                evaluator_expectations, label_status, lifecycle, revision,
                created_by, created_at, updated_by, updated_at
            ) VALUES (
                '%s', '%s', '%s', 'Publication oracle', 'Title', 'Body',
                'ru', 'PUSH', 'PROMO', 'PASS', '{}', 'ADJUDICATED',
                'ACTIVE', 1, 'dataset-owner', '2026-08-30T10:00:00Z',
                'dataset-owner', '2026-08-30T10:00:00Z'
            )
            """.formatted(item, PROJECT, dataset));
        statement.executeUpdate("""
            INSERT INTO push_quality_dataset_revision_items (
                revision_id, item_id, ordinal, item_revision, item_name,
                input_snapshot, oracle_snapshot, label_status,
                project_id, dataset_id
            ) VALUES (
                '%s', '%s', 1, 1, 'Publication oracle',
                '{"title":"Title","description":"Body"}',
                '{"label":"PASS"}', 'ADJUDICATED', '%s', '%s'
            )
            """.formatted(revision, item, PROJECT, dataset));
    }

    private static void seedLegacyLabelingBatch(
        Statement statement,
        UUID batch,
        int adjudicatedSize,
        int seed
    ) throws SQLException {
        statement.executeUpdate("""
            INSERT INTO push_quality_annotation_batches (
                id, project_id, evaluator_code, policy_version_id,
                source_type, status, sampling_frame_snapshot,
                sampling_frame_hash, selected_sample_manifest,
                selected_sample_hash, sampling_design_digest, target_size,
                selected_size, adjudicated_size, remaining_labels,
                retention_policy_version, raw_content_retention_until,
                retention_hold_active, aggregate_revision, created_by,
                created_at, updated_at
            ) VALUES (
                '%s', '%s', '%s', '%s', 'PRODUCTION_MONITORING',
                'LABELING', '{}', '%s', '{}', '%s', '%s', 1, 1, %d, %d,
                'production-content-retention-v1',
                '2027-08-30T10:00:00Z', TRUE, 1, 'annotation-owner',
                '2026-08-30T10:00:00Z', '2026-08-30T10:10:00Z'
            )
            """.formatted(
            batch, PROJECT, evaluator, POLICY, hash(seed), hash(seed + 1),
            hash(seed + 2), adjudicatedSize, 1 - adjudicatedSize
        ));
    }

    private static void seedDatasetRun(
        Statement statement,
        UUID run,
        UUID dataset,
        UUID revision,
        String purpose,
        int seed
    ) throws SQLException {
        statement.executeUpdate("""
            INSERT INTO push_quality_dataset_test_runs (
                id, project_id, dataset_id, dataset_revision_id,
                profile_publication_id, profile_id, profile_version,
                execution_plan_digest, run_plan, purpose, status, revision,
                attempt, item_count, completed_item_count, failed_item_count,
                request_fingerprint, idempotency_key_hash, metrics,
                created_by, created_at, started_at, updated_at, completed_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', '%s', 1, '%s',
                '{"request":{"profilePublicationId":"%s"},
                  "publicationId":"%s"}',
                '%s', 'COMPLETED', 1, 1, 1, 1, 0, '%s', '%s', '{}',
                'comparison-worker', '2026-08-30T10:10:00Z',
                '2026-08-30T10:10:01Z', '2026-08-30T10:10:02Z',
                '2026-08-30T10:10:02Z'
            )
            """.formatted(
            run, PROJECT, dataset, revision, PUBLICATION, PROFILE, hash(seed),
            PUBLICATION, PUBLICATION, purpose, hash(seed + 1), hash(seed + 2)
        ));
        statement.executeUpdate("""
            INSERT INTO push_quality_dataset_test_run_bindings (
                run_id, project_id, dataset_id, dataset_revision_id,
                evaluator_code, evaluator_version_id,
                evaluator_version_number, artifact_digest,
                output_schema_digest, binding_fingerprint, created_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', '%s', %d, '%s', '%s', '%s',
                '2026-08-30T10:10:00Z'
            )
            """.formatted(
            run, PROJECT, dataset, revision, evaluator, versionOne.id(),
            versionOne.number(), versionOne.digest(), hash(seed + 3),
            hash(seed + 4)
        ));
    }

    private static void seedObservation(
        Statement statement,
        UUID observation,
        UUID run,
        UUID dataset,
        UUID revision,
        String source,
        UUID annotationBatch,
        int seed
    ) throws SQLException {
        String annotation = annotationBatch == null
            ? "NULL" : "'" + annotationBatch + "'";
        String population = "GOLDEN".equals(source) ? hash(190) : hash(191);
        String manifest = "GOLDEN".equals(source) ? hash(192) : hash(193);
        statement.executeUpdate("""
            INSERT INTO push_evaluator_quality_observations (
                id, project_id, evaluator_code, evaluator_version_id,
                evaluator_version_number, artifact_digest, source_type,
                dataset_id, dataset_revision_id, test_run_id,
                annotation_batch_id, derived_revision, status,
                manifest_digest, population_fingerprint, slice_fingerprint,
                config_fingerprint, evidence_digest, technical_status,
                eligible_rows, evaluated_rows, decided_rows, missing_rows,
                error_rows, abstained_rows, projector_version,
                calculator_version, statistical_method_version,
                rng_algorithm_version, created_at
            ) VALUES (
                '%s', '%s', '%s', '%s', %d, '%s', '%s', '%s', '%s', '%s',
                %s, 1, 'READY', '%s', '%s', '%s', '%s', '%s', 'HEALTHY',
                1, 1, 1, 0, 0, 0, 'projector-v1', 'calculator-v1',
                'statistics-v1', 'rng-v1', '2026-08-30T10:15:00Z'
            )
            """.formatted(
            observation, PROJECT, evaluator, versionOne.id(),
            versionOne.number(), versionOne.digest(), source, dataset,
            revision, run, annotation, manifest, population, hash(seed),
            hash(seed + 1), hash(seed + 2)
        ));
    }

    private static void seedComparisonSlot(
        Statement statement,
        UUID slot,
        String source,
        UUID dataset,
        UUID revision,
        UUID run,
        int seed
    ) throws SQLException {
        statement.executeUpdate("""
            INSERT INTO push_evaluator_quality_comparison_run_slots (
                id, comparison_id, project_id, evaluator_code, source_type,
                side, dataset_id, dataset_revision_id, profile_publication_id,
                evaluator_version_id, evaluator_version_number,
                artifact_digest, request_fingerprint, idempotency_key_hash,
                status, test_run_id, fencing_token, aggregate_revision,
                attempt, created_at, updated_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', 'CANDIDATE', '%s', '%s',
                '%s', '%s', %d, '%s', '%s', '%s', 'COMPLETED', '%s',
                1, 1, 1, '2026-08-30T10:20:10Z',
                '2026-08-30T10:20:20Z'
            )
            """.formatted(
            slot, LEGACY_COMPARISON, PROJECT, evaluator, source, dataset,
            revision, PUBLICATION, versionOne.id(), versionOne.number(),
            versionOne.digest(), hash(seed), hash(seed + 1), run
        ));
    }

    private static void seedComparisonSlice(
        Statement statement,
        UUID slice,
        String source,
        UUID dataset,
        UUID revision,
        UUID observation,
        UUID run,
        int seed
    ) throws SQLException {
        String sampling = "PRODUCTION".equals(source)
            ? "'" + hash(194) + "'" : "NULL";
        String population = "GOLDEN".equals(source) ? hash(190) : hash(191);
        String manifest = "GOLDEN".equals(source) ? hash(192) : hash(193);
        statement.executeUpdate("""
            INSERT INTO push_evaluator_quality_comparison_slices (
                id, comparison_id, project_id, evaluator_code, source_type,
                dataset_id, dataset_revision_id, candidate_observation_id,
                candidate_test_run_id, population_fingerprint,
                manifest_digest, sampling_design_digest,
                slice_definition_digest, created_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', '%s', '%s', '%s', '%s',
                '%s', '%s', %s, '%s', '2026-08-30T10:20:30Z'
            )
            """.formatted(
            slice, LEGACY_COMPARISON, PROJECT, evaluator, source, dataset,
            revision, observation, run, population, manifest, sampling,
            hash(seed)
        ));
    }

    private static void attestLegacyGoldenClean() throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                INSERT INTO push_evaluator_quality_revision_contamination_events (
                    id, project_id, revision_id, event_sequence, target_status,
                    reason_code, rationale, actor_id, request_hash,
                    idempotency_key_hash, occurred_at
                ) VALUES (
                    '%s', '%s', '%s', 1, 'CLEAN', NULL,
                    'Legacy held-out evidence independently verified clean.',
                    'qa-data-steward', '%s', '%s', '2026-08-30T11:00:00Z'
                )
                """.formatted(
                uuid(200), PROJECT, GOLDEN_REVISION, hash(200), hash(201)
            ));
        }
    }

    private static void seedOperationalAttributionAuthority()
        throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                INSERT INTO push_evaluation_runs (
                    id, project_id, owner_id, preflight_status, profile_id,
                    profile_version, status, total_rows, processed_rows,
                    run_type, column_mapping_json, input_snapshot_hash,
                    config_fingerprint, created_at, uploaded_at, started_at,
                    updated_at
                ) VALUES (
                    '%s', '%s', 'run-owner', 'READY', '%s', 4,
                    'EVALUATING', 1, 0, 'INITIAL',
                    '{}', '%s', '%s',
                    '2026-08-30T11:30:00Z', '2026-08-30T11:30:00Z',
                    '2026-08-30T11:31:00Z', '2026-08-30T11:31:00Z'
                )
                """.formatted(
                OPERATIONAL_RUN, PROJECT, PROFILE, hash(208), hash(209)
            ));
            statement.executeUpdate("""
                INSERT INTO push_content_revisions (
                    id, project_id, origin_row_id, content_hash,
                    encrypted_artifact_locator, content_visibility,
                    created_by, created_at, retention_deadline
                ) VALUES (
                    '%s', '%s', '%s', '%s',
                    'pushquality://projects/%s/runs/%s/normalized/%s',
                    'AVAILABLE', 'run-owner', '2026-08-30T11:30:00Z',
                    '2027-08-30T11:30:00Z'
                )
                """.formatted(
                OPERATIONAL_CONTENT, PROJECT, OPERATIONAL_ORIGIN, hash(210),
                PROJECT, OPERATIONAL_RUN, OPERATIONAL_CONTENT
            ));
            statement.executeUpdate("""
                INSERT INTO push_evaluation_rows (
                    id, project_id, run_id, row_number, origin_row_id,
                    user_id_hmac, content_hash, created_at, updated_at
                ) VALUES (
                    '%s', '%s', '%s', 1, '%s', '%s', '%s',
                    '2026-08-30T11:30:00Z', '2026-08-30T11:30:00Z'
                )
                """.formatted(
                OPERATIONAL_ROW, PROJECT, OPERATIONAL_RUN, OPERATIONAL_ORIGIN,
                hash(211), hash(210)
            ));
            statement.executeUpdate("""
                INSERT INTO push_row_evaluations (
                    id, project_id, source_run_id, root_run_id,
                    source_row_id, origin_row_id, content_revision_id,
                    revision_number, trigger, status,
                    contributes_to_batch_verdict, semantic_state,
                    profile_version, rule_version, semantic_cache_policy,
                    cache_status, attempt_count, version,
                    idempotency_key_hash, request_fingerprint,
                    display_metrics_json, created_by, created_at, started_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', '%s', '%s', 1,
                    'BATCH_INITIAL', 'EVALUATING', TRUE, 'RUNNING', 4,
                    'rules-v1', 'ALLOW_REUSE', 'MISS', 1, 0, '%s', '%s',
                    '{}', 'run-owner', '2026-08-30T11:30:00Z',
                    '2026-08-30T11:31:00Z'
                )
                """.formatted(
                OPERATIONAL_EVALUATION, PROJECT, OPERATIONAL_RUN,
                OPERATIONAL_RUN, OPERATIONAL_ROW, OPERATIONAL_ORIGIN,
                OPERATIONAL_CONTENT, hash(212), hash(213)
            ));
            statement.executeUpdate(semanticBatchSql());
            statement.executeUpdate(sharedSemanticBatchSql());

            seedSemanticAttempt(statement, ATTRIBUTION_ATTEMPT, 1, true);
            seedSemanticAttempt(statement, UNCONFIRMED_ATTEMPT, 2, false);
            seedSharedSemanticAttempt(statement, ALLOCATION_ATTEMPT, 3);
            seedSemanticAttempt(statement, UNSAFE_HISTORY_ATTEMPT, 4, true);
            seedSemanticAttempt(
                statement, NOT_CONFIGURED_ATTEMPT, 5, true,
                NO_RATE_PROVIDER, NO_RATE_MODEL
            );
            seedSharedConfigurableAttempt(
                statement, SHARED_ADAPTER_ATTEMPT, 6
            );

            seedRateCard(
                statement, EXPIRED_RATE_CARD, "2025-01-01T00:00:00Z",
                "2025-02-01T00:00:00Z", 'e'
            );
            seedRateCard(
                statement, ATTRIBUTION_RATE_CARD, "2026-01-01T00:00:00Z",
                null, 'f'
            );
            statement.executeUpdate(attributionSql(
                UNSAFE_HISTORY_ATTEMPT, versionOne.id(),
                ATTRIBUTION_PROVIDER, ATTRIBUTION_MODEL,
                ATTRIBUTION_RATE_CARD, "EXACT"
            ));
        }
    }

    private static void seedAnnotationPublicationFixture()
        throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            seedAnnotationUnit(
                statement, ADJUDICATED_UNIT, ADJUDICATED_BATCH,
                "ADJUDICATED", 700
            );
            seedAnnotationUnit(
                statement, NON_ADJUDICATED_UNIT, NON_ADJUDICATED_BATCH,
                "AVAILABLE", 710
            );
        }
    }

    private static void seedAnnotationUnit(
        Statement statement,
        UUID unit,
        UUID batch,
        String assignmentState,
        int seed
    ) throws SQLException {
        statement.executeUpdate("""
            INSERT INTO push_quality_annotation_units (
                id, batch_id, project_id, evaluator_code, source_run_id,
                source_row_id, source_row_number, ordinal, frozen_input_hash,
                stratum, inclusion_probability, sampling_unit_id, cluster_id,
                sampling_stage, assignment_state, created_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', '%s', 1, 1, '%s',
                'default', 1, 'unit-%s', 'cluster-%s', 1, '%s',
                '2026-08-30T12:30:00Z'
            )
            """.formatted(
            unit, batch, PROJECT, evaluator, OPERATIONAL_RUN,
            OPERATIONAL_ROW, hash(seed), unit, unit, assignmentState
        ));
    }

    private static void seedExactRunDefinitionDigestFixture()
        throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            seedDerivedPublication(
                statement, DERIVED_PUBLICATION, 2,
                RUNTIME_DEFINITION_DIGEST, 800
            );
            seedDerivedPublication(
                statement, INCOMPATIBLE_PUBLICATION, 3,
                INCOMPATIBLE_DEFINITION_DIGEST, 810
            );
            seedDerivedDatasetRun(
                statement, DERIVED_GOLDEN_RUN, GOLDEN_DATASET,
                GOLDEN_REVISION, "HELD_OUT", DERIVED_PUBLICATION, 2,
                RUNTIME_DEFINITION_DIGEST, 820
            );
            seedDerivedDatasetRun(
                statement, DERIVED_PRODUCTION_RUN, PRODUCTION_DATASET,
                PRODUCTION_REVISION, "PRODUCTION_MONITORING",
                DERIVED_PUBLICATION, 2, RUNTIME_DEFINITION_DIGEST, 830
            );
            seedDerivedDatasetRun(
                statement, INCOMPATIBLE_RUN, GOLDEN_DATASET,
                GOLDEN_REVISION, "HELD_OUT", INCOMPATIBLE_PUBLICATION, 3,
                RUNTIME_DEFINITION_DIGEST, 840
            );

            seedObservation(
                statement, DERIVED_GOLDEN_OBSERVATION, DERIVED_GOLDEN_RUN,
                GOLDEN_DATASET, GOLDEN_REVISION, "GOLDEN", null, 850
            );
            seedObservation(
                statement, DERIVED_PRODUCTION_OBSERVATION,
                DERIVED_PRODUCTION_RUN, PRODUCTION_DATASET,
                PRODUCTION_REVISION, "PRODUCTION", LEGACY_BATCH, 860
            );
            statement.executeUpdate("""
                INSERT INTO push_evaluator_quality_comparisons (
                    id, project_id, evaluator_code, purpose, comparison_type,
                    candidate_version_id, candidate_version_number,
                    candidate_artifact_digest, candidate_author_id,
                    policy_version_id, status, request_fingerprint,
                    idempotency_key_hash, baseline_head_revision_at_creation,
                    aggregate_revision, created_by, created_at, updated_at
                ) VALUES (
                    '%s', '%s', '%s', 'EXPLORATORY', 'INITIAL_BASELINE',
                    '%s', %d, '%s', '%s', '%s', 'RUN_SLOTS_RESERVED', '%s', '%s',
                    1, 1, 'comparison-owner', '2026-08-30T13:00:00Z',
                    '2026-08-30T13:00:00Z'
                )
                """.formatted(
                EXPLORATORY_COMPARISON, PROJECT, evaluator, versionOne.id(),
                versionOne.number(), versionOne.digest(), versionOne.author(),
                POLICY, hash(870), hash(871)
            ));
            seedEvidenceRef(
                statement, "GOLDEN", GOLDEN_DATASET, GOLDEN_REVISION
            );
            seedEvidenceRef(
                statement, "PRODUCTION", PRODUCTION_DATASET,
                PRODUCTION_REVISION
            );
            seedReservedExactSlot(
                statement, EXPLORATORY_GOLDEN_SLOT, "GOLDEN",
                GOLDEN_DATASET, GOLDEN_REVISION, 872
            );
            seedReservedExactSlot(
                statement, EXPLORATORY_PRODUCTION_SLOT, "PRODUCTION",
                PRODUCTION_DATASET, PRODUCTION_REVISION, 873
            );
            seedExactSlice(
                statement, uuid(874), "GOLDEN", GOLDEN_DATASET,
                GOLDEN_REVISION, DERIVED_GOLDEN_OBSERVATION,
                DERIVED_GOLDEN_RUN, 874
            );
            seedExactSlice(
                statement, uuid(875), "PRODUCTION", PRODUCTION_DATASET,
                PRODUCTION_REVISION, DERIVED_PRODUCTION_OBSERVATION,
                DERIVED_PRODUCTION_RUN, 875
            );
        }
    }

    private static void seedDerivedPublication(
        Statement statement,
        UUID publication,
        int profileVersion,
        String definitionDigest,
        int seed
    ) throws SQLException {
        statement.executeUpdate("""
            INSERT INTO push_evaluator_profile_publications (
                id, project_id, profile_id, profile_version,
                publication_version, evaluator_bindings_json,
                execution_plan_digest, published_by, published_at
            ) VALUES (
                '%s', '%s', '%s', %d,
                'push-evaluator-profile-v1-publication-v1',
                '[{"evaluatorCode":"%s","evaluatorVersionId":"%s",
                   "evaluatorVersion":%d,"definitionDigest":"%s",
                   "executionConfiguration":%s}]',
                '%s', 'profile-owner', '2026-08-30T12:40:00Z'
            )
            """.formatted(
            publication, PROJECT, PROFILE, profileVersion, evaluator,
            versionOne.id(), versionOne.number(), definitionDigest,
            sqlJson(versionOne.runtimeConfiguration()), hash(seed)
        ));
    }

    private static void seedDerivedDatasetRun(
        Statement statement,
        UUID run,
        UUID dataset,
        UUID revision,
        String purpose,
        UUID runPublication,
        int runProfileVersion,
        String runBindingDigest,
        int seed
    ) throws SQLException {
        statement.executeUpdate("""
            INSERT INTO push_quality_dataset_test_runs (
                id, project_id, dataset_id, dataset_revision_id,
                profile_publication_id, profile_id, profile_version,
                execution_plan_digest, run_plan, purpose, status, revision,
                attempt, item_count, completed_item_count, failed_item_count,
                request_fingerprint, idempotency_key_hash, metrics,
                created_by, created_at, started_at, updated_at, completed_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', '%s', %d, '%s',
                '{"request":{"profilePublicationId":"%s"},
                  "publicationId":"%s"}',
                '%s', 'COMPLETED', 1, 1, 1, 1, 0, '%s', '%s', '{}',
                'exact-run-worker', '2026-08-30T12:45:00Z',
                '2026-08-30T12:45:01Z', '2026-08-30T12:45:02Z',
                '2026-08-30T12:45:02Z'
            )
            """.formatted(
            run, PROJECT, dataset, revision, runPublication, PROFILE,
            runProfileVersion, hash(seed), PUBLICATION, runPublication,
            purpose, hash(seed + 1), hash(seed + 2)
        ));
        statement.executeUpdate("""
            INSERT INTO push_quality_dataset_test_run_bindings (
                run_id, project_id, dataset_id, dataset_revision_id,
                evaluator_code, evaluator_version_id,
                evaluator_version_number, artifact_digest,
                output_schema_digest, binding_fingerprint, created_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', '%s', %d, '%s', '%s', '%s',
                '2026-08-30T12:45:00Z'
            )
            """.formatted(
            run, PROJECT, dataset, revision, evaluator, versionOne.id(),
            versionOne.number(), runBindingDigest, hash(seed + 3),
            hash(seed + 4)
        ));
    }

    private static void seedEvidenceRef(
        Statement statement,
        String source,
        UUID dataset,
        UUID revision
    ) throws SQLException {
        String population = "GOLDEN".equals(source) ? hash(190) : hash(191);
        String manifest = "GOLDEN".equals(source) ? hash(192) : hash(193);
        String sampling = "PRODUCTION".equals(source)
            ? "'" + hash(194) + "'" : "NULL";
        statement.executeUpdate("""
            INSERT INTO push_evaluator_quality_comparison_evidence_refs (
                comparison_id, project_id, evaluator_code, source_type,
                dataset_id, dataset_revision_id, population_fingerprint,
                manifest_digest, sampling_design_digest, label_status,
                labeled_count, target_count, remaining_count,
                effective_sample_size, created_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', '%s', '%s', '%s', %s,
                'READY', 1, 1, 0, 1, '2026-08-30T13:00:05Z'
            )
            """.formatted(
            EXPLORATORY_COMPARISON, PROJECT, evaluator, source, dataset,
            revision, population, manifest, sampling
        ));
    }

    private static void seedReservedExactSlot(
        Statement statement,
        UUID slot,
        String source,
        UUID dataset,
        UUID revision,
        int seed
    ) throws SQLException {
        statement.executeUpdate(reservedExactSlotSql(
            slot, source, "CANDIDATE", dataset, revision, versionOne, seed
        ));
    }

    private static String reservedExactSlotSql(
        UUID slot,
        String source,
        String side,
        UUID dataset,
        UUID revision,
        VersionRef version,
        int seed
    ) {
        return """
            INSERT INTO push_evaluator_quality_comparison_run_slots (
                id, comparison_id, project_id, evaluator_code, source_type,
                side, dataset_id, dataset_revision_id, profile_publication_id,
                evaluator_version_id, evaluator_version_number,
                artifact_digest, request_fingerprint, idempotency_key_hash,
                status, fencing_token, aggregate_revision, attempt,
                created_at, updated_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', '%s', '%s', '%s',
                '%s', '%s', %d, '%s', '%s', '%s', 'RESERVED', 0, 1, 1,
                '2026-08-30T13:00:00Z', '2026-08-30T13:00:00Z'
            )
            """.formatted(
            slot, EXPLORATORY_COMPARISON, PROJECT, evaluator, source, side,
            dataset, revision, PUBLICATION, version.id(), version.number(),
            version.digest(), hash(seed), hash(seed + 1)
        );
    }

    private static void seedExactSlice(
        Statement statement,
        UUID slice,
        String source,
        UUID dataset,
        UUID revision,
        UUID observation,
        UUID run,
        int seed
    ) throws SQLException {
        String sampling = "PRODUCTION".equals(source)
            ? "'" + hash(194) + "'" : "NULL";
        String population = "GOLDEN".equals(source) ? hash(190) : hash(191);
        String manifest = "GOLDEN".equals(source) ? hash(192) : hash(193);
        statement.executeUpdate("""
            INSERT INTO push_evaluator_quality_comparison_slices (
                id, comparison_id, project_id, evaluator_code, source_type,
                dataset_id, dataset_revision_id, candidate_observation_id,
                candidate_test_run_id, population_fingerprint,
                manifest_digest, sampling_design_digest,
                slice_definition_digest, created_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', '%s', '%s', '%s', '%s',
                '%s', '%s', %s, '%s', '2026-08-30T13:00:30Z'
            )
            """.formatted(
            slice, EXPLORATORY_COMPARISON, PROJECT, evaluator, source,
            dataset, revision, observation, run, population, manifest,
            sampling, hash(seed)
        ));
    }

    private static void bindSlotThroughCompleted(
        UUID slot,
        UUID run
    ) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            assertThat(statement.executeUpdate("""
                UPDATE push_evaluator_quality_comparison_run_slots
                   SET status = 'QUEUED', test_run_id = '%s',
                       aggregate_revision = 2,
                       updated_at = '2026-08-30T13:01:00Z'
                 WHERE id = '%s'
                """.formatted(run, slot))).isOne();
            assertThat(statement.executeUpdate("""
                UPDATE push_evaluator_quality_comparison_run_slots
                   SET status = 'RUNNING', aggregate_revision = 3,
                       updated_at = '2026-08-30T13:02:00Z'
                 WHERE id = '%s'
                """.formatted(slot))).isOne();
            assertThat(statement.executeUpdate("""
                UPDATE push_evaluator_quality_comparison_run_slots
                   SET status = 'COMPLETED', aggregate_revision = 4,
                       updated_at = '2026-08-30T13:03:00Z'
                 WHERE id = '%s'
                """.formatted(slot))).isOne();
        }
    }

    private static void advanceComparison(
        Statement statement,
        UUID comparison,
        String status,
        int aggregateRevision,
        String updatedAt
    ) throws SQLException {
        assertThat(statement.executeUpdate("""
            UPDATE push_evaluator_quality_comparisons
               SET status = '%s', aggregate_revision = %d, updated_at = '%s'
             WHERE id = '%s'
            """.formatted(
            status, aggregateRevision, updatedAt, comparison
        ))).isOne();
    }

    private static String semanticBatchSql() {
        UUID artifact = uuid(220);
        return """
            INSERT INTO push_semantic_batches (
                id, project_id, run_id, evaluation_subject_type,
                evaluation_subject_id, artifact_id, semantic_task_type,
                config_fingerprint, task_input_fingerprint,
                batch_fingerprint, versions_json, expected_references_json,
                artifact_locator, artifact_plaintext_sha256,
                artifact_plaintext_bytes, status, retention_deadline,
                created_at, updated_at
            ) VALUES (
                '%s', '%s', '%s', 'BATCH_RUN', '%s', '%s',
                'CONFIGURABLE_EVALUATOR_EXECUTE', '%s', '%s', '%s', '{}',
                '[{"itemKey":"v753-lineage"}]',
                'pushquality://projects/%s/runs/%s/semantic/batches/%s',
                '%s', 64, 'READY', '2027-08-30T12:00:00Z',
                '2026-08-30T11:31:00Z', '2026-08-30T11:31:00Z'
            )
            """.formatted(
            OPERATIONAL_BATCH, PROJECT, OPERATIONAL_RUN, OPERATIONAL_RUN,
            artifact, hash(220), hash(221), hash(222), PROJECT,
            OPERATIONAL_RUN, artifact, hash(223)
        );
    }

    private static String sharedSemanticBatchSql() {
        UUID artifact = uuid(320);
        return """
            INSERT INTO push_semantic_batches (
                id, project_id, run_id, evaluation_subject_type,
                evaluation_subject_id, artifact_id, semantic_task_type,
                config_fingerprint, task_input_fingerprint,
                batch_fingerprint, versions_json, expected_references_json,
                artifact_locator, artifact_plaintext_sha256,
                artifact_plaintext_bytes, status, retention_deadline,
                created_at, updated_at
            ) VALUES (
                '%s', '%s', '%s', 'BATCH_RUN', '%s', '%s',
                'CLAIM_EXTRACT', '%s', '%s', '%s', '{}',
                '[{"itemKey":"v753-shared-lineage"}]',
                'pushquality://projects/%s/runs/%s/semantic/batches/%s',
                '%s', 64, 'READY', '2027-08-30T12:00:00Z',
                '2026-08-30T11:31:01Z', '2026-08-30T11:31:01Z'
            )
            """.formatted(
            ALLOCATION_BATCH, PROJECT, OPERATIONAL_RUN, OPERATIONAL_RUN,
            artifact, hash(320), hash(321), hash(322), PROJECT,
            OPERATIONAL_RUN, artifact, hash(323)
        );
    }

    private static void seedSemanticAttempt(
        Statement statement,
        UUID attempt,
        int attemptNumber,
        boolean tokenUsageConfirmed
    ) throws SQLException {
        seedSemanticAttempt(
            statement, attempt, attemptNumber, tokenUsageConfirmed,
            ATTRIBUTION_PROVIDER, ATTRIBUTION_MODEL
        );
    }

    private static void seedSemanticAttempt(
        Statement statement,
        UUID attempt,
        int attemptNumber,
        boolean tokenUsageConfirmed,
        String provider,
        String model
    ) throws SQLException {
        statement.executeUpdate("""
            INSERT INTO push_semantic_stage_attempts (
                id, row_evaluation_id, semantic_batch_id, semantic_task_type,
                candidate_ref, attempt_number, status, model_fingerprint,
                prompt_version, rubric_version, output_schema_version,
                semantic_execution_id, input_fingerprint,
                output_fingerprint, evaluator_version_id, input_tokens,
                output_tokens, latency_millis, started_at, completed_at
            ) VALUES (
                '%s', '%s', '%s', 'CONFIGURABLE_EVALUATOR_EXECUTE', NULL,
                %d, 'COMPLETED', '%s', 'prompt-v753', 'rubric-v753',
                'schema-v753', '%s', '%s', '%s',
                '%s', 100, 20, 500, '2026-08-30T12:00:00Z',
                '2026-08-30T12:00:00.500Z'
            )
            """.formatted(
            attempt, OPERATIONAL_EVALUATION, OPERATIONAL_BATCH, attemptNumber,
            hash(230 + attemptNumber), uuid(230 + attemptNumber),
            hash(240 + attemptNumber), hash(250 + attemptNumber),
            versionOne.id()
        ));
        String tokenValues = tokenUsageConfirmed
            ? "TRUE, 100, 20" : "FALSE, NULL, NULL";
        statement.executeUpdate("""
            INSERT INTO push_semantic_llm_exchanges (
                attempt_id, project_id, run_id, semantic_batch_id,
                semantic_task_type, model_name, prompt_version,
                request_text, response_text, unavailable_reason,
                created_at, provider_name, token_usage_confirmed,
                input_tokens, output_tokens
            ) VALUES (
                '%s', '%s', '%s', '%s',
                'CONFIGURABLE_EVALUATOR_EXECUTE', '%s', 'prompt-v753',
                'Evaluate exact V753 lineage', '{"outcome":"COMPLIANT"}',
                NULL, '2026-08-30T12:00:00Z', '%s', %s
            )
            """.formatted(
            attempt, PROJECT, OPERATIONAL_RUN, OPERATIONAL_BATCH,
            model, provider, tokenValues
        ));
    }

    private static void seedSharedSemanticAttempt(
        Statement statement,
        UUID attempt,
        int attemptNumber
    ) throws SQLException {
        statement.executeUpdate("""
            INSERT INTO push_semantic_stage_attempts (
                id, row_evaluation_id, semantic_batch_id, semantic_task_type,
                candidate_ref, attempt_number, status, model_fingerprint,
                prompt_version, rubric_version, output_schema_version,
                semantic_execution_id, input_fingerprint,
                output_fingerprint, evaluator_version_id, input_tokens,
                output_tokens, latency_millis, started_at, completed_at
            ) VALUES (
                '%s', '%s', '%s', 'CLAIM_EXTRACT', NULL,
                %d, 'COMPLETED', '%s', 'prompt-v753', 'rubric-v753',
                'schema-v753', '%s', '%s', '%s',
                NULL, 100, 20, 500, '2026-08-30T12:00:00Z',
                '2026-08-30T12:00:00.500Z'
            )
            """.formatted(
            attempt, OPERATIONAL_EVALUATION, ALLOCATION_BATCH, attemptNumber,
            hash(330 + attemptNumber), uuid(330 + attemptNumber),
            hash(340 + attemptNumber), hash(350 + attemptNumber)
        ));
    }

    private static void seedSharedConfigurableAttempt(
        Statement statement,
        UUID attempt,
        int attemptNumber
    ) throws SQLException {
        statement.executeUpdate("""
            INSERT INTO push_semantic_stage_attempts (
                id, row_evaluation_id, semantic_batch_id, semantic_task_type,
                candidate_ref, attempt_number, status, model_fingerprint,
                prompt_version, rubric_version, output_schema_version,
                semantic_execution_id, input_fingerprint,
                output_fingerprint, evaluator_version_id, input_tokens,
                output_tokens, latency_millis, started_at, completed_at
            ) VALUES (
                '%s', '%s', '%s', 'CONFIGURABLE_EVALUATOR_EXECUTE', NULL,
                %d, 'RUNNING', '%s', 'prompt-v753', 'rubric-v753',
                'schema-v753', '%s', '%s', NULL,
                NULL, 0, 0, 0, '2026-08-30T12:00:00Z', NULL
            )
            """.formatted(
            attempt, OPERATIONAL_EVALUATION, OPERATIONAL_BATCH, attemptNumber,
            hash(360 + attemptNumber), uuid(360 + attemptNumber),
            hash(370 + attemptNumber)
        ));
    }

    private static String sharedSemanticExchangeSql() {
        return """
            INSERT INTO push_semantic_llm_exchanges (
                attempt_id, project_id, run_id, semantic_batch_id,
                semantic_task_type, model_name, prompt_version,
                request_text, response_text, unavailable_reason,
                created_at, provider_name, token_usage_confirmed,
                input_tokens, output_tokens
            ) VALUES (
                '%s', '%s', '%s', '%s', 'CLAIM_EXTRACT',
                '%s', 'prompt-v753', 'Evaluate shared V753 lineage',
                '{"outcome":"COMPLIANT"}', NULL,
                '2026-08-30T12:00:00Z', '%s', TRUE, 100, 20
            )
            """.formatted(
            ALLOCATION_ATTEMPT, PROJECT, OPERATIONAL_RUN, ALLOCATION_BATCH,
            ATTRIBUTION_MODEL, ATTRIBUTION_PROVIDER
        );
    }

    private static String sharedConfigurableExchangeSql() {
        return """
            INSERT INTO push_semantic_llm_exchanges (
                attempt_id, project_id, run_id, semantic_batch_id,
                semantic_task_type, model_name, prompt_version,
                request_text, response_text, unavailable_reason,
                created_at, provider_name, token_usage_confirmed,
                input_tokens, output_tokens
            ) VALUES (
                '%s', '%s', '%s', '%s',
                'CONFIGURABLE_EVALUATOR_EXECUTE', '%s', 'prompt-v753',
                'Evaluate shared configurable V753 lineage',
                '{"outcome":"COMPLIANT"}', NULL,
                COALESCE((
                    SELECT max(member.created_at) + interval '1 second'
                      FROM push_evaluator_quality_attempt_members member
                     WHERE member.project_id = '%s'
                       AND member.run_id = '%s'
                       AND member.attempt_id = '%s'
                ), '2026-08-30T12:00:01Z'),
                '%s', TRUE, 100, 20
            )
            """.formatted(
            SHARED_ADAPTER_ATTEMPT, PROJECT, OPERATIONAL_RUN,
            OPERATIONAL_BATCH, ATTRIBUTION_MODEL, PROJECT, OPERATIONAL_RUN,
            SHARED_ADAPTER_ATTEMPT, ATTRIBUTION_PROVIDER
        );
    }

    private static void seedRateCard(
        Statement statement,
        UUID id,
        String effectiveFrom,
        String effectiveUntil,
        char content
    ) throws SQLException {
        String until = effectiveUntil == null
            ? "NULL" : "'" + effectiveUntil + "'";
        statement.executeUpdate("""
            INSERT INTO push_evaluator_quality_rate_card_versions (
                id, provider, model, currency, input_token_rate,
                output_token_rate, effective_from, effective_until,
                content_hash, created_by, created_at
            ) VALUES (
                '%s', '%s', '%s', '%s', 1, 2, '%s', %s,
                repeat('%s', 64), 'qa-rate-owner', '2026-08-30T11:00:00Z'
            )
            """.formatted(
            id, ATTRIBUTION_PROVIDER, ATTRIBUTION_MODEL, CURRENCY,
            effectiveFrom, until, content
        ));
    }

    private static String attributionSql(
        UUID attempt,
        UUID version,
        String provider,
        String model,
        UUID rateCard,
        String status
    ) {
        String rateCardValue = rateCard == null
            ? "NULL" : "'" + rateCard + "'";
        return """
            INSERT INTO push_evaluator_quality_attempt_attributions (
                project_id, run_id, attempt_id, evaluator_version_id,
                attribution_status, provider, model, currency,
                rate_card_version_id, created_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', '%s', '%s', '%s', %s,
                '2026-08-30T12:00:01Z'
            )
            """.formatted(
            PROJECT, OPERATIONAL_RUN, attempt, version, status, provider,
            model, CURRENCY, rateCardValue
        );
    }

    private static String singleAllocationMemberSql() {
        return """
            INSERT INTO push_evaluator_quality_attempt_members (
                project_id, run_id, attempt_id, evaluator_version_id,
                allocation_method, allocation_fraction, created_at
            ) VALUES (
                '%s', '%s', '%s', '%s',
                'EQUAL_BY_BOUND_EVALUATOR_V1', 0.5,
                '2026-08-30T12:00:00Z'
            )
            """.formatted(
            PROJECT, OPERATIONAL_RUN, ALLOCATION_ATTEMPT, versionOne.id()
        );
    }

    private static String allocationMembersSql() {
        return """
            WITH requested(evaluator_version_id) AS (
                VALUES ('%s'::UUID), ('%s'::UUID), ('%s'::UUID)
            ), ranked AS (
                SELECT evaluator_version_id,
                       row_number() OVER (
                           ORDER BY evaluator_version_id
                       ) AS position,
                       count(*) OVER () AS total,
                       trunc(1::NUMERIC / count(*) OVER (), 16)
                           AS base_fraction
                  FROM requested
            )
            INSERT INTO push_evaluator_quality_attempt_members (
                project_id, run_id, attempt_id, evaluator_version_id,
                allocation_method, allocation_fraction, created_at
            )
            SELECT '%s', '%s', '%s', evaluator_version_id,
                   'EQUAL_BY_BOUND_EVALUATOR_V1',
                   CASE
                       WHEN position = total THEN
                           1 - base_fraction * (total - 1)
                       ELSE base_fraction
                   END,
                   '2026-08-30T12:00:00Z'
              FROM ranked
            """.formatted(
            versionOne.id(), allocationVersionTwo.id(),
            allocationVersionThree.id(), PROJECT, OPERATIONAL_RUN,
            ALLOCATION_ATTEMPT
        );
    }

    private static String allocationAttributionSql() {
        return """
            INSERT INTO push_evaluator_quality_attempt_attributions (
                project_id, run_id, attempt_id, evaluator_version_id,
                attribution_status, provider, model, currency,
                rate_card_version_id, created_at
            ) VALUES
                (
                    '%s', '%s', '%s', '%s', 'ALLOCATED', '%s', '%s',
                    '%s', '%s',
                    '2026-08-30T12:00:01Z'
                ),
                (
                    '%s', '%s', '%s', '%s', 'ALLOCATED', '%s', '%s',
                    '%s', '%s',
                    '2026-08-30T12:00:01Z'
                ),
                (
                    '%s', '%s', '%s', '%s', 'ALLOCATED', '%s', '%s',
                    '%s', '%s',
                    '2026-08-30T12:00:01Z'
                )
            """.formatted(
            PROJECT, OPERATIONAL_RUN, ALLOCATION_ATTEMPT, versionOne.id(),
            ATTRIBUTION_PROVIDER, ATTRIBUTION_MODEL, CURRENCY,
            ATTRIBUTION_RATE_CARD, PROJECT, OPERATIONAL_RUN,
            ALLOCATION_ATTEMPT, allocationVersionTwo.id(),
            ATTRIBUTION_PROVIDER, ATTRIBUTION_MODEL, CURRENCY,
            ATTRIBUTION_RATE_CARD, PROJECT, OPERATIONAL_RUN,
            ALLOCATION_ATTEMPT, allocationVersionThree.id(),
            ATTRIBUTION_PROVIDER, ATTRIBUTION_MODEL, CURRENCY,
            ATTRIBUTION_RATE_CARD
        );
    }

    private static String unavailableAttributionSql() {
        return """
            INSERT INTO push_evaluator_quality_attempt_attributions (
                project_id, run_id, attempt_id, evaluator_version_id,
                attribution_status, provider, model, currency,
                rate_card_version_id, created_at
            ) VALUES (
                '%s', '%s', '%s', '%s', 'UNAVAILABLE', '%s', '%s', '%s',
                NULL, '2026-08-30T12:00:01Z'
            )
            """.formatted(
            PROJECT, OPERATIONAL_RUN, UNCONFIRMED_ATTEMPT, versionOne.id(),
            ATTRIBUTION_PROVIDER, ATTRIBUTION_MODEL, CURRENCY
        );
    }

    private static String legacyUsageFactSql(
        UUID id,
        UUID attempt,
        String status,
        String provider,
        String model,
        UUID rateCard,
        String createdAt
    ) {
        String rateCardValue = rateCard == null
            ? "NULL" : "'" + rateCard + "'";
        String allocationValues = status.equals("EXACT")
            ? "'DIRECT_ATTEMPT_V1', 1" : "NULL, NULL";
        String usageValues = status.equals("EXACT")
            ? "100, 20, 500, 0.000140" : "100, 20, 500, NULL";
        return """
            INSERT INTO push_evaluator_quality_usage_facts (
                id, attempt_id, observation_id, project_id, evaluator_code,
                evaluator_version_id, rate_card_version_id,
                attribution_status, allocation_method, allocation_fraction,
                input_tokens, output_tokens, latency_ms, attributed_cost,
                provider, model, currency, created_at
            )
            SELECT '%s', '%s', observation.id, observation.project_id,
                   observation.evaluator_code, '%s', %s, '%s', %s,
                   %s, '%s', '%s', 'USD', '%s'
              FROM push_evaluator_quality_observations observation
             WHERE observation.project_id = '%s'
               AND observation.evaluator_code = '%s'
             ORDER BY observation.created_at, observation.id
             LIMIT 1
            """.formatted(
            id, attempt, versionOne.id(), rateCardValue, status,
            allocationValues, usageValues, provider, model, createdAt,
            PROJECT, evaluator
        );
    }

    private static UUID rotateRateCard(
        UUID id,
        String provider,
        String model,
        String effectiveFrom,
        char content
    ) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                 SELECT rotate_push_evaluator_quality_rate_card(
                     '%s', '%s', '%s', 'USD', 1, 2, NULL, NULL,
                     '%s', repeat('%s', 64), 'qa-rate-owner', '%s'
                 )
                 """.formatted(
                 id, provider, model, effectiveFrom, content, NOW
             ))) {
            assertThat(rows.next()).isTrue();
            return rows.getObject(1, UUID.class);
        }
    }

    private static void assertSqlRejected(String sql, String message) {
        Throwable failure = catchThrowable(() -> {
            try (Connection connection = connection();
                 Statement statement = connection.createStatement()) {
                statement.executeUpdate(sql);
            }
        });
        assertThat(rootMessage(failure)).containsIgnoringCase(message);
    }

    private static long scalar(String sql) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(sql)) {
            assertThat(rows.next()).isTrue();
            return rows.getLong(1);
        }
    }

    private static boolean booleanScalar(String sql) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(sql)) {
            assertThat(rows.next()).isTrue();
            return rows.getBoolean(1);
        }
    }

    private static String text(String sql) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(sql)) {
            assertThat(rows.next()).isTrue();
            return rows.getString(1);
        }
    }

    private static void withStatement(SqlAction action) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            action.execute(statement);
        }
    }

    @FunctionalInterface
    private interface SqlAction {
        void execute(Statement statement) throws SQLException;
    }

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection(
            POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
            POSTGRES.getPassword()
        );
    }

    private static String r2dbcUrl() {
        return "r2dbc:postgresql://" + POSTGRES.getUsername()
            + ":" + POSTGRES.getPassword() + "@" + POSTGRES.getHost()
            + ":" + POSTGRES.getMappedPort(5432) + "/"
            + POSTGRES.getDatabaseName();
    }

    private static String rootMessage(Throwable failure) {
        assertThat(failure).isNotNull();
        StringBuilder messages = new StringBuilder();
        Throwable current = failure;
        while (current != null) {
            if (current.getMessage() != null) {
                messages.append(current.getMessage()).append('\n');
            }
            current = current.getCause();
        }
        return messages.toString();
    }

    private static String hash(int seed) {
        return String.format("%064x", seed);
    }

    private static String sqlJson(String json) {
        return json.replace("'", "''");
    }

    private static UUID uuid(int suffix) {
        return UUID.fromString(String.format(
            "75310000-0000-0000-0000-%012d", suffix
        ));
    }
}
