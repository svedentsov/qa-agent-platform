package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetPort;
import com.svedentsov.qa.pushquality.dataset.application
    .PushDatasetTestRunPort.RevisionItemSnapshot;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.*;
import com.svedentsov.qa.pushquality.dataset.infrastructure
    .PostgresPushDatasetRepository;
import com.svedentsov.qa.pushquality.dataset.infrastructure
    .PostgresPushDatasetTestRunRepository;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPolicyService;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityCanonicalizer;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenProgramPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetAnnotationPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetReleasePort;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenPipelineRunPort;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure
    .PostgresPushGoldenDatasetRepository;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure
    .PostgresPushGoldenDatasetAnnotationRepository;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure
    .PostgresPushGoldenDatasetReleaseRepository;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure
    .PostgresPushEvaluatorQualityComparisonRepository;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure
    .PostgresPushGoldenProgramRepository;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure
    .PostgresPushGoldenPipelineRunRepository;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
    .NormalizedContent;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenOverlapFingerprint;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import io.r2dbc.pool.ConnectionPool;
import io.r2dbc.pool.ConnectionPoolConfiguration;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("push-quality-postgres")
class PostgresPushGoldenProgramRepositoryPostgresTest {

    private static final String RUNTIME_PASSWORD = "qa-runtime-test";
    private static final String PGVECTOR_IMAGE =
        "pgvector/pgvector:pg16@sha256:"
            + "1d533553fefe4f12e5d80c7b80622ba0c382abb5758856f"
            + "52983d8789179f0fb";
    private static final UUID PROJECT = UUID.fromString(
        "75700000-0000-4000-8000-000000000001"
    );
    private static final UUID OTHER_PROJECT = UUID.fromString(
        "75700000-0000-4000-8000-000000000002"
    );
    private static final UUID PROFILE = UUID.fromString(
        "75700000-0000-4000-8000-000000000003"
    );
    private static final UUID PUBLICATION = UUID.fromString(
        "75700000-0000-4000-8000-000000000004"
    );
    private static final UUID NO_HUMANS_PROJECT = UUID.fromString(
        "75700000-0000-4000-8000-000000000006"
    );
    private static final UUID NO_HUMANS_PROFILE = UUID.fromString(
        "75700000-0000-4000-8000-000000000007"
    );
    private static final UUID NO_HUMANS_PUBLICATION = UUID.fromString(
        "75700000-0000-4000-8000-000000000008"
    );
    private static final UUID DRAFT_GUARD_PROJECT = UUID.fromString(
        "75700000-0000-4000-8000-000000000009"
    );
    private static final UUID DRAFT_GUARD_PROFILE = UUID.fromString(
        "75700000-0000-4000-8000-000000000010"
    );
    private static final UUID DRAFT_GUARD_PUBLICATION = UUID.fromString(
        "75700000-0000-4000-8000-000000000020"
    );
    private static final UUID PIPELINE_RECOVERY_PROJECT = UUID.fromString(
        "75781500-0000-4000-8000-000000000001"
    );
    private static final UUID PIPELINE_RECOVERY_PROFILE = UUID.fromString(
        "75781500-0000-4000-8000-000000000002"
    );
    private static final UUID PIPELINE_RECOVERY_PUBLICATION = UUID.fromString(
        "75781500-0000-4000-8000-000000000003"
    );
    private static final UUID PIPELINE_CONCURRENCY_PROJECT = UUID.fromString(
        "75782100-0000-4000-8000-000000000001"
    );
    private static final UUID PIPELINE_CONCURRENCY_PROFILE = UUID.fromString(
        "75782100-0000-4000-8000-000000000002"
    );
    private static final UUID PIPELINE_CONCURRENCY_PUBLICATION = UUID.fromString(
        "75782100-0000-4000-8000-000000000003"
    );
    private static final UUID REVIEWER_A = UUID.fromString(
        "75700000-0000-4000-8000-000000000011"
    );
    private static final UUID REVIEWER_B = UUID.fromString(
        "75700000-0000-4000-8000-000000000012"
    );
    private static final UUID ADJUDICATOR = UUID.fromString(
        "75700000-0000-4000-8000-000000000013"
    );
    private static final UUID QA_LEAD = UUID.fromString(
        "75700000-0000-4000-8000-000000000014"
    );
    private static final UUID CURATOR = UUID.fromString(
        "75700000-0000-4000-8000-000000000015"
    );

    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>(
            DockerImageName.parse(PGVECTOR_IMAGE)
                .asCompatibleSubstituteFor("postgres")
        )
            .withDatabaseName("push_golden_repository")
            .withUsername("qa")
            .withPassword("qa");

    private static PostgresPushGoldenProgramRepository repository;
    private static PostgresPushGoldenProgramRepository runtimeRepository;
    private static PostgresPushGoldenPipelineRunRepository pipelineRepository;
    private static PostgresPushGoldenDatasetRepository datasetRepository;
    private static PostgresPushGoldenDatasetAnnotationRepository
        datasetAnnotationRepository;
    private static PostgresPushGoldenDatasetReleaseRepository
        datasetReleaseRepository;
    private static PostgresPushDatasetTestRunRepository
        datasetTestRunRepository;
    private static PostgresPushDatasetRepository mutableDatasetRepository;
    private static PostgresPushEvaluatorQualityComparisonRepository
        comparisonRepository;
    private static ObjectMapper objectMapper;
    private static TransactionalOperator fixtureTransactions;
    private static DatabaseClient fixtureDatabase;
    private static R2dbcTransactionManager fixtureTransactionManager;
    private static DatabaseClient runtimeDatabase;
    private static R2dbcTransactionManager runtimeTransactionManager;
    private static CatalogSnapshot expectedCatalog;
    private static ConnectionPool fixturePool;
    private static ConnectionPool runtimePool;

    @BeforeAll
    static void migrateAndSeed() throws Exception {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute(
                "CREATE ROLE qa_runtime LOGIN PASSWORD '"
                    + RUNTIME_PASSWORD + "'"
            );
        }
        var migrationConfiguration = Flyway.configure()
            .dataSource(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
            )
            .locations("classpath:db/migration")
            .outOfOrder(true)
            .validateOnMigrate(false);
        // Optional historical target for demonstrating a forward regression
        // against the uncorrected schema, only in this disposable fixture.
        String targetVersion = System.getenv("QA_GOLDEN_TEST_MIGRATION_TARGET");
        if (targetVersion != null && !targetVersion.isBlank()) {
            if (!List.of("774", "775").contains(targetVersion)) {
                throw new IllegalArgumentException("Unsupported Golden regression fixture migration target");
            }
            migrationConfiguration.target(targetVersion);
        }
        Flyway flyway = migrationConfiguration.load();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);
        flyway.validate();

        seedAuthoritativeProjectFixture();
        expectedCatalog = readCatalogSnapshot();
        ConnectionFactory connectionFactory = ConnectionFactories.get(
            "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                + POSTGRES.getPassword() + "@" + POSTGRES.getHost()
                + ":" + POSTGRES.getMappedPort(5432) + "/"
                + POSTGRES.getDatabaseName()
        );
        fixturePool = new ConnectionPool(ConnectionPoolConfiguration.builder(connectionFactory)
            .initialSize(0).maxSize(8).maxAcquireTime(Duration.ofSeconds(30)).build());
        DatabaseClient database = DatabaseClient.create(fixturePool);
        objectMapper = new ObjectMapper().findAndRegisterModules();
        R2dbcTransactionManager transactions =
            new R2dbcTransactionManager(fixturePool);
        fixtureDatabase = database;
        fixtureTransactionManager = transactions;
        fixtureTransactions = TransactionalOperator.create(transactions);
        repository = new PostgresPushGoldenProgramRepository(
            database, objectMapper, transactions
        );
        pipelineRepository = new PostgresPushGoldenPipelineRunRepository(
            database, transactions
        );
        ConnectionFactory runtimeConnectionFactory = ConnectionFactories.get(
            "r2dbc:postgresql://qa_runtime:" + RUNTIME_PASSWORD + "@"
                + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432)
                + "/" + POSTGRES.getDatabaseName()
        );
        runtimePool = new ConnectionPool(ConnectionPoolConfiguration.builder(runtimeConnectionFactory)
            .initialSize(0).maxSize(8).maxAcquireTime(Duration.ofSeconds(30)).build());
        runtimeDatabase = DatabaseClient.create(runtimePool);
        runtimeTransactionManager = new R2dbcTransactionManager(runtimePool);
        runtimeRepository = new PostgresPushGoldenProgramRepository(
            runtimeDatabase, objectMapper, runtimeTransactionManager
        );
        datasetRepository = new PostgresPushGoldenDatasetRepository(
            database, objectMapper, transactions
        );
        datasetAnnotationRepository =
            new PostgresPushGoldenDatasetAnnotationRepository(
                database, objectMapper, transactions
            );
        datasetReleaseRepository =
            new PostgresPushGoldenDatasetReleaseRepository(
                database, objectMapper, transactions
            );
        datasetTestRunRepository = new PostgresPushDatasetTestRunRepository(
            database, objectMapper, transactions
        );
        mutableDatasetRepository = new PostgresPushDatasetRepository(
            database, objectMapper, transactions
        );
        comparisonRepository =
            new PostgresPushEvaluatorQualityComparisonRepository(
                database, transactions, objectMapper
            );
    }

    @AfterAll
    static void stopPostgres() {
        try {
            if (runtimePool != null) runtimePool.disposeLater().block(Duration.ofSeconds(30));
        } finally {
            try {
                if (fixturePool != null) fixturePool.disposeLater().block(Duration.ofSeconds(30));
            } finally {
                POSTGRES.stop();
            }
        }
    }

    @Test
    void retiredGoldenControlWriterIsAbsentFromCurrentSchema() throws Exception {
        assertThat(count("""
            SELECT count(*) FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace
             WHERE n.nspname='public' AND p.proname='push_quality_golden_record_ai_control_v771'
            """)).isZero();
    }

    @Test
    void plaintextLocatorsHaveOneCanonicalColumnAndPreserveSnapshotHashFormat() throws Exception {
        assertThat(count("""
            SELECT count(*) FROM information_schema.columns
             WHERE table_schema='public' AND column_name='encrypted_artifact_locator'
            """)).isZero();
        assertThat(count("""
            SELECT count(*) FROM information_schema.columns
             WHERE table_schema='public' AND column_name='artifact_locator'
               AND table_name IN ('push_content_revisions','push_quality_annotation_frame_units',
                 'push_quality_golden_source_items','push_quality_golden_dataset_imports',
                 'push_quality_golden_dataset_source_items','push_quality_golden_execution_candidates')
            """)).isEqualTo(6);
        assertThat(count("""
            SELECT count(*) FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace
             WHERE n.nspname='public' AND p.prosrc LIKE '%encrypted_artifact_locator%'
            """)).isZero();
        assertThat(count("""
            SELECT count(*) FROM pg_proc
             WHERE oid='public.push_quality_golden_source_snapshot_v761(uuid,uuid)'::regprocedure
               AND prosrc LIKE '%encryptedArtifactLocator%'
               AND prosrc LIKE '%source.artifact_locator%'
            """)).isEqualTo(1);
    }

    @Test
    void aiOnlyImportedDatasetStopsBeforeNativePublicationWithoutSourceIntentFidelity() throws Exception {
        runAiManifestFixture(AiGoldenManifestLifecycleFixture.Scenario.NATIVE_ADMISSION_CONTROL_IMPORTED);
    }

    @Test
    void nativePacketsClaimExactAssignmentsAtomicallyUnderFencing() throws Exception {
        runAiManifestFixture(AiGoldenManifestLifecycleFixture.Scenario.NATIVE_PACKET_CLAIMS);
    }

    @Test
    void nativeReviewPacketPersistsOneHttpResponseAndAtomicallyReplaysVotes() throws Exception {
        runAiManifestFixture(AiGoldenManifestLifecycleFixture.Scenario.NATIVE_PACKET_EXECUTION,null,false,true);
    }

    @ParameterizedTest
    @EnumSource(value=AiGoldenManifestLifecycleFixture.Scenario.class,
        names={"NATIVE_WAVE_ANNOTATED","NATIVE_WAVE_UNKNOWN","NATIVE_WAVE_REJECTED"})
    void nativeWaveCoordinatorResumesExactPacketsAndReachesAnEvidenceBackedTerminal(AiGoldenManifestLifecycleFixture.Scenario scenario)
        throws Exception {
        runAiManifestFixture(scenario,null,false,true);
    }

    @Test
    void aiOnlyScheduledWaveStopsBeforeReadinessWithoutSourceIntentFidelity() throws Exception {
        runAiManifestFixture(AiGoldenManifestLifecycleFixture.Scenario.NATIVE_WAVE_SCHEDULED,null,false,true);
    }

    @Test
    void killedScheduledSpringWorkerRecoversInTwoJvmsWithoutRedispatch() throws Exception {
        runAiManifestFixture(AiGoldenManifestLifecycleFixture.Scenario.NATIVE_WAVE_FORKED,null,false,true);
    }

    @Test
    void aiOnlyPublicationWorkerIsNotStartedWithoutSourceIntentFidelity() throws Exception {
        runAiManifestFixture(AiGoldenManifestLifecycleFixture.Scenario.NATIVE_ADMISSION_CONTROL_PUBLICATION_FORK,null,false,true);
    }

    @Test
    void aiOnlyAdmissionStopsBeforeDispatchWithoutSourceIntentFidelity() throws Exception {
        runAiManifestFixture(AiGoldenManifestLifecycleFixture.Scenario.NATIVE_ADMISSION,null,false,true);
    }

    @Test
    void aiOnlyExpandedAdmissionStopsBeforeDispatchWithoutSourceIntentFidelity() throws Exception {
        runAiManifestFixture(AiGoldenManifestLifecycleFixture.Scenario.NATIVE_ADMISSION_EXPANSION,null,false,true);
    }

    @Test
    void aiOnlyReadyWaveStopsBeforePublicationWithoutSourceIntentFidelity() throws Exception {
        runAiManifestFixture(AiGoldenManifestLifecycleFixture.Scenario.NATIVE_ADMISSION_MATERIALIZE,null,false,true);
    }

    @Test
    void aiOnlyReadyRecoveryStopsBeforeReadinessWithoutSourceIntentFidelity() throws Exception {
        runAiManifestFixture(AiGoldenManifestLifecycleFixture.Scenario.NATIVE_READY_RECOVERY,null,false,true);
    }

    @Test
    void aiOnlyMultiWaveRecoveryStopsBeforeReadinessWithoutSourceIntentFidelity() throws Exception {
        runAiManifestFixture(AiGoldenManifestLifecycleFixture.Scenario.NATIVE_READY_MULTI_WAVE_RECOVERY,null,false,true);
    }

    @Test
    void nativeDatasetBackoffDoesNotBlockAnotherDatasetInTheSameProgram() throws Exception {
        runAiManifestFixture(AiGoldenManifestLifecycleFixture.Scenario.NATIVE_SCHEDULING,null,false,true);
    }

    @ParameterizedTest
    @EnumSource(value=AiGoldenManifestLifecycleFixture.Scenario.class,names={"NATIVE_ADMISSION_CONTROL_GENERATION","NATIVE_ADMISSION_CONTROL_MISMATCH"})
    void aiOnlyNativeControlStopsBeforeDispatchWithoutSourceIntentFidelity(AiGoldenManifestLifecycleFixture.Scenario scenario) throws Exception {
        runAiManifestFixture(scenario,null,false,true);
    }

    @Test
    void aiOnlyNativeControlRowConsumerStopsBeforeDispatchWithoutSourceIntentFidelity() throws Exception {
        runAiManifestFixture(AiGoldenManifestLifecycleFixture.Scenario.NATIVE_ADMISSION_CONTROL_ROW_CONSUMER,null,false,true);
    }

    @ParameterizedTest
    @EnumSource(value=AiGoldenManifestLifecycleFixture.Scenario.class,
        names={"NATIVE_ADMISSION_CONTROL_EXECUTION_RECOVERY","NATIVE_ADMISSION_CONTROL_EXECUTION_RECOVERY_DRAFT"})
    void aiOnlyNativeControlRecoveryStopsBeforeDispatchWithoutSourceIntentFidelity(AiGoldenManifestLifecycleFixture.Scenario scenario) throws Exception {
        runAiManifestFixture(scenario,null,false,true);
    }

    @ParameterizedTest
    @EnumSource(value=AiGoldenManifestLifecycleFixture.Scenario.class,names={"NATIVE_ADMISSION_CONTROL_RECOVERY","NATIVE_ADMISSION_CONTROL_UNPROVEN"})
    void aiOnlyNativeControlRecoveryPolicyStopsBeforeDispatchWithoutSourceIntentFidelity(AiGoldenManifestLifecycleFixture.Scenario scenario) throws Exception {
        runAiManifestFixture(scenario,null,false,true);
    }

    @ParameterizedTest
    @EnumSource(value = AiGoldenManifestLifecycleFixture.Scenario.class,
        names = {"NATIVE_ADMISSION_CONTROL_GENERATION", "NATIVE_ADMISSION_CONTROL_MISMATCH"})
    void aiOnlyNativeControlDoesNotMaterializeOrPublishWithoutSourceIntentFidelity(
        AiGoldenManifestLifecycleFixture.Scenario scenario) throws Exception {
        assertThat(runtimeDatabase.sql("""
                SELECT NOT has_table_privilege(current_user,
                    'public.push_quality_golden_dataset_release_candidates','UPDATE')
                   AND NOT has_table_privilege(current_user,
                    'public.push_quality_golden_dataset_release_candidates','DELETE') AS immutable
                """).map((row, ignored) -> row.get("immutable", Boolean.class)).one().block()).isTrue();
        // The production helper returns identifiers and hashes, never labels
        // or source values. Its old ACL fails before this lifecycle can run.
        assertThat(runtimeDatabase.sql("""
                SELECT public.push_quality_golden_ds_oracle_manifest_v769(:id) = '[]'::jsonb AS empty
                """).bind("id", UUID.randomUUID())
            .map((row, ignored) -> row.get("empty", Boolean.class)).one().block(Duration.ofSeconds(10))).isTrue();
        assertThat(fixtureDatabase.sql("""
                SELECT NOT p.prosecdef AND NOT EXISTS (
                    SELECT 1 FROM aclexplode(coalesce(p.proacl, acldefault('f', p.proowner))) acl
                     WHERE acl.grantee=0 AND acl.privilege_type='EXECUTE'
                ) AS bounded FROM pg_proc p
                 WHERE p.oid='public.push_quality_golden_ds_oracle_manifest_v769(uuid)'::regprocedure
                """).map((row, ignored) -> row.get("bounded", Boolean.class)).one().block()).isTrue();
        runAiManifestFixture(scenario, null, false, true);
    }

    private void runAiManifestFixture(AiGoldenManifestLifecycleFixture.Scenario scenario) throws Exception {
        runAiManifestFixture(scenario, null);
    }

    @Test
    void goldenImportMultipartPreservesErrorsAndCommandIdentity(
        @org.junit.jupiter.api.io.TempDir java.nio.file.Path artifacts
    ) throws Exception {
        runAiManifestFixture(AiGoldenManifestLifecycleFixture.Scenario.NATIVE_ADMISSION_CONTROL_IMPORTED, artifacts);
    }

    @Test
    void goldenImportRecoversDeletedHistoryWithServerVerifiedEvidence(
        @org.junit.jupiter.api.io.TempDir java.nio.file.Path artifacts
    ) throws Exception {
        runAiManifestFixture(AiGoldenManifestLifecycleFixture.Scenario.NATIVE_ADMISSION_CONTROL_IMPORTED, artifacts, true);
    }

    private void runAiManifestFixture(AiGoldenManifestLifecycleFixture.Scenario scenario,
        java.nio.file.Path importHttpArtifacts) throws Exception {
        runAiManifestFixture(scenario, importHttpArtifacts, false);
    }

    private void runAiManifestFixture(AiGoldenManifestLifecycleFixture.Scenario scenario,
        java.nio.file.Path importHttpArtifacts, boolean recoverWithIsolationEvidence) throws Exception {
        runAiManifestFixture(scenario, importHttpArtifacts, recoverWithIsolationEvidence, false);
    }

    private void runAiManifestFixture(AiGoldenManifestLifecycleFixture.Scenario scenario,
        java.nio.file.Path importHttpArtifacts, boolean recoverWithIsolationEvidence,
        boolean runtimeRelease) throws Exception {
        // The same native scenario is intentionally covered by more than one
        // test method.  Keep each invocation isolated in the shared
        // Testcontainers database; deterministic IDs here make a later method
        // collide with an earlier project's primary key instead of testing the
        // lifecycle itself.
        String scope = "golden-lifecycle:" + scenario.name() + ":http=" + (importHttpArtifacts != null)
            + ":evidence=" + recoverWithIsolationEvidence + ":runtime=" + runtimeRelease
            + ":invocation=" + UUID.randomUUID();
        UUID projectId = fixtureIdentity(scope, "project");
        UUID profileId = fixtureIdentity(scope, "profile");
        UUID publicationId = fixtureIdentity(scope, "publication");
        UUID programId = fixtureIdentity(scope, "program");
        UUID policyId = fixtureIdentity(scope, "policy");
        var evaluator = repository.listActiveLlmEvaluators(PROJECT, PUBLICATION)
            .filter(value -> "TOV_MESSAGE_SPECIFICITY".equals(value.evaluatorCode()))
            .single().block(Duration.ofSeconds(10));
        assertThat(evaluator).isNotNull();
        boolean nativeScheduling=scenario==AiGoldenManifestLifecycleFixture.Scenario.NATIVE_SCHEDULING;
        var peer=nativeScheduling ? repository.listActiveLlmEvaluators(PROJECT,PUBLICATION)
            .filter(value -> !value.evaluatorCode().equals(evaluator.evaluatorCode())).next().block(Duration.ofSeconds(10)):evaluator;
        // This fixture exercises the actual numeric evaluator, not an empty policy placeholder.
        var policy = objectMapper.createObjectNode();
        policy.putObject("outcomeMapping").put("PASS", "NEGATIVE").put("BLOCK", "POSITIVE");
        policy.putObject("numericOutcomeMapping").put("threshold", 0.75)
            .put("belowThreshold", "POSITIVE").put("atOrAboveThreshold", "NEGATIVE");
        var policyCanonicalizer = new PushEvaluatorQualityCanonicalizer(objectMapper);
        String frozenRuntime="runtime_configuration_json";
        String frozenPlan="execution_plan_digest";
        String projectName = "Positive AI Golden manifest fixture " + projectId;
        executeSql("""
            INSERT INTO test_case_projects(id,name,status,created_by)
            VALUES ('%s','%s','ACTIVE','golden-test');
            INSERT INTO project_memberships(project_id,user_id,granted_by,grant_reason)
            VALUES ('%s','%s','%s','Positive AI lifecycle initiating operator');
            """.formatted(projectId, projectName, projectId, CURATOR, CURATOR));
        var referenceInputs=objectMapper.createArrayNode();
        if (AiGoldenManifestLifecycleFixture.nativePipeline(scenario) && !scenario.name().startsWith("NATIVE_ADMISSION_CONTROL"))
            referenceInputs.add(NativeGoldenReviewPacketFixture.createPinnedReference(
                fixtureDatabase,fixtureTransactionManager,objectMapper,projectId));
        String frozenBindings="""
            (SELECT jsonb_agg(jsonb_set(binding,'{executionConfiguration,inputs}',
                (binding #> '{executionConfiguration,inputs}') || '%s'::JSONB) ORDER BY binding->>'evaluatorCode')
                FROM jsonb_array_elements(evaluator_bindings_json) binding WHERE binding->>'evaluatorCode' IN ('%s','%s'))
            """.formatted(referenceInputs,evaluator.evaluatorCode(),peer.evaluatorCode());
        if (scenario.name().startsWith("NATIVE_ADMISSION_CONTROL")) {
            var frozen=NativeGoldenControlRuntimeFixture.publication(fixtureDatabase,fixtureTransactionManager,objectMapper,
                projectId,profileId,evaluator,referenceInputs);
            frozenRuntime="'"+policyCanonicalizer.canonicalJson(frozen.runtime()).replace("'","''")+"'::JSONB";
            frozenPlan="'"+frozen.planDigest()+"'";
            frozenBindings="'"+policyCanonicalizer.canonicalJson(java.util.List.of(frozen.binding())).replace("'","''")+"'::JSONB";
        }
        executeSql("""
            INSERT INTO push_evaluation_profiles(id,project_id,name,version,status,profile_schema_version,
                platform_profile,brand_policy,rules_json,thresholds_json,model_capability_profile,config_fingerprint,created_by)
            SELECT '%s','%s','Single evaluator AI fixture',version,status,profile_schema_version,
                platform_profile,brand_policy,rules_json,thresholds_json,model_capability_profile,config_fingerprint,created_by
            FROM push_evaluation_profiles WHERE id='%s';
            INSERT INTO push_evaluator_profile_publications(id,project_id,profile_id,profile_version,publication_version,
                evaluator_bindings_json,execution_plan_digest,published_by,published_at,runtime_configuration_json)
            SELECT '%s','%s','%s',profile_version,publication_version,
                %s,
                %s,published_by,published_at,%s
            FROM push_evaluator_profile_publications WHERE id='%s';
            INSERT INTO push_evaluator_quality_policy_versions(id,project_id,evaluator_code,version_number,
                status,task_type,risk_mode,primary_metric,policy_json,content_hash,author_id,created_at,published_at)
            SELECT '%s','%s',evaluator_code,version_number,
                status,task_type,risk_mode,primary_metric,'%s'::JSONB,'%s',author_id,created_at,published_at
            FROM push_evaluator_quality_policy_versions WHERE id='%s';
            """.formatted(profileId, projectId, PROFILE,
                publicationId, projectId, profileId, frozenBindings,frozenPlan,frozenRuntime,PUBLICATION,
                policyId, projectId, policyCanonicalizer.canonicalJson(policy), policyCanonicalizer.sha256(policy),
                evaluator.publishedPolicyVersionId()));
        if (nativeScheduling) executeSql("""
            INSERT INTO push_evaluator_quality_policy_versions(id,project_id,evaluator_code,version_number,
                status,task_type,risk_mode,primary_metric,policy_json,content_hash,author_id,created_at,published_at)
            SELECT '%s','%s',evaluator_code,version_number,status,task_type,risk_mode,primary_metric,
                policy_json,content_hash,author_id,created_at,published_at
            FROM push_evaluator_quality_policy_versions WHERE id='%s';
            """.formatted(fixtureIdentity(scope,"peer-policy"),projectId,peer.publishedPolicyVersionId()));
        var profile = repository.findPublication(projectId, publicationId).block(Duration.ofSeconds(10));
        var projectEvaluators = repository.listActiveLlmEvaluators(projectId, publicationId)
            .filter(value -> value.evaluatorCode().equals(evaluator.evaluatorCode()) || value.evaluatorCode().equals(peer.evaluatorCode()))
            .collectList().block(Duration.ofSeconds(10));
        var draft = command(projectId, programId, UUID.randomUUID(),
            goldenHash(programId, "ai-manifest-draft-key"), goldenHash(programId, "ai-manifest-draft-request"),
            profile, projectEvaluators, false);
        repository.createDraft(draft).block(Duration.ofSeconds(30));
        var target = datasetRepository.list(projectId, programId).filter(value -> value.evaluatorCode().equals(evaluator.evaluatorCode()))
            .single().block(Duration.ofSeconds(10));
        if (nativeScheduling) {
            var peerTarget=datasetRepository.list(projectId,programId).filter(value -> value.evaluatorCode().equals(peer.evaluatorCode()))
                .single().block(Duration.ofSeconds(10));
            AiGoldenManifestLifecycleFixture.run(POSTGRES,fixtureDatabase,fixtureTransactionManager,objectMapper,projectId,programId,
                target,CURATOR,AiGoldenManifestLifecycleFixture.Scenario.NATIVE_SCHEDULING,runtimeDatabase,runtimeTransactionManager);
            AiGoldenManifestLifecycleFixture.run(POSTGRES,fixtureDatabase,fixtureTransactionManager,objectMapper,projectId,programId,
                peerTarget,CURATOR,AiGoldenManifestLifecycleFixture.Scenario.NATIVE_SCHEDULING_PEER,runtimeDatabase,runtimeTransactionManager);
            NativeGoldenAdmissionFixture.scheduling(runtimeDatabase,runtimeTransactionManager,objectMapper,projectId,programId,CURATOR);
            return;
        }
        if (importHttpArtifacts != null) {
            GoldenDatasetImportHttpFixture.run(POSTGRES, fixtureDatabase, fixtureTransactionManager,
                objectMapper, projectId, target, CURATOR, importHttpArtifacts, recoverWithIsolationEvidence);
        } else {
            AiGoldenManifestLifecycleFixture.run(POSTGRES, fixtureDatabase, fixtureTransactionManager,
                objectMapper, projectId, programId, target, CURATOR, scenario,
                runtimeRelease ? runtimeDatabase : fixtureDatabase,
                runtimeRelease ? runtimeTransactionManager : fixtureTransactionManager);
        }
    }

    @Test
    void readsExactGoldenPreflightFromCleanHeadSchema() {
        PushGoldenProgramPort.ProfilePublication publication =
            repository.findPublication(PROJECT, PUBLICATION)
                .block(Duration.ofSeconds(10));
        assertThat(publication).isNotNull();
        assertThat(publication.profileId()).isEqualTo(PROFILE);
        assertThat(publication.profileVersion()).isEqualTo(1L);
        assertThat(publication.bindingCount())
            .isEqualTo(expectedCatalog.totalBindingCount());

        List<PushGoldenProgramPort.EvaluatorCandidate> evaluators =
            repository.listActiveLlmEvaluators(PROJECT, PUBLICATION)
                .collectList().block(Duration.ofSeconds(10));
        assertThat(evaluators).isNotNull()
            .hasSize(expectedCatalog.llmEvaluatorCount());
        assertThat(catalogDigest(evaluators))
            .isEqualTo(expectedCatalog.llmCatalogDigest());
        assertThat(evaluators)
            .extracting(PushGoldenProgramPort.EvaluatorCandidate::evaluatorCode)
            .contains(
                "TOV_PERSONALIZATION_CONFIDENCE",
                "TOV_SENSITIVE_INFERENCE_DISCLOSURE",
                "TOV_PRODUCT_SCENARIO_FIT"
            );
        assertThat(evaluators).allSatisfy(value -> {
            assertThat(value.productionVersionId()).isNotNull();
            assertThat(value.productionVersionNumber()).isPositive();
            assertThat(value.contentDigest()).hasSize(64);
            assertThat(value.promptDigest()).hasSize(64);
            assertThat(value.profileBinding()).isNotNull();
            assertThat(value.profileBinding().path("evaluatorVersionId").asText())
                .isEqualTo(value.productionVersionId().toString());
            assertThat(value.publishedPolicyVersionId()).isNotNull();
        });

        PushGoldenProgramPort.ParticipantReadiness participants =
            repository.participantReadiness(PROJECT)
                .block(Duration.ofSeconds(10));
        assertThat(participants).isEqualTo(
            new PushGoldenProgramPort.ParticipantReadiness(
                6, 4, 4, 4, 5, true, true
            )
        );
        assertThat(repository.participantReadiness(OTHER_PROJECT)
            .block(Duration.ofSeconds(10))).isEqualTo(
            new PushGoldenProgramPort.ParticipantReadiness(
                4, 1, 1, 1, 1, false, false
            )
        );

        List<PushGoldenProgramPort.EligibleParticipant> eligible = repository
            .listEligibleParticipants(PROJECT, CURATOR)
            .collectList().block(Duration.ofSeconds(10));
        assertThat(eligible).isNotNull().hasSize(4);
        assertThat(eligible)
            .extracting(PushGoldenProgramPort.EligibleParticipant::userId)
            .containsExactlyInAnyOrder(
                REVIEWER_A, REVIEWER_B, ADJUDICATOR, QA_LEAD
            )
            .doesNotContain(CURATOR);
        assertThat(eligible).allSatisfy(value -> {
            assertThat(value.membershipId()).isNotNull();
            assertThat(value.displayName()).isNotBlank();
            assertThat(value.canAnnotate()).isTrue();
            assertThat(value.canAdjudicate()).isTrue();
            assertThat(value.canApprove()).isTrue();
        });

        PushGoldenProgramPort.ExistingEvidence evidence =
            repository.existingEvidence(PROJECT, PUBLICATION)
                .block(Duration.ofSeconds(10));
        assertThat(evidence).isEqualTo(
            new PushGoldenProgramPort.ExistingEvidence(
                0, 0, 0, null, null, null, null, 0
            )
        );

        assertThat(repository.findPublication(OTHER_PROJECT, PUBLICATION)
            .blockOptional(Duration.ofSeconds(10))).isEmpty();
    }

    @Test
    void createsEmptyIndependentDraftsWithoutHumanProjectMemberships()
        throws Exception {
        PushGoldenProgramPort.ParticipantReadiness participants =
            runtimeRepository
            .participantReadiness(NO_HUMANS_PROJECT)
            .block(Duration.ofSeconds(10));
        assertThat(participants).isEqualTo(
            new PushGoldenProgramPort.ParticipantReadiness(
                0, 0, 0, 0, 0, false, false
            )
        );

        PushGoldenProgramPort.ProfilePublication profile = runtimeRepository
            .findPublication(NO_HUMANS_PROJECT, NO_HUMANS_PUBLICATION)
            .block(Duration.ofSeconds(10));
        List<PushGoldenProgramPort.EvaluatorCandidate> evaluators =
            runtimeRepository
            .listActiveLlmEvaluators(
                NO_HUMANS_PROJECT, NO_HUMANS_PUBLICATION
            ).collectList().block(Duration.ofSeconds(10));
        assertThat(profile).isNotNull();
        assertThat(evaluators).isNotNull().isNotEmpty();

        UUID programId = UUID.fromString(
            "76900000-0000-4000-8000-000000000071"
        );
        PushGoldenProgramPort.CreateDraft create = command(
            NO_HUMANS_PROJECT, programId,
            UUID.fromString("76900000-0000-4000-8000-000000000072"),
            goldenHash(programId, "no-humans-draft-key"),
            goldenHash(programId, "no-humans-draft-request"),
            profile, evaluators, false
        );

        PushGoldenProgramPort.DraftProgram created = runtimeRepository
            .createDraft(create).block(Duration.ofSeconds(30));
        List<PushGoldenDatasetPort.DatasetSummary> datasets =
            datasetRepository.list(NO_HUMANS_PROJECT, programId)
                .collectList().block(Duration.ofSeconds(20));

        assertThat(created).isNotNull();
        assertThat(created.evaluatorPlanCount()).isEqualTo(evaluators.size());
        assertThat(datasets).isNotNull().hasSize(evaluators.size());
        assertThat(datasets)
            .extracting(PushGoldenDatasetPort.DatasetSummary::evaluatorCode)
            .doesNotHaveDuplicates();
        assertThat(datasets)
            .extracting(PushGoldenDatasetPort.DatasetSummary::evaluatorPlanId)
            .doesNotHaveDuplicates();
        assertThat(datasets)
            .extracting(
                PushGoldenDatasetPort.DatasetSummary
                    ::anchorEvaluatorVersionId
            ).doesNotHaveDuplicates();
        assertThat(datasets).allSatisfy(dataset -> {
            assertThat(dataset.projectId()).isEqualTo(NO_HUMANS_PROJECT);
            assertThat(dataset.programId()).isEqualTo(programId);
            assertThat(dataset.status()).isEqualTo("DRAFT");
            assertThat(dataset.aggregateRevision()).isOne();
            assertThat(dataset.participantCount()).isZero();
            assertThat(dataset.sourceItemCount()).isZero();
            assertThat(dataset.currentWaveNumber()).isZero();
            assertThat(dataset.labeledCount()).isZero();
            assertThat(dataset.sourceCutoffAt()).isNull();
            assertThat(dataset.readinessHash()).isNull();
            assertThat(dataset.publishedDatasetId()).isNull();
            assertThat(dataset.publishedRevisionId()).isNull();
        });
        assertThat(count("""
            SELECT count(*)
              FROM project_memberships membership
              JOIN iam_users actor ON actor.id = membership.user_id
             WHERE membership.project_id =
                   '75700000-0000-4000-8000-000000000006'
               AND membership.revoked_at IS NULL
               AND actor.account_type = 'HUMAN'
            """)).isZero();
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_golden_dataset_participants
             WHERE golden_dataset_id IN (
                 SELECT id FROM push_quality_golden_datasets
                  WHERE program_id =
                        '76900000-0000-4000-8000-000000000071'
             )
            """)).isZero();
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_golden_dataset_source_items
             WHERE golden_dataset_id IN (
                 SELECT id FROM push_quality_golden_datasets
                  WHERE program_id =
                        '76900000-0000-4000-8000-000000000071'
             )
            """)).isZero();
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_golden_dataset_annotation_units
             WHERE golden_dataset_id IN (
                 SELECT id FROM push_quality_golden_datasets
                  WHERE program_id =
                        '76900000-0000-4000-8000-000000000071'
             )
            """)).isZero();
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_golden_dataset_oracles
             WHERE golden_dataset_id IN (
                 SELECT id FROM push_quality_golden_datasets
                  WHERE program_id =
                        '76900000-0000-4000-8000-000000000071'
             )
            """)).isZero();

        PushGoldenProgramPort.DraftProgram replayed = runtimeRepository
            .createDraft(create).block(Duration.ofSeconds(30));
        List<UUID> replayedDatasetIds = datasetRepository
            .list(NO_HUMANS_PROJECT, programId)
            .map(PushGoldenDatasetPort.DatasetSummary::id)
            .collectList().block(Duration.ofSeconds(20));
        assertThat(replayed).isNotNull();
        assertThat(replayed.id()).isEqualTo(created.id());
        assertThat(replayed.idempotentReplay()).isTrue();
        assertThat(replayedDatasetIds).containsExactlyElementsOf(
            datasets.stream().map(PushGoldenDatasetPort.DatasetSummary::id)
                .toList()
        );

        PushGoldenDatasetPort.DatasetSummary target = datasets.getFirst();
        var registrySnapshot = objectMapper.createObjectNode()
            .put("schemaVersion",
                "push-quality-golden-dataset-registry-v1")
            .put("projectId", NO_HUMANS_PROJECT.toString())
            .put("programId", programId.toString())
            .put("goldenDatasetId", target.id().toString())
            .put("evaluatorCode", target.evaluatorCode());
        List<PushGoldenDatasetPort.ParticipantAssignment> unbackedRoster =
            List.of(
                unbackedParticipant(REVIEWER_A, "REVIEWER_A"),
                unbackedParticipant(REVIEWER_B, "REVIEWER_B"),
                unbackedParticipant(ADJUDICATOR, "ADJUDICATOR"),
                unbackedParticipant(QA_LEAD, "QA_LEAD"),
                unbackedParticipant(CURATOR, "CURATOR")
            );
        var freeze = new PushGoldenDatasetPort.FreezeRegistry(
            UUID.randomUUID(),
            NO_HUMANS_PROJECT,
            target.id(),
            1,
            unbackedRoster,
            registrySnapshot,
            goldenHash(target.id(), "no-humans-freeze-request"),
            goldenHash(target.id(), "no-humans-freeze-key"),
            CURATOR.toString(),
            CURATOR,
            UUID.randomUUID(),
            Instant.parse("2026-09-06T00:27:00Z"),
            null
        );

        assertThatThrownBy(() -> datasetRepository.freezeRegistry(freeze)
            .block(Duration.ofSeconds(20)))
            .isInstanceOf(PushQualityFailure.class)
            .hasMessageContaining(
                "GOLDEN_DATASET_PARTICIPANT_ROSTER_CONFLICT"
            );
        assertThat(datasetRepository.find(NO_HUMANS_PROJECT, target.id())
            .block(Duration.ofSeconds(10)))
            .satisfies(unchanged -> {
                assertThat(unchanged).isNotNull();
                assertThat(unchanged.status()).isEqualTo("DRAFT");
                assertThat(unchanged.aggregateRevision()).isOne();
                assertThat(unchanged.participantCount()).isZero();
                assertThat(unchanged.sourceCutoffAt()).isNull();
            });
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_golden_dataset_participants
             WHERE golden_dataset_id = '%s'
            """.formatted(target.id()))).isZero();
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_golden_dataset_events
             WHERE golden_dataset_id = '%s'
               AND event_type = 'GOLDEN_DATASET_REGISTRY_FROZEN'
            """.formatted(target.id()))).isZero();
    }

    @Test
    void guardsThenAtomicallyCreatesSuccessorWithoutLosingReplay()
        throws Exception {
        PushGoldenProgramPort.ProfilePublication profile = repository
            .findPublication(DRAFT_GUARD_PROJECT, DRAFT_GUARD_PUBLICATION)
            .block(Duration.ofSeconds(10));
        List<PushGoldenProgramPort.EvaluatorCandidate> evaluators = repository
            .listActiveLlmEvaluators(
                DRAFT_GUARD_PROJECT, DRAFT_GUARD_PUBLICATION
            ).collectList().block(Duration.ofSeconds(10));
        assertThat(profile).isNotNull();
        assertThat(evaluators).isNotNull().isNotEmpty();

        UUID firstProgramId = UUID.fromString(
            "76900000-0000-4000-8000-000000000081"
        );
        PushGoldenProgramPort.CreateDraft first = command(
            DRAFT_GUARD_PROJECT, firstProgramId,
            UUID.fromString("76900000-0000-4000-8000-000000000082"),
            goldenHash(firstProgramId, "guard-first-key"),
            goldenHash(firstProgramId, "guard-first-request"),
            profile, evaluators, false
        );
        PushGoldenProgramPort.DraftProgram created = repository
            .createDraft(first).block(Duration.ofSeconds(30));
        PushGoldenProgramPort.DraftProgram replayed = repository
            .createDraft(first).block(Duration.ofSeconds(30));

        assertThat(created).isNotNull();
        assertThat(replayed).isNotNull();
        assertThat(replayed.id()).isEqualTo(created.id());
        assertThat(replayed.idempotentReplay()).isTrue();
        UUID cancelledDatasetId = datasetRepository.list(
                DRAFT_GUARD_PROJECT, firstProgramId
            )
            .next()
            .map(PushGoldenDatasetPort.DatasetSummary::id)
            .block(Duration.ofSeconds(10));
        assertThat(cancelledDatasetId).isNotNull();
        assertThat(repository.existingEvidence(
            DRAFT_GUARD_PROJECT, DRAFT_GUARD_PUBLICATION
        ).block(Duration.ofSeconds(10)))
            .satisfies(evidence -> assertThat(
                evidence.activeGoldenDatasetCount()
            ).isEqualTo(evaluators.size()));

        UUID blockedProgramId = UUID.fromString(
            "76900000-0000-4000-8000-000000000083"
        );
        PushGoldenProgramPort.CreateDraft blocked = command(
            DRAFT_GUARD_PROJECT, blockedProgramId,
            UUID.fromString("76900000-0000-4000-8000-000000000084"),
            goldenHash(blockedProgramId, "guard-second-key"),
            goldenHash(blockedProgramId, "guard-second-request"),
            profile, evaluators, false
        );
        assertThatThrownBy(() -> repository.createDraft(blocked)
            .block(Duration.ofSeconds(20)))
            .isInstanceOf(PushQualityFailure.class)
            .hasMessageContaining(
                "GOLDEN_ACTIVE_DATASET_REPLACEMENT_REQUIRED"
            );

        assertThat(count("""
            SELECT count(*) FROM push_quality_golden_programs
             WHERE id = '76900000-0000-4000-8000-000000000083'
            """)).isZero();
        assertThat(count("""
            SELECT count(*) FROM push_quality_golden_evaluator_plans
             WHERE program_id = '76900000-0000-4000-8000-000000000083'
            """)).isZero();
        assertThat(count("""
            SELECT count(*) FROM push_quality_golden_datasets
             WHERE program_id = '76900000-0000-4000-8000-000000000083'
            """)).isZero();

        var successorCommand = new PushGoldenProgramPort.CreateSuccessorDraft(
            blocked, firstProgramId, created.aggregateRevision()
        );
        UUID competingProgramId = UUID.fromString(
            "76900000-0000-4000-8000-000000000085"
        );
        PushGoldenProgramPort.CreateDraft competingDraft = command(
            DRAFT_GUARD_PROJECT, competingProgramId,
            UUID.fromString("76900000-0000-4000-8000-000000000086"),
            goldenHash(competingProgramId, "guard-competing-key"),
            goldenHash(competingProgramId, "guard-competing-request"),
            profile, evaluators, false
        );
        var competingCommand = new PushGoldenProgramPort.CreateSuccessorDraft(
            competingDraft, firstProgramId, created.aggregateRevision()
        );
        record SuccessorAttempt(
            PushGoldenProgramPort.CreateSuccessorDraft command,
            PushGoldenProgramPort.DraftProgram result,
            Throwable error
        ) {
        }
        List<SuccessorAttempt> attempts = reactor.core.publisher.Flux.merge(
            repository.createSuccessorDraft(successorCommand)
                .map(value -> new SuccessorAttempt(
                    successorCommand, value, null
                ))
                .onErrorResume(error -> reactor.core.publisher.Mono.just(
                    new SuccessorAttempt(successorCommand, null, error)
                )),
            repository.createSuccessorDraft(competingCommand)
                .map(value -> new SuccessorAttempt(
                    competingCommand, value, null
                ))
                .onErrorResume(error -> reactor.core.publisher.Mono.just(
                    new SuccessorAttempt(competingCommand, null, error)
                ))
        ).collectList().block(Duration.ofSeconds(60));

        assertThat(attempts).isNotNull().hasSize(2);
        assertThat(attempts).filteredOn(value -> value.result() != null)
            .singleElement();
        assertThat(attempts).filteredOn(value -> value.error() != null)
            .singleElement()
            .satisfies(value -> {
                assertThat(value.error()).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) value.error()).code())
                    .isEqualTo("GOLDEN_SUCCESSOR_PREDECESSOR_CONFLICT");
            });
        SuccessorAttempt winner = attempts.stream()
            .filter(value -> value.result() != null)
            .findFirst().orElseThrow();
        PushGoldenProgramPort.DraftProgram successor = winner.result();
        PushGoldenProgramPort.DraftProgram successorReplay = repository
            .createSuccessorDraft(winner.command())
            .block(Duration.ofSeconds(30));

        assertThat(successor).isNotNull();
        assertThat(successor.id()).isIn(blockedProgramId, competingProgramId);
        assertThat(successor.idempotentReplay()).isFalse();
        assertThat(successorReplay).isNotNull();
        assertThat(successorReplay.id()).isEqualTo(successor.id());
        assertThat(successorReplay.idempotentReplay()).isTrue();
        assertThat(datasetRepository.findLatestProgramId(DRAFT_GUARD_PROJECT)
            .block(Duration.ofSeconds(10))).isEqualTo(successor.id());
        assertThat(datasetRepository.find(
                DRAFT_GUARD_PROJECT, cancelledDatasetId
            ).block(Duration.ofSeconds(10)))
            .isNull();
        assertThat(count("""
            SELECT count(*) FROM push_quality_golden_programs
             WHERE id = '76900000-0000-4000-8000-000000000081'
               AND status = 'CANCELLED'
               AND aggregate_revision = 2
            """)).isOne();
        assertThat(count("""
            SELECT count(*) FROM push_quality_golden_datasets
             WHERE program_id = '76900000-0000-4000-8000-000000000081'
               AND status = 'CANCELLED'
            """)).isEqualTo(evaluators.size());
        assertThat(count("""
            SELECT count(*) FROM push_quality_golden_datasets
             WHERE program_id = '%s'
               AND status = 'DRAFT'
            """.formatted(successor.id()))).isEqualTo(evaluators.size());
        assertThat(count("""
            SELECT count(*) FROM push_quality_golden_programs
             WHERE id IN (
                 '76900000-0000-4000-8000-000000000083',
                 '76900000-0000-4000-8000-000000000085'
             )
            """)).isOne();
        assertThat(count("""
            SELECT count(*) FROM push_quality_golden_dataset_events
             WHERE golden_dataset_id IN (
                 SELECT id FROM push_quality_golden_datasets
                  WHERE program_id =
                        '76900000-0000-4000-8000-000000000081'
             )
               AND event_type = 'GOLDEN_DATASET_REPLACED_BY_SUCCESSOR'
               AND to_status = 'CANCELLED'
            """)).isEqualTo(evaluators.size());
        assertThat(count("""
            SELECT count(*) FROM push_quality_golden_program_events
             WHERE program_id = '76900000-0000-4000-8000-000000000081'
               AND event_type = 'PROGRAM_REPLACED_BY_SUCCESSOR'
               AND to_status = 'CANCELLED'
            """)).isOne();
        assertThat(repository.existingEvidence(
            DRAFT_GUARD_PROJECT, DRAFT_GUARD_PUBLICATION
        ).block(Duration.ofSeconds(10)))
            .satisfies(evidence -> {
                assertThat(evidence.latestProgramId())
                    .isEqualTo(successor.id());
                assertThat(evidence.activeGoldenDatasetCount())
                    .isEqualTo(evaluators.size());
            });
    }

    @Test
    void persistsFencedMonotonicGoldenPipelineProgressAcrossRecovery()
        throws Exception {
        PushGoldenProgramPort.ProfilePublication profile = repository
            .findPublication(
                PIPELINE_RECOVERY_PROJECT, PIPELINE_RECOVERY_PUBLICATION
            )
            .block(Duration.ofSeconds(10));
        List<PushGoldenProgramPort.EvaluatorCandidate> evaluators = repository
            .listActiveLlmEvaluators(
                PIPELINE_RECOVERY_PROJECT, PIPELINE_RECOVERY_PUBLICATION
            )
            .collectList().block(Duration.ofSeconds(10));
        assertThat(profile).isNotNull();
        assertThat(evaluators).isNotNull().isNotEmpty();

        UUID programId = UUID.fromString(
            "76900000-0000-4000-8000-000000000815"
        );
        repository.createDraft(command(
            PIPELINE_RECOVERY_PROJECT, programId,
            UUID.fromString("76900000-0000-4000-8000-000000000816"),
            goldenHash(programId, "pipeline-draft-key"),
            goldenHash(programId, "pipeline-draft-request"),
            profile, evaluators, false
        )).block(Duration.ofSeconds(30));

        Instant startedAt = Instant.parse("2026-09-11T20:00:00Z");
        String configuration = goldenHash(programId, "configuration");
        String request = goldenHash(programId, "pipeline-request");
        String idempotency = goldenHash(programId, "pipeline-key");
        UUID runId = UUID.fromString(
            "76900000-0000-4000-8000-000000000817"
        );
        UUID firstToken = UUID.fromString(
            "76900000-0000-4000-8000-000000000818"
        );
        var first = pipelineRepository.startOrResume(
            new PushGoldenPipelineRunPort.StartCommand(
                runId, PIPELINE_RECOVERY_PROJECT, programId,
                configuration, request,
                idempotency, "golden-worker-a", firstToken,
                evaluators.size(), startedAt, startedAt.plusSeconds(1_200)
            )
        ).block(Duration.ofSeconds(20));
        assertThat(first).isNotNull();
        assertThat(first.revision()).isOne();
        assertThat(first.fenceGeneration()).isPositive();
        assertThat(first.datasets()).hasSize(evaluators.size());
        assertThat(first.idempotentReplay()).isFalse();

        UUID ignoredReplayToken = UUID.fromString(
            "76900000-0000-4000-8000-000000000819"
        );
        var replay = pipelineRepository.startOrResume(
            new PushGoldenPipelineRunPort.StartCommand(
                runId, PIPELINE_RECOVERY_PROJECT, programId,
                configuration, request,
                idempotency, "golden-worker-a", ignoredReplayToken,
                evaluators.size(), startedAt.plusSeconds(10),
                startedAt.plusSeconds(1_210)
            )
        ).block(Duration.ofSeconds(20));
        assertThat(replay).isNotNull();
        assertThat(replay.idempotentReplay()).isTrue();
        assertThat(replay.fencingToken()).isEqualTo(firstToken);
        assertThat(replay.fenceGeneration())
            .isEqualTo(first.fenceGeneration());

        List<PushGoldenPipelineRunPort.DatasetProgress> sourceProgress =
            first.datasets().stream().map(value ->
                new PushGoldenPipelineRunPort.DatasetProgress(
                    value.goldenDatasetId(), value.evaluatorCode(),
                    "SOURCE", 3, "RUNNING", 0, 600, null,
                    value.revision(), startedAt.plusSeconds(20)
                )
            ).toList();
        var heartbeat = new PushGoldenPipelineRunPort.HeartbeatCommand(
            runId, PIPELINE_RECOVERY_PROJECT, first.revision(),
            "golden-worker-a",
            firstToken, first.fenceGeneration(), "SOURCE", 3, "RUNNING",
            1, evaluators.size(), 600, 30,
            sourceProgress.get(0).evaluatorCode(), null,
            startedAt.plusSeconds(20), startedAt.plusSeconds(1_220),
            sourceProgress
        );
        var advanced = pipelineRepository.heartbeat(heartbeat)
            .block(Duration.ofSeconds(20));
        assertThat(advanced).isNotNull();
        assertThat(advanced.revision()).isEqualTo(2);
        assertThat(advanced.stage()).isEqualTo("SOURCE");
        assertThat(advanced.sourceItemCount()).isEqualTo(600);

        assertThatThrownBy(() -> pipelineRepository.heartbeat(heartbeat)
            .block(Duration.ofSeconds(20)))
            .hasMessageContaining("GOLDEN_PIPELINE_HEARTBEAT_STALE_OR_FENCED");

        UUID recoveredToken = UUID.fromString(
            "76900000-0000-4000-8000-000000000820"
        );
        Instant recoveredAt = startedAt.plusSeconds(1_300);
        var recovered = pipelineRepository.startOrResume(
            new PushGoldenPipelineRunPort.StartCommand(
                runId, PIPELINE_RECOVERY_PROJECT, programId,
                configuration, request,
                idempotency, "golden-worker-b", recoveredToken,
                evaluators.size(), recoveredAt,
                recoveredAt.plusSeconds(1_200)
            )
        ).block(Duration.ofSeconds(20));
        assertThat(recovered).isNotNull();
        assertThat(recovered.idempotentReplay()).isTrue();
        assertThat(recovered.revision()).isEqualTo(3);
        assertThat(recovered.fenceGeneration())
            .isGreaterThan(first.fenceGeneration());
        assertThat(recovered.fencingToken()).isEqualTo(recoveredToken);

        var fencedOldOwner = new PushGoldenPipelineRunPort.HeartbeatCommand(
            runId, PIPELINE_RECOVERY_PROJECT, recovered.revision(),
            "golden-worker-a",
            firstToken, first.fenceGeneration(), "SOURCE", 3, "RUNNING",
            2, evaluators.size(), 1_200, 60,
            sourceProgress.get(0).evaluatorCode(), null,
            recoveredAt.plusSeconds(1), recoveredAt.plusSeconds(1_201),
            sourceProgress
        );
        assertThatThrownBy(() -> pipelineRepository
            .heartbeat(fencedOldOwner).block(Duration.ofSeconds(20)))
            .hasMessageContaining("GOLDEN_PIPELINE_HEARTBEAT_STALE_OR_FENCED");

        List<PushGoldenPipelineRunPort.DatasetProgress> completedProgress =
            recovered.datasets().stream().map(value ->
                new PushGoldenPipelineRunPort.DatasetProgress(
                    value.goldenDatasetId(), value.evaluatorCode(),
                    "COMPLETE", 12, "COMPLETED", 1, 1, null,
                    value.revision(), recoveredAt.plusSeconds(2)
                )
            ).toList();
        var completed = pipelineRepository.heartbeat(
            new PushGoldenPipelineRunPort.HeartbeatCommand(
                runId, PIPELINE_RECOVERY_PROJECT, recovered.revision(),
                "golden-worker-b",
                recoveredToken, recovered.fenceGeneration(), "COMPLETE", 12,
                "COMPLETED", evaluators.size(), evaluators.size(), 36_000,
                1_800, null, null, recoveredAt.plusSeconds(2),
                recoveredAt.plusSeconds(1_202), completedProgress
            )
        ).block(Duration.ofSeconds(20));
        assertThat(completed).isNotNull();
        assertThat(completed.status()).isEqualTo("COMPLETED");
        assertThat(completed.completedAt()).isEqualTo(
            recoveredAt.plusSeconds(2)
        );
        var history = pipelineRepository.listHistory(
            PIPELINE_RECOVERY_PROJECT, programId, 25
        ).collectList().block(Duration.ofSeconds(20));
        assertThat(history).isNotNull().containsExactly(completed);
        assertThat(history).allMatch(value ->
            !"RUNNING".equals(value.status())
                && value.completedAt() != null
        );
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_golden_pipeline_run_events
             WHERE run_id =
                 '76900000-0000-4000-8000-000000000817'
            """)).isEqualTo(4);

        UUID completedDatasetId = completed.datasets().getFirst()
            .goldenDatasetId();
        assertThatThrownBy(() -> executeSql("""
            UPDATE push_quality_golden_pipeline_run_datasets
               SET status = 'RUNNING', revision = revision + 1
             WHERE run_id =
                   '76900000-0000-4000-8000-000000000817'
               AND golden_dataset_id = '%s'
            """.formatted(completedDatasetId)))
            .isInstanceOf(java.sql.SQLException.class)
            .hasMessageContaining(
                "Golden pipeline dataset progress is non-monotonic"
            );
        assertThatThrownBy(() -> executeSql("""
            INSERT INTO push_quality_golden_pipeline_run_events (
                run_id, project_id, event_sequence, stage, status,
                stage_completed, stage_required, source_item_count,
                packet_count, worker_id, fence_generation, occurred_at
            ) VALUES (
                '76900000-0000-4000-8000-000000000817',
                '%s',
                999, 'COMPLETE', 'COMPLETED', %d, %d, 36000, 1800,
                'golden-worker-b', %d, '%s'
            )
            """.formatted(
                PIPELINE_RECOVERY_PROJECT,
                evaluators.size(), evaluators.size(),
                completed.fenceGeneration(), completed.updatedAt()
            )))
            .isInstanceOf(java.sql.SQLException.class)
            .hasMessageContaining(
                "Golden pipeline event does not match run revision"
            );

        assertThatThrownBy(() -> pipelineRepository.heartbeat(
            new PushGoldenPipelineRunPort.HeartbeatCommand(
                runId, PIPELINE_RECOVERY_PROJECT, completed.revision(),
                "golden-worker-b",
                recoveredToken, recovered.fenceGeneration(), "COMPLETE", 12,
                "COMPLETED", evaluators.size(), evaluators.size(), 36_000,
                1_800, null, null, recoveredAt.plusSeconds(3),
                recoveredAt.plusSeconds(1_203), completedProgress
            )
        ).block(Duration.ofSeconds(20)))
            .hasMessageContaining("GOLDEN_PIPELINE_HEARTBEAT_STALE_OR_FENCED");
    }

    @Test
    void admitsExactlyOneOfTwoConcurrentGoldenPipelineOwners()
        throws Exception {
        PushGoldenProgramPort.ProfilePublication profile = repository
            .findPublication(
                PIPELINE_CONCURRENCY_PROJECT,
                PIPELINE_CONCURRENCY_PUBLICATION
            )
            .block(Duration.ofSeconds(10));
        List<PushGoldenProgramPort.EvaluatorCandidate> evaluators = repository
            .listActiveLlmEvaluators(
                PIPELINE_CONCURRENCY_PROJECT,
                PIPELINE_CONCURRENCY_PUBLICATION
            )
            .collectList().block(Duration.ofSeconds(10));
        assertThat(profile).isNotNull();
        assertThat(evaluators).isNotNull().isNotEmpty();

        UUID programId = UUID.fromString(
            "76900000-0000-4000-8000-000000000821"
        );
        repository.createDraft(command(
            PIPELINE_CONCURRENCY_PROJECT, programId,
            UUID.fromString("76900000-0000-4000-8000-000000000822"),
            goldenHash(programId, "concurrent-owner-draft-key"),
            goldenHash(programId, "concurrent-owner-draft-request"),
            profile, evaluators, false
        )).block(Duration.ofSeconds(30));

        UUID runId = UUID.fromString(
            "76900000-0000-4000-8000-000000000823"
        );
        Instant observedAt = Instant.parse("2026-09-11T20:30:00Z");
        String configuration = goldenHash(
            programId, "concurrent-owner-configuration"
        );
        String request = goldenHash(
            programId, "concurrent-owner-request"
        );
        String idempotency = goldenHash(
            programId, "concurrent-owner-key"
        );
        var ownerA = pipelineRepository.startOrResume(
            new PushGoldenPipelineRunPort.StartCommand(
                runId, PIPELINE_CONCURRENCY_PROJECT, programId,
                configuration, request,
                idempotency, "golden-concurrent-a",
                UUID.fromString(
                    "76900000-0000-4000-8000-000000000824"
                ),
                evaluators.size(), observedAt,
                observedAt.plusSeconds(1_200)
            )
        ).materialize();
        var ownerB = pipelineRepository.startOrResume(
            new PushGoldenPipelineRunPort.StartCommand(
                runId, PIPELINE_CONCURRENCY_PROJECT, programId,
                configuration, request,
                idempotency, "golden-concurrent-b",
                UUID.fromString(
                    "76900000-0000-4000-8000-000000000825"
                ),
                evaluators.size(), observedAt,
                observedAt.plusSeconds(1_200)
            )
        ).materialize();

        var race = reactor.core.publisher.Mono.zip(ownerA, ownerB)
            .block(Duration.ofSeconds(40));
        assertThat(race).isNotNull();
        var first = race.getT1();
        var second = race.getT2();
        assertThat(first.isOnNext() ^ second.isOnNext()).isTrue();
        assertThat(first.isOnError() ^ second.isOnError()).isTrue();
        Throwable rejection = first.isOnError()
            ? first.getThrowable() : second.getThrowable();
        assertThat(rejection).isNotNull();
        assertThat(rejection.getMessage())
            .contains("GOLDEN_PIPELINE_LEASE_OWNED");
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_golden_pipeline_runs
             WHERE id = '76900000-0000-4000-8000-000000000823'
               AND status = 'RUNNING'
            """)).isOne();
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_golden_pipeline_run_datasets
             WHERE run_id =
                   '76900000-0000-4000-8000-000000000823'
            """)).isEqualTo(evaluators.size());
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_golden_pipeline_run_events
             WHERE run_id =
                   '76900000-0000-4000-8000-000000000823'
            """)).isOne();
    }

    @Test
    void createsOneIndependentDraftDatasetForEveryEvaluatorPlan()
        throws Exception {
        PushGoldenProgramPort.ProfilePublication profile = repository
            .findPublication(PROJECT, PUBLICATION)
            .block(Duration.ofSeconds(10));
        List<PushGoldenProgramPort.EvaluatorCandidate> evaluators = repository
            .listActiveLlmEvaluators(PROJECT, PUBLICATION)
            .collectList().block(Duration.ofSeconds(10));
        assertThat(profile).isNotNull();
        assertThat(evaluators).isNotNull().isNotEmpty();

        UUID programId = UUID.fromString(
            "76900000-0000-4000-8000-000000000001"
        );
        PushGoldenProgramPort.CreateDraft independent = command(
            programId,
            UUID.fromString("76900000-0000-4000-8000-000000000002"),
            goldenHash(programId, "per-evaluator-draft-key"),
            goldenHash(programId, "per-evaluator-draft-request"),
            profile, evaluators, false
        );

        PushGoldenProgramPort.DraftProgram result = repository
            .createDraft(independent).block(Duration.ofSeconds(30));

        assertThat(result).isNotNull();
        assertThat(result.id()).isEqualTo(programId);
        assertThat(result.evaluatorPlanCount()).isEqualTo(evaluators.size());
        assertThat(count("""
            SELECT count(*) FROM push_quality_golden_programs
             WHERE id = '76900000-0000-4000-8000-000000000001'
               AND workflow_model = 'PER_EVALUATOR_V1'
            """)).isOne();
        assertThat(count("""
            SELECT count(*) FROM push_quality_golden_datasets
             WHERE program_id = '76900000-0000-4000-8000-000000000001'
               AND status = 'DRAFT'
            """)).isEqualTo(evaluators.size());
        assertThat(count("""
            SELECT count(DISTINCT evaluator_code)
              FROM push_quality_golden_datasets
             WHERE program_id = '76900000-0000-4000-8000-000000000001'
            """)).isEqualTo(evaluators.size());
        assertThat(count("""
            SELECT count(*) FROM push_quality_golden_dataset_events
             WHERE golden_dataset_id IN (
                 SELECT id FROM push_quality_golden_datasets
                  WHERE program_id =
                    '76900000-0000-4000-8000-000000000001'
             )
               AND event_type = 'GOLDEN_DATASET_DRAFT_CREATED'
            """)).isEqualTo(evaluators.size());

        var target = datasetRepository.list(PROJECT, programId)
            .next().block(Duration.ofSeconds(10));
        assertThat(target).isNotNull();
        var workingTarget = datasetTestRunRepository.findGoldenWorkingTarget(
            PROJECT, target.id()
        ).block(Duration.ofSeconds(10));
        assertThat(workingTarget)
            .as("working dataset resolves only its server-bound Golden target")
            .isNotNull()
            .satisfies(value -> {
                assertThat(value.programId()).isEqualTo(programId);
                assertThat(value.profilePublicationId())
                    .isEqualTo(PUBLICATION);
                assertThat(value.evaluatorCode())
                    .isEqualTo(target.evaluatorCode());
                assertThat(value.evaluatorVersionId())
                    .isEqualTo(target.anchorEvaluatorVersionId());
                assertThat(value.evaluatorVersionNumber())
                    .isEqualTo(target.anchorEvaluatorVersionNumber());
            });
        var earlyWorkingRepository = new PostgresPushDatasetRepository(
            fixtureDatabase, objectMapper, fixtureTransactionManager);
        assertThat(earlyWorkingRepository.findDataset(PROJECT, target.id())
            .block(Duration.ofSeconds(10)))
            .as("ordinary CRUD workspace exists already in DRAFT")
            .isNotNull().satisfies(working -> {
                assertThat(working.itemCount()).isZero();
                assertThat(working.purpose()).isEqualTo(DatasetPurpose.CALIBRATION);
            });
        var registrySnapshot = objectMapper.createObjectNode()
            .put("schemaVersion", "push-quality-golden-dataset-registry-v1")
            .put("projectId", PROJECT.toString())
            .put("programId", programId.toString())
            .put("goldenDatasetId", target.id().toString())
            .put("evaluatorCode", target.evaluatorCode());
        UUID unauthorizedReviewer = UUID.fromString(
            "75700000-0000-4000-8000-000000000025"
        );
        List<PushGoldenDatasetPort.ParticipantAssignment>
            unauthorizedRoster = List.of(
                datasetParticipant(
                    target.id(), unauthorizedReviewer, "REVIEWER_A"
                ),
                datasetParticipant(target.id(), REVIEWER_B, "REVIEWER_B"),
                datasetParticipant(target.id(), ADJUDICATOR, "ADJUDICATOR"),
                datasetParticipant(target.id(), QA_LEAD, "QA_LEAD"),
                new PushGoldenDatasetPort.ParticipantAssignment(
                    UUID.randomUUID(),
                    null,
                    CURATOR,
                    "CURATOR",
                    "Independent curator for exact evaluator dataset.",
                    "HUMAN",
                    null
                )
            );
        var unauthorizedFreeze = new PushGoldenDatasetPort.FreezeRegistry(
            UUID.randomUUID(),
            PROJECT,
            target.id(),
            1,
            unauthorizedRoster,
            registrySnapshot,
            "1".repeat(64),
            "2".repeat(64),
            CURATOR.toString(),
            CURATOR,
            UUID.randomUUID(),
            Instant.parse("2026-09-06T00:28:00Z"),
            null
        );

        assertThatThrownBy(() -> datasetRepository
            .freezeRegistry(unauthorizedFreeze)
            .block(Duration.ofSeconds(20)))
            .hasStackTraceContaining(
                "HUMAN_INDEPENDENT Golden participant must satisfy the "
                    + "original human membership and permission rules"
            );
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_golden_dataset_participants
             WHERE golden_dataset_id = '%s'
            """.formatted(target.id()))).isZero();
        assertThat(datasetRepository.find(PROJECT, target.id())
            .block(Duration.ofSeconds(10)))
            .satisfies(value -> {
                assertThat(value).isNotNull();
                assertThat(value.status()).isEqualTo("DRAFT");
                assertThat(value.aggregateRevision()).isOne();
            });

        UUID reviewerWithoutMembership = UUID.fromString(
            "75700000-0000-4000-8000-000000000021"
        );
        List<PushGoldenDatasetPort.ParticipantAssignment>
            nonMemberRoster = List.of(
                new PushGoldenDatasetPort.ParticipantAssignment(
                    UUID.randomUUID(),
                    null,
                    reviewerWithoutMembership,
                    "REVIEWER_A",
                    "Must be an active project member.",
                    "HUMAN",
                    null
                ),
                datasetParticipant(target.id(), REVIEWER_B, "REVIEWER_B"),
                datasetParticipant(target.id(), ADJUDICATOR, "ADJUDICATOR"),
                datasetParticipant(target.id(), QA_LEAD, "QA_LEAD"),
                new PushGoldenDatasetPort.ParticipantAssignment(
                    UUID.randomUUID(),
                    null,
                    CURATOR,
                    "CURATOR",
                    "Independent curator for exact evaluator dataset.",
                    "HUMAN",
                    null
                )
            );
        var nonMemberFreeze = new PushGoldenDatasetPort.FreezeRegistry(
            UUID.randomUUID(),
            PROJECT,
            target.id(),
            1,
            nonMemberRoster,
            registrySnapshot,
            "3".repeat(64),
            "4".repeat(64),
            CURATOR.toString(),
            CURATOR,
            UUID.randomUUID(),
            Instant.parse("2026-09-06T00:29:00Z"),
            null
        );

        assertThatThrownBy(() -> datasetRepository
            .freezeRegistry(nonMemberFreeze)
            .block(Duration.ofSeconds(20)))
            .hasMessageContaining(
                "GOLDEN_DATASET_PARTICIPANT_ROSTER_CONFLICT"
            );
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_golden_dataset_participants
             WHERE golden_dataset_id = '%s'
            """.formatted(target.id()))).isZero();
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_golden_dataset_events
             WHERE golden_dataset_id = '%s'
               AND event_type = 'GOLDEN_DATASET_REGISTRY_FROZEN'
            """.formatted(target.id()))).isZero();

        List<com.svedentsov.qa.pushquality.evaluatorquality.application
            .PushGoldenDatasetPort.ParticipantAssignment> roster = List.of(
                datasetParticipant(target.id(), REVIEWER_A, "REVIEWER_A"),
                datasetParticipant(target.id(), REVIEWER_B, "REVIEWER_B"),
                datasetParticipant(target.id(), ADJUDICATOR, "ADJUDICATOR"),
                datasetParticipant(target.id(), QA_LEAD, "QA_LEAD"),
                new com.svedentsov.qa.pushquality.evaluatorquality.application
                    .PushGoldenDatasetPort.ParticipantAssignment(
                        UUID.randomUUID(),
                        null,
                        CURATOR,
                        "CURATOR",
                        "Independent curator for exact evaluator dataset.",
                        "HUMAN",
                        null
                    )
            );
        var freeze = new com.svedentsov.qa.pushquality.evaluatorquality
            .application.PushGoldenDatasetPort.FreezeRegistry(
                UUID.randomUUID(),
                PROJECT,
                target.id(),
                1,
                roster,
                registrySnapshot,
                "c".repeat(64),
                "d".repeat(64),
                CURATOR.toString(),
                CURATOR,
                UUID.randomUUID(),
                Instant.parse("2026-09-06T00:30:00Z"),
                null
            );

        var frozen = datasetRepository.freezeRegistry(freeze)
            .block(Duration.ofSeconds(20));
        var replay = datasetRepository.freezeRegistry(freeze)
            .block(Duration.ofSeconds(20));

        assertThat(frozen).isNotNull();
        assertThat(frozen.status()).isEqualTo("REGISTRY_FROZEN");
        assertThat(frozen.participantCount()).isEqualTo(5);
        assertThat(frozen.aggregateRevision()).isEqualTo(2);
        assertThat(frozen.registryHash()).hasSize(64);
        assertThat(frozen.sourceCutoffAt()).isEqualTo(freeze.occurredAt());
        assertThat(replay).isNotNull();
        assertThat(replay.goldenDatasetId()).isEqualTo(frozen.goldenDatasetId());
        assertThat(replay.idempotentReplay()).isTrue();
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_golden_dataset_participants
             WHERE golden_dataset_id = '%s'
               AND revoked_at IS NULL
            """.formatted(target.id()))).isEqualTo(5);
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_golden_dataset_events
             WHERE golden_dataset_id = '%s'
               AND event_type = 'GOLDEN_DATASET_REGISTRY_FROZEN'
            """.formatted(target.id()))).isOne();

        var sibling = datasetRepository.list(PROJECT, programId)
            .filter(value -> !value.id().equals(target.id()))
            .next().block(Duration.ofSeconds(10));
        assertThat(sibling).isNotNull();
        var targetAfterFreeze = datasetRepository.find(PROJECT, target.id())
            .block(Duration.ofSeconds(10));
        assertThat(targetAfterFreeze).isNotNull();
        assertThat(targetAfterFreeze.sourceCutoffAt())
            .isEqualTo(freeze.occurredAt());
        assertThat(sibling.sourceCutoffAt()).isNull();
        var frozenInputBinding = datasetRepository.findFrozenInputBinding(
            PROJECT, target.id()
        ).block(Duration.ofSeconds(10));
        assertThat(frozenInputBinding).isNotNull();
        assertThat(frozenInputBinding.path("evaluatorVersionId").asText())
            .isEqualTo(target.anchorEvaluatorVersionId().toString());
        assertThat(frozenInputBinding.path("executionConfiguration")
            .path("inputs").isArray()).isTrue();
        assertThat(datasetRepository.findFrozenInputBinding(
            PROJECT, sibling.id()
        ).block(Duration.ofSeconds(10))).isNull();
        assertThat(datasetRepository.findFrozenInputBinding(
            OTHER_PROJECT, target.id()
        ).block(Duration.ofSeconds(10))).isNull();
        UUID importId = UUID.fromString(
            "76900000-0000-4000-8000-000000000031"
        );
        Instant sourceCreatedAt = Instant.parse("2026-09-06T01:00:00Z");
        Instant importedAt = Instant.parse("2026-09-06T02:00:00Z");
        List<PushGoldenDatasetPort.ImportSourceItem> sourceItems =
            new ArrayList<>();
        for (int ordinal = 1; ordinal <= 120; ordinal++) {
            UUID sourceId = UUID.nameUUIDFromBytes(
                (target.id() + ":source:" + ordinal)
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8)
            );
            sourceItems.add(new PushGoldenDatasetPort.ImportSourceItem(
                sourceId, ordinal, "specificity-" + ordinal,
                sourceCreatedAt,
                "pushquality://projects/" + PROJECT
                    + "/golden-datasets/" + target.id() + "/source/"
                    + sourceId,
                goldenHash(target.id(), "exact-" + ordinal),
                goldenHash(target.id(), "normalized-" + ordinal),
                goldenHash(target.id(), "semantic-" + ordinal),
                goldenHash(target.id(), "template-" + ordinal),
                objectMapper.valueToTree(List.of("BASE")), false
            ));
        }
        var importManifest = objectMapper.createObjectNode()
            .put("schemaVersion",
                "push-quality-golden-dataset-import-manifest-v1")
            .put("goldenDatasetId", target.id().toString())
            .put("evaluatorCode", target.evaluatorCode())
            .put("rowCount", 120);
        UUID acceptedCandidateId = UUID.fromString(
            "76900000-0000-4000-8000-000000000033"
        );
        UUID excludedCandidateId = UUID.fromString(
            "76900000-0000-4000-8000-000000000034"
        );
        List<PushGoldenDatasetPort.OverlapCandidate> nearMatches = List.of(
            new PushGoldenDatasetPort.OverlapCandidate(
                acceptedCandidateId, sourceItems.getFirst().id(), "NEAR",
                "WORK_SYSTEM", "push-run:historical:row:1",
                goldenHash(target.id(), "near-candidate-1"), 0.93
            ),
            new PushGoldenDatasetPort.OverlapCandidate(
                excludedCandidateId, sourceItems.getFirst().id(), "NEAR",
                "EXISTING_DATASET", "dataset:historical:item:2",
                goldenHash(target.id(), "near-candidate-2"), 0.91
            )
        );
        var importCommand = new PushGoldenDatasetPort.ImportCorpus(
            importId,
            UUID.fromString("76900000-0000-4000-8000-000000000032"),
            target.id(), PROJECT, target.evaluatorCode(), 2,
            "specificity.csv", goldenHash(target.id(), "artifact"), 4096,
            "pushquality://projects/" + PROJECT + "/golden-datasets/"
                + target.id() + "/imports/" + importId,
            sourceCreatedAt, importManifest,
            goldenHash(target.id(), "import-request"),
            goldenHash(target.id(), "import-key"), CURATOR.toString(),
            CURATOR, UUID.randomUUID(), importedAt,
            sourceItems, nearMatches
        );

        // Exercise both arrival orders: immutable DB payload before source,
        // and source before payload. No dataset input is stored in a file.
        persistWorkingSourcePayload(target.id(), sourceItems.get(1).id());
        var imported = datasetRepository.importCorpus(importCommand)
            .block(Duration.ofSeconds(30));
        persistWorkingSourcePayload(target.id(), sourceItems.get(2).id());
        persistWorkingSourcePayload(target.id(), sourceItems.get(3).id());
        var earlyItems = earlyWorkingRepository.listItems(PROJECT, target.id())
            .collectList().block(Duration.ofSeconds(10));
        assertThat(earlyItems).hasSize(3);
        var editedEarlyItem = earlyItems.stream().filter(item -> item.input().id()
            .equals(sourceItems.get(2).id().toString())).findFirst().orElseThrow();
        var archivedEarlyItem = earlyItems.stream().filter(item -> item.input().id()
            .equals(sourceItems.get(3).id().toString())).findFirst().orElseThrow();
        var manualOracle = new Oracle(Decision.WARN, Map.of(target.evaluatorCode(),
            new EvaluatorExpectation(Decision.WARN, null, null, List.of())));
        var manualInput = new PushInput("Ручная правка", "Сохранённый текст",
            "ru-RU", "PUSH", "GOLDEN_WORKING");
        earlyWorkingRepository.updateItem(new PushDatasetPort.UpdateItemCommand(
            PROJECT, target.id(), editedEarlyItem.id(), editedEarlyItem.revision(),
            "Ручная правка", manualInput, manualOracle, LabelStatus.LABELED,
            ItemLifecycle.ACTIVE, "interactive-editor", Instant.now()
        )).block(Duration.ofSeconds(10));
        earlyWorkingRepository.updateItem(new PushDatasetPort.UpdateItemCommand(
            PROJECT, target.id(), archivedEarlyItem.id(), archivedEarlyItem.revision(),
            archivedEarlyItem.name(), archivedEarlyItem.input(), archivedEarlyItem.oracle(),
            archivedEarlyItem.labelStatus(), ItemLifecycle.ARCHIVED, "interactive-editor", Instant.now()
        )).block(Duration.ofSeconds(10));
        long earlyRevision = earlyWorkingRepository.findDataset(PROJECT, target.id())
            .block(Duration.ofSeconds(10)).revision();
        persistWorkingSourcePayload(target.id(), sourceItems.get(1).id());
        assertThat(earlyWorkingRepository.findDataset(PROJECT, target.id())
            .block(Duration.ofSeconds(10)).revision()).isEqualTo(earlyRevision);
        assertThat(earlyWorkingRepository.findDataset(OTHER_PROJECT, target.id())
            .block(Duration.ofSeconds(10))).isNull();
        var importedReplay = datasetRepository.importCorpus(importCommand)
            .block(Duration.ofSeconds(30));
        var storedImport = datasetRepository.findStoredCorpusImport(
            PROJECT, target.id(), importCommand.idempotencyKeyHash()
        ).block(Duration.ofSeconds(10));
        assertThat(storedImport).isNotNull();
        assertThat(storedImport.id()).isEqualTo(importCommand.id());
        assertThat(storedImport.importManifest()).isEqualTo(importManifest);
        assertThat(storedImport.requestFingerprint()).isEqualTo(importCommand.requestFingerprint());
        assertThat(storedImport.artifactLocator()).isEqualTo(importCommand.artifactLocator());
        assertThat(storedImport.importedBy()).isEqualTo(CURATOR.toString());
        assertThat(storedImport.importedByUserId()).isEqualTo(CURATOR);
        assertThat(storedImport.aiExecution()).isNull();
        assertThat(datasetRepository.findStoredCorpusImport(
            OTHER_PROJECT, target.id(), importCommand.idempotencyKeyHash()
        ).block(Duration.ofSeconds(10))).isNull();
        assertThat(datasetRepository.findStoredCorpusImport(
            PROJECT, sibling.id(), importCommand.idempotencyKeyHash()
        ).block(Duration.ofSeconds(10))).isNull();
        assertThat(datasetRepository.findStoredCorpusImport(
            PROJECT, target.id(), goldenHash(target.id(), "unknown-replay-key")
        ).block(Duration.ofSeconds(10))).isNull();
        var siblingAfter = datasetRepository.find(PROJECT, sibling.id())
            .block(Duration.ofSeconds(10));

        assertThat(imported).isNotNull();
        assertThat(imported.goldenDatasetId()).isEqualTo(target.id());
        assertThat(imported.evaluatorCode()).isEqualTo(target.evaluatorCode());
        assertThat(imported.status()).isEqualTo("CORPUS_IMPORTED");
        assertThat(imported.rowCount()).isEqualTo(120);
        assertThat(imported.eligibleCount()).isEqualTo(119);
        assertThat(imported.pendingNearSourceCount()).isOne();
        assertThat(imported.nearCandidateCount()).isEqualTo(2);
        assertThat(imported.aggregateRevision()).isEqualTo(3);
        assertThat(importedReplay).isNotNull();
        assertThat(importedReplay.id()).isEqualTo(imported.id());
        assertThat(importedReplay.idempotentReplay()).isTrue();
        assertThat(count("""
            SELECT count(*)
             FROM push_quality_golden_dataset_source_items
             WHERE golden_dataset_id = '%s'
               AND eligibility_status = 'ELIGIBLE'
            """.formatted(target.id()))).isEqualTo(119);
        assertThat(siblingAfter).isNotNull();
        assertThat(siblingAfter.status()).isEqualTo(sibling.status());
        assertThat(siblingAfter.aggregateRevision())
            .isEqualTo(sibling.aggregateRevision());
        assertThat(siblingAfter.sourceItemCount())
            .isEqualTo(sibling.sourceItemCount());

        List<PushGoldenDatasetPort.DatasetOverlapCandidate> queue =
            datasetRepository.listOverlapCandidates(
                PROJECT, target.id(), true
            ).collectList().block(Duration.ofSeconds(10));
        assertThat(queue).isNotNull().hasSize(2);
        assertThat(queue).extracting(
            PushGoldenDatasetPort.DatasetOverlapCandidate::goldenDatasetId
        ).containsOnly(target.id());
        assertThat(queue).extracting(
            PushGoldenDatasetPort.DatasetOverlapCandidate::evaluatorCode
        ).containsOnly(target.evaluatorCode());

        String acceptFingerprint = goldenHash(
            target.id(), "accept-near-review-request"
        );
        var acceptSnapshot = objectMapper.createObjectNode()
            .put("schemaVersion",
                "push-quality-golden-dataset-overlap-review-v1")
            .put("goldenDatasetId", target.id().toString())
            .put("evaluatorCode", target.evaluatorCode())
            .put("candidateId", acceptedCandidateId.toString())
            .put("decision", "ACCEPT_NOT_DUPLICATE")
            .put("requestFingerprint", acceptFingerprint);
        var accepted = datasetRepository.reviewOverlap(
            new PushGoldenDatasetPort.ReviewOverlap(
                UUID.fromString("76900000-0000-4000-8000-000000000035"),
                UUID.fromString("76900000-0000-4000-8000-000000000036"),
                PROJECT, target.id(), acceptedCandidateId, 1,
                "ACCEPT_NOT_DUPLICATE",
                "Independent source was verified by the exact curator.",
                acceptSnapshot, acceptFingerprint,
                goldenHash(target.id(), "accept-near-review-key"),
                CURATOR.toString(), CURATOR, UUID.randomUUID(),
                importedAt.plusSeconds(60)
            )
        ).block(Duration.ofSeconds(20));
        assertThat(accepted).isNotNull();
        assertThat(accepted.goldenDatasetId()).isEqualTo(target.id());
        assertThat(accepted.sourceEligibilityStatus())
            .isEqualTo("NEAR_REVIEW");
        assertThat(accepted.remainingCandidatesForSource()).isOne();
        assertThat(accepted.remainingCandidatesForDataset()).isOne();
        assertThat(accepted.datasetRevision()).isEqualTo(4);

        String excludeFingerprint = goldenHash(
            target.id(), "exclude-near-review-request"
        );
        var excludeSnapshot = objectMapper.createObjectNode()
            .put("schemaVersion",
                "push-quality-golden-dataset-overlap-review-v1")
            .put("goldenDatasetId", target.id().toString())
            .put("evaluatorCode", target.evaluatorCode())
            .put("candidateId", excludedCandidateId.toString())
            .put("decision", "EXCLUDE_DUPLICATE")
            .put("requestFingerprint", excludeFingerprint);
        var excludeCommand = new PushGoldenDatasetPort.ReviewOverlap(
            UUID.fromString("76900000-0000-4000-8000-000000000037"),
            UUID.fromString("76900000-0000-4000-8000-000000000038"),
            PROJECT, target.id(), excludedCandidateId, 1,
            "EXCLUDE_DUPLICATE",
            "The curator confirmed that the source is a duplicate.",
            excludeSnapshot, excludeFingerprint,
            goldenHash(target.id(), "exclude-near-review-key"),
            CURATOR.toString(), CURATOR, UUID.randomUUID(),
            importedAt.plusSeconds(120)
        );
        var excluded = datasetRepository.reviewOverlap(excludeCommand)
            .block(Duration.ofSeconds(20));
        var excludedReplay = datasetRepository.reviewOverlap(excludeCommand)
            .block(Duration.ofSeconds(20));
        assertThat(excluded).isNotNull();
        assertThat(excluded.sourceEligibilityStatus()).isEqualTo("EXCLUDED");
        assertThat(excluded.remainingCandidatesForSource()).isZero();
        assertThat(excluded.remainingCandidatesForDataset()).isZero();
        assertThat(excluded.datasetRevision()).isEqualTo(5);
        assertThat(excludedReplay).isNotNull();
        assertThat(excludedReplay.idempotentReplay()).isTrue();
        assertThat(datasetRepository.listOverlapCandidates(
            PROJECT, target.id(), true
        ).count().block(Duration.ofSeconds(10))).isZero();
        var afterExclusion = datasetRepository.find(PROJECT, target.id())
            .block(Duration.ofSeconds(10));
        assertThat(afterExclusion).isNotNull();
        assertThat(afterExclusion.sourceItemCount()).isEqualTo(119);
        assertThat(afterExclusion.overlapStatus()).isEqualTo("PASS");
        assertThat(afterExclusion.pendingOverlapCount()).isZero();
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_golden_dataset_events
             WHERE golden_dataset_id = '%s'
               AND event_type = 'GOLDEN_DATASET_OVERLAP_REVIEWED'
            """.formatted(target.id()))).isEqualTo(2);

        UUID supplementImportId = UUID.fromString(
            "76900000-0000-4000-8000-000000000039"
        );
        UUID supplementSourceId = UUID.fromString(
            "76900000-0000-4000-8000-000000000040"
        );
        var supplementManifest = objectMapper.createObjectNode()
            .put("schemaVersion",
                "push-quality-golden-dataset-import-manifest-v1")
            .put("goldenDatasetId", target.id().toString())
            .put("evaluatorCode", target.evaluatorCode())
            .put("rowCount", 1);
        var supplement = new PushGoldenDatasetPort.ImportCorpus(
            supplementImportId,
            UUID.fromString("76900000-0000-4000-8000-000000000041"),
            target.id(), PROJECT, target.evaluatorCode(), 5,
            "specificity-supplement.csv",
            goldenHash(target.id(), "supplement-artifact"), 512,
            "pushquality://projects/" + PROJECT + "/golden-datasets/"
                + target.id() + "/imports/" + supplementImportId,
            sourceCreatedAt.plusSeconds(3600), supplementManifest,
            goldenHash(target.id(), "supplement-request"),
            goldenHash(target.id(), "supplement-key"),
            CURATOR.toString(), CURATOR, UUID.randomUUID(),
            importedAt.plusSeconds(3600),
            List.of(new PushGoldenDatasetPort.ImportSourceItem(
                supplementSourceId, 1, "specificity-replacement-1",
                sourceCreatedAt.plusSeconds(3600),
                "pushquality://projects/" + PROJECT
                    + "/golden-datasets/" + target.id() + "/source/"
                    + supplementSourceId,
                goldenHash(target.id(), "replacement-exact"),
                goldenHash(target.id(), "replacement-normalized"),
                goldenHash(target.id(), "replacement-semantic"),
                goldenHash(target.id(), "replacement-template"),
                objectMapper.valueToTree(List.of("BASE")), false
            )), List.of()
        );
        var supplemented = datasetRepository.importCorpus(supplement)
            .block(Duration.ofSeconds(20));
        assertThat(supplemented).isNotNull();
        assertThat(supplemented.rowCount()).isOne();
        assertThat(supplemented.eligibleCount()).isEqualTo(120);
        assertThat(supplemented.aggregateRevision()).isEqualTo(6);
        var afterSupplement = datasetRepository.find(PROJECT, target.id())
            .block(Duration.ofSeconds(10));
        assertThat(afterSupplement).isNotNull();
        assertThat(afterSupplement.sourceItemCount()).isEqualTo(120);
        assertThat(afterSupplement.aggregateRevision()).isEqualTo(6);
        var siblingAfterOverlap = datasetRepository.find(
            PROJECT, sibling.id()
        ).block(Duration.ofSeconds(10));
        assertThat(siblingAfterOverlap).isNotNull();
        assertThat(siblingAfterOverlap.status()).isEqualTo(sibling.status());
        assertThat(siblingAfterOverlap.aggregateRevision())
            .isEqualTo(sibling.aggregateRevision());

        var attestable = datasetRepository.findImportDataset(
            PROJECT, target.id()
        ).block(Duration.ofSeconds(10));
        assertThat(attestable).isNotNull();
        assertThat(attestable.sourceManifestHash()).hasSize(64);
        UUID attestationId = UUID.fromString(
            "76900000-0000-4000-8000-000000000042"
        );
        String attestationFingerprint = goldenHash(
            target.id(), "clean-attestation-request"
        );
        var attestationEvidence = objectMapper.createObjectNode()
            .put("schemaVersion",
                "push-quality-golden-dataset-attestation-evidence-v1")
            .put("goldenDatasetId", target.id().toString())
            .put("evaluatorCode", target.evaluatorCode())
            .put("sourceManifestHash", attestable.sourceManifestHash())
            .put("sourceItemCount", 120)
            .put("overlapStatus", "PASS")
            .put("pendingOverlapCount", 0);
        var attestationCommand = new PushGoldenDatasetPort.AttestCorpus(
            attestationId,
            UUID.fromString("76900000-0000-4000-8000-000000000043"),
            PROJECT, target.id(), 6, "CLEAN", "NO_OVERLAP_DETECTED",
            "Every project-wide overlap gate was independently verified.",
            attestationEvidence, attestationFingerprint,
            goldenHash(target.id(), "clean-attestation-key"),
            CURATOR.toString(), CURATOR, UUID.randomUUID(),
            importedAt.plusSeconds(3700)
        );
        var attested = datasetRepository.attestCorpus(attestationCommand)
            .block(Duration.ofSeconds(20));
        var attestedReplay = datasetRepository.attestCorpus(
            attestationCommand
        ).block(Duration.ofSeconds(20));
        assertThat(attested).isNotNull();
        assertThat(attested.goldenDatasetId()).isEqualTo(target.id());
        assertThat(attested.targetStatus()).isEqualTo("CLEAN");
        assertThat(attested.eventSequence()).isOne();
        assertThat(attested.aggregateRevision()).isEqualTo(7);
        assertThat(attestedReplay).isNotNull();
        assertThat(attestedReplay.idempotentReplay()).isTrue();

        // Replaying an old command cannot revoke the newer immutable attestation.
        assertThat(datasetRepository.importCorpus(importCommand)
            .block(Duration.ofSeconds(20)).idempotentReplay()).isTrue();
        var cleanAfterReplay = datasetRepository.findImportDataset(PROJECT, target.id())
            .block(Duration.ofSeconds(10));
        assertThat(cleanAfterReplay.contaminationStatus()).isEqualTo("CLEAN");
        assertThat(cleanAfterReplay.latestAttestationId()).isEqualTo(attestationId);
        assertThat(cleanAfterReplay.aggregateRevision()).isEqualTo(7);

        // Exercise the new-import branch in rollback-only transactions so the
        // remainder of this full lifecycle keeps its original immutable fixtures.
        UUID appendedImportId = UUID.randomUUID();
        UUID appendedSourceId = UUID.randomUUID();
        var appendManifest = supplementManifest.deepCopy();
        var appendAfterClean = new PushGoldenDatasetPort.ImportCorpus(
            appendedImportId, UUID.randomUUID(), target.id(), PROJECT, target.evaluatorCode(),
            7, "after-clean.csv", goldenHash(target.id(), "after-clean-artifact"), 512,
            "pushquality://projects/" + PROJECT + "/golden-datasets/" + target.id()
                + "/imports/" + appendedImportId,
            sourceCreatedAt.plusSeconds(3601), appendManifest,
            goldenHash(target.id(), "after-clean-request"), goldenHash(target.id(), "after-clean-key"),
            CURATOR.toString(), CURATOR, UUID.randomUUID(), importedAt.plusSeconds(3750),
            List.of(new PushGoldenDatasetPort.ImportSourceItem(appendedSourceId, 1, "after-clean-new-source",
                sourceCreatedAt.plusSeconds(3601), "pushquality://projects/" + PROJECT
                    + "/golden-datasets/" + target.id() + "/source/" + appendedSourceId,
                goldenHash(target.id(), "after-clean-exact"), goldenHash(target.id(), "after-clean-normalized"),
                goldenHash(target.id(), "after-clean-semantic"), goldenHash(target.id(), "after-clean-template"),
                objectMapper.valueToTree(List.of("BASE")), false)), List.of()
        );
        var prematureFreeze = new PushGoldenDatasetPort.FreezeCorpus(UUID.randomUUID(), PROJECT, target.id(), 8,
            goldenHash(target.id(), "premature-freeze-request"), goldenHash(target.id(), "premature-freeze-key"),
            CURATOR.toString(), CURATOR, UUID.randomUUID(), importedAt.plusSeconds(3760));
        assertThatThrownBy(() -> fixtureTransactions.transactional(
            datasetRepository.importCorpus(appendAfterClean)
                .then(datasetRepository.findImportDataset(PROJECT, target.id()))
                .doOnNext(changed -> {
                    assertThat(changed.contaminationStatus()).isEqualTo("UNKNOWN");
                    assertThat(changed.latestAttestationId()).isNull();
                    assertThat(changed.sourceItemCount()).isEqualTo(121);
                    assertThat(changed.sourceManifestHash()).isNotEqualTo(attestable.sourceManifestHash());
                }).then(datasetRepository.freezeCorpus(prematureFreeze))
        ).block(Duration.ofSeconds(30))).isInstanceOf(PushQualityFailure.class);
        UUID refreshedAttestationId = UUID.randomUUID();
        fixtureTransactions.execute(transaction -> datasetRepository.importCorpus(appendAfterClean)
            .then(datasetRepository.findImportDataset(PROJECT, target.id()))
            .flatMap(changed -> {
                var evidence = attestationEvidence.deepCopy()
                    .put("sourceManifestHash", changed.sourceManifestHash()).put("sourceItemCount", 121);
                return datasetRepository.attestCorpus(new PushGoldenDatasetPort.AttestCorpus(
                    refreshedAttestationId, UUID.randomUUID(), PROJECT, target.id(), 8, "CLEAN",
                    "NO_OVERLAP_DETECTED", "The appended immutable source scope was independently checked.",
                    evidence, goldenHash(target.id(), "refreshed-attestation-request"),
                    goldenHash(target.id(), "refreshed-attestation-key"), CURATOR.toString(), CURATOR,
                    UUID.randomUUID(), importedAt.plusSeconds(3760)));
            }).then(datasetRepository.freezeCorpus(new PushGoldenDatasetPort.FreezeCorpus(
                UUID.randomUUID(), PROJECT, target.id(), 9, goldenHash(target.id(), "refreshed-freeze-request"),
                goldenHash(target.id(), "refreshed-freeze-key"), CURATOR.toString(), CURATOR,
                UUID.randomUUID(), importedAt.plusSeconds(3770))))
            .doOnNext(value -> {
                assertThat(value.contaminationStatus()).isEqualTo("CLEAN");
                assertThat(value.contaminationAttestationId()).isEqualTo(refreshedAttestationId);
                assertThat(value.sourceItemCount()).isEqualTo(121);
                transaction.setRollbackOnly();
            })).blockLast(Duration.ofSeconds(40));
        assertThat(datasetRepository.findImportDataset(PROJECT, target.id())
            .block(Duration.ofSeconds(10)).latestAttestationId()).isEqualTo(attestationId);

        var freezeCommand = new PushGoldenDatasetPort.FreezeCorpus(
            UUID.fromString("76900000-0000-4000-8000-000000000044"),
            PROJECT, target.id(), 7,
            goldenHash(target.id(), "corpus-freeze-request"),
            goldenHash(target.id(), "corpus-freeze-key"),
            CURATOR.toString(), CURATOR, UUID.randomUUID(),
            importedAt.plusSeconds(3800)
        );
        var frozenCorpus = datasetRepository.freezeCorpus(freezeCommand)
            .block(Duration.ofSeconds(20));
        var frozenCorpusReplay = datasetRepository.freezeCorpus(freezeCommand)
            .block(Duration.ofSeconds(20));
        assertThat(frozenCorpus).isNotNull();
        assertThat(frozenCorpus.status()).isEqualTo("CORPUS_FROZEN");
        assertThat(frozenCorpus.sourceItemCount()).isEqualTo(120);
        assertThat(frozenCorpus.contaminationStatus()).isEqualTo("CLEAN");
        assertThat(frozenCorpus.contaminationAttestationId())
            .isEqualTo(attestationId);
        assertThat(frozenCorpus.aggregateRevision()).isEqualTo(8);
        assertThat(frozenCorpusReplay).isNotNull();
        assertThat(frozenCorpusReplay.idempotentReplay()).isTrue();
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_golden_dataset_events
             WHERE golden_dataset_id = '%s'
               AND event_type IN (
                   'GOLDEN_DATASET_CORPUS_ATTESTED',
                   'GOLDEN_DATASET_CORPUS_FROZEN'
               )
            """.formatted(target.id()))).isEqualTo(2);
        var siblingAfterFreeze = datasetRepository.find(
            PROJECT, sibling.id()
        ).block(Duration.ofSeconds(10));
        assertThat(siblingAfterFreeze).isNotNull();
        assertThat(siblingAfterFreeze.status()).isEqualTo(sibling.status());
        assertThat(siblingAfterFreeze.aggregateRevision())
            .isEqualTo(sibling.aggregateRevision());

        UUID waveId = UUID.fromString(
            "76900000-0000-4000-8000-000000000045"
        );
        List<PushGoldenDatasetAnnotationPort.WaveUnit> waveUnits =
            new ArrayList<>();
        List<PushGoldenDatasetPort.ImportSourceItem> eligibleSources =
            new ArrayList<>(sourceItems.subList(1, sourceItems.size()));
        eligibleSources.add(new PushGoldenDatasetPort.ImportSourceItem(
            supplementSourceId, 1, "specificity-replacement-1",
            sourceCreatedAt.plusSeconds(3600),
            "pushquality://projects/" + PROJECT
                + "/golden-datasets/" + target.id() + "/source/"
                + supplementSourceId,
            goldenHash(target.id(), "replacement-exact"),
            goldenHash(target.id(), "replacement-normalized"),
            goldenHash(target.id(), "replacement-semantic"),
            goldenHash(target.id(), "replacement-template"),
            objectMapper.valueToTree(List.of("BASE")), false
        ));
        for (int index = 0; index < eligibleSources.size(); index++) {
            PushGoldenDatasetPort.ImportSourceItem source =
                eligibleSources.get(index);
            waveUnits.add(new PushGoldenDatasetAnnotationPort.WaveUnit(
                UUID.nameUUIDFromBytes((waveId + ":unit:" + source.id())
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                source.id(), index + 1, source.contentSha256(),
                source.sliceCodes()
            ));
        }
        var selectionManifest = objectMapper.createObjectNode()
            .put("schemaVersion",
                "push-quality-golden-dataset-selection-v1")
            .put("goldenDatasetId", target.id().toString())
            .put("evaluatorCode", target.evaluatorCode())
            .put("waveId", waveId.toString())
            .put("targetSize", 120);
        var startWave = new PushGoldenDatasetAnnotationPort.StartWave(
            waveId,
            UUID.fromString("76900000-0000-4000-8000-000000000046"),
            PROJECT, target.id(), target.evaluatorCode(), 1, 120, 8,
            selectionManifest,
            new PushEvaluatorQualityCanonicalizer(objectMapper)
                .sha256(selectionManifest),
            waveUnits, goldenHash(target.id(), "wave-request"),
            goldenHash(target.id(), "wave-key"), CURATOR.toString(),
            CURATOR, UUID.randomUUID(), importedAt.plusSeconds(3900)
        );
        var wave = datasetAnnotationRepository.startWave(startWave)
            .block(Duration.ofSeconds(30));
        var waveReplay = datasetAnnotationRepository.startWave(startWave)
            .block(Duration.ofSeconds(30));
        assertThat(wave).isNotNull();
        assertThat(wave.status()).isEqualTo("LABELING");
        assertThat(wave.selectedSize()).isEqualTo(120);
        assertThat(wave.aggregateRevision()).isEqualTo(2);
        assertThat(wave.datasetRevision()).isEqualTo(9);
        assertThat(waveReplay).isNotNull();
        assertThat(waveReplay.idempotentReplay()).isTrue();
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_golden_dataset_assignments
             WHERE golden_dataset_id = '%s'
            """.formatted(target.id()))).isEqualTo(360);

        Instant voteAt = importedAt.plusSeconds(4000);
        var reviewerA = datasetAnnotationRepository.claim(
            new PushGoldenDatasetAnnotationPort.ClaimAssignment(
                PROJECT, target.id(), REVIEWER_A, false,
                goldenHash(target.id(), "lease-a"), Duration.ofMinutes(20),
                voteAt
            )
        ).block(Duration.ofSeconds(20));
        var reviewerB = datasetAnnotationRepository.claim(
            new PushGoldenDatasetAnnotationPort.ClaimAssignment(
                PROJECT, target.id(), REVIEWER_B, false,
                goldenHash(target.id(), "lease-b"), Duration.ofMinutes(20),
                voteAt.plusSeconds(1)
            )
        ).block(Duration.ofSeconds(20));
        assertThat(reviewerA).isNotNull();
        assertThat(reviewerB).isNotNull();
        assertThat(reviewerA.unitId()).isEqualTo(reviewerB.unitId());
        assertThat(reviewerA.goldenDatasetId()).isEqualTo(target.id());
        var voteA = datasetAnnotationRepository.submit(
            new PushGoldenDatasetAnnotationPort.SubmitVote(
                UUID.fromString("76900000-0000-4000-8000-000000000047"),
                PROJECT, target.id(), reviewerA.unitId(), REVIEWER_A, false,
                reviewerA.aggregateRevision(),
                goldenHash(target.id(), "lease-a"), "PASS",
                "The exact evaluator criterion is satisfied.",
                goldenHash(target.id(), "vote-a-request"),
                goldenHash(target.id(), "vote-a-key"), UUID.randomUUID(),
                voteAt.plusSeconds(2)
            )
        ).block(Duration.ofSeconds(20));
        var voteBCommand = new PushGoldenDatasetAnnotationPort.SubmitVote(
            UUID.fromString("76900000-0000-4000-8000-000000000048"),
            PROJECT, target.id(), reviewerB.unitId(), REVIEWER_B, false,
            reviewerB.aggregateRevision(),
            goldenHash(target.id(), "lease-b"), "FAIL",
            "The exact evaluator criterion is not satisfied.",
            goldenHash(target.id(), "vote-b-request"),
            goldenHash(target.id(), "vote-b-key"), UUID.randomUUID(),
            voteAt.plusSeconds(3)
        );
        var voteB = datasetAnnotationRepository.submit(voteBCommand)
            .block(Duration.ofSeconds(20));
        var voteBReplay = datasetAnnotationRepository.submit(voteBCommand)
            .block(Duration.ofSeconds(20));
        assertThat(voteA).isNotNull();
        assertThat(voteB).isNotNull();
        assertThat(voteB.unitState()).isEqualTo("DISAGREEMENT");
        assertThat(voteB.waveStatus()).isEqualTo("ADJUDICATING");
        assertThat(voteBReplay).isNotNull();
        assertThat(voteBReplay.idempotentReplay()).isTrue();

        var adjudicator = datasetAnnotationRepository.claim(
            new PushGoldenDatasetAnnotationPort.ClaimAssignment(
                PROJECT, target.id(), ADJUDICATOR, true,
                goldenHash(target.id(), "lease-adjudicator"),
                Duration.ofMinutes(20), voteAt.plusSeconds(4)
            )
        ).block(Duration.ofSeconds(20));
        assertThat(adjudicator).isNotNull();
        assertThat(adjudicator.unitId()).isEqualTo(reviewerA.unitId());
        var primaryVotes = datasetAnnotationRepository
            .primaryVotesForAdjudication(
                PROJECT, target.id(), adjudicator.unitId(),
                adjudicator.id(), ADJUDICATOR, voteAt.plusSeconds(5)
            ).collectList().block(Duration.ofSeconds(20));
        assertThat(primaryVotes).isNotNull().hasSize(2);
        assertThat(primaryVotes).extracting(
            PushGoldenDatasetAnnotationPort.PrimaryVote::label
        ).containsExactlyInAnyOrder("PASS", "FAIL");
        var adjudicated = datasetAnnotationRepository.submit(
            new PushGoldenDatasetAnnotationPort.SubmitVote(
                UUID.fromString("76900000-0000-4000-8000-000000000049"),
                PROJECT, target.id(), adjudicator.unitId(), ADJUDICATOR, true,
                adjudicator.aggregateRevision(),
                goldenHash(target.id(), "lease-adjudicator"), "PASS",
                "The adjudicator resolves the disagreement as PASS.",
                goldenHash(target.id(), "adjudication-request"),
                goldenHash(target.id(), "adjudication-key"),
                UUID.randomUUID(), voteAt.plusSeconds(6)
            )
        ).block(Duration.ofSeconds(20));
        assertThat(adjudicated).isNotNull();
        assertThat(adjudicated.unitState()).isEqualTo("ADJUDICATED");

        executeSql("""
            DO $$
            DECLARE
                target_unit RECORD;
                assignment_row RECORD;
                vote_a UUID;
                vote_b UUID;
                final_value VARCHAR(16);
                oracle_value JSONB;
            BEGIN
                FOR target_unit IN
                    SELECT *
                      FROM push_quality_golden_dataset_annotation_units
                     WHERE golden_dataset_id = '%s'
                       AND ordinal > 1
                     ORDER BY ordinal
                LOOP
                    final_value := CASE WHEN target_unit.ordinal <= 60
                        THEN 'PASS' ELSE 'FAIL' END;
                    UPDATE push_quality_golden_dataset_annotation_units
                       SET assignment_state = 'CLAIMED'
                     WHERE id = target_unit.id
                       AND assignment_state = 'AVAILABLE';
                    FOR assignment_row IN
                        SELECT *
                          FROM push_quality_golden_dataset_assignments
                         WHERE unit_id = target_unit.id
                           AND assignment_role IN (
                               'REVIEWER_A', 'REVIEWER_B'
                           )
                         ORDER BY assignment_role
                    LOOP
                        UPDATE push_quality_golden_dataset_assignments
                           SET status = 'CLAIMED',
                               lease_token_hash = repeat('a', 64),
                               aggregate_revision = aggregate_revision + 1,
                               claimed_at = '2026-09-06T04:00:00Z',
                               lease_expires_at = '2026-09-06T05:00:00Z',
                               updated_at = '2026-09-06T04:00:00Z'
                         WHERE id = assignment_row.id
                           AND status = 'AVAILABLE';
                        UPDATE push_quality_golden_dataset_assignments
                           SET status = 'SUBMITTED',
                               aggregate_revision = aggregate_revision + 1,
                               submitted_at = '2026-09-06T04:01:00Z',
                               updated_at = '2026-09-06T04:01:00Z'
                         WHERE id = assignment_row.id
                           AND status = 'CLAIMED';
                        IF assignment_row.assignment_role = 'REVIEWER_A' THEN
                            vote_a := gen_random_uuid();
                            INSERT INTO push_quality_golden_dataset_votes (
                                id, assignment_id, unit_id, wave_id,
                                golden_dataset_id, project_id,
                                evaluator_code, reviewer_id, reviewer_role,
                                vote_revision, label, rationale, submitted_at
                            ) VALUES (
                                vote_a, assignment_row.id, target_unit.id,
                                target_unit.wave_id,
                                target_unit.golden_dataset_id,
                                target_unit.project_id,
                                target_unit.evaluator_code,
                                assignment_row.participant_user_id,
                                assignment_row.assignment_role, 1,
                                final_value, 'Independent primary decision.',
                                '2026-09-06T04:01:00Z'
                            );
                        ELSE
                            vote_b := gen_random_uuid();
                            INSERT INTO push_quality_golden_dataset_votes (
                                id, assignment_id, unit_id, wave_id,
                                golden_dataset_id, project_id,
                                evaluator_code, reviewer_id, reviewer_role,
                                vote_revision, label, rationale, submitted_at
                            ) VALUES (
                                vote_b, assignment_row.id, target_unit.id,
                                target_unit.wave_id,
                                target_unit.golden_dataset_id,
                                target_unit.project_id,
                                target_unit.evaluator_code,
                                assignment_row.participant_user_id,
                                assignment_row.assignment_role, 1,
                                final_value, 'Independent primary decision.',
                                '2026-09-06T04:01:00Z'
                            );
                        END IF;
                    END LOOP;
                    UPDATE push_quality_golden_dataset_annotation_units
                       SET assignment_state = 'DOUBLE_SUBMITTED'
                     WHERE id = target_unit.id
                       AND assignment_state = 'CLAIMED';
                    oracle_value := jsonb_build_object(
                        'schemaVersion',
                        'push-quality-golden-dataset-oracle-v1',
                        'goldenDatasetId',
                        target_unit.golden_dataset_id::TEXT,
                        'evaluatorCode', target_unit.evaluator_code,
                        'unitId', target_unit.id::TEXT,
                        'reviewerAVoteId', vote_a::TEXT,
                        'reviewerBVoteId', vote_b::TEXT,
                        'adjudicatorVoteId', NULL,
                        'finalLabel', final_value
                    );
                    INSERT INTO push_quality_golden_dataset_oracles (
                        id, unit_id, wave_id, golden_dataset_id, project_id,
                        evaluator_code, final_label, reviewer_a_vote_id,
                        reviewer_b_vote_id, adjudicator_vote_id,
                        oracle_snapshot, oracle_hash, finalized_at
                    ) VALUES (
                        gen_random_uuid(), target_unit.id,
                        target_unit.wave_id, target_unit.golden_dataset_id,
                        target_unit.project_id, target_unit.evaluator_code,
                        final_value, vote_a, vote_b, NULL, oracle_value,
                        encode(digest(convert_to(
                            oracle_value::TEXT, 'UTF8'
                        ), 'sha256'), 'hex'),
                        '2026-09-06T04:02:00Z'
                    );
                    UPDATE push_quality_golden_dataset_annotation_units
                       SET assignment_state = 'ADJUDICATED'
                     WHERE id = target_unit.id
                       AND assignment_state = 'DOUBLE_SUBMITTED';
                END LOOP;
            END;
            $$;
            """.formatted(target.id()));
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_golden_dataset_oracles
             WHERE golden_dataset_id = '%s'
            """.formatted(target.id()))).isEqualTo(120);
        assertThat(datasetRepository.find(PROJECT, target.id())
            .block(Duration.ofSeconds(10)).labeledCount())
            .as("live dataset projection must use committed oracle rows")
            .isEqualTo(120);
        var afterOracleItems = earlyWorkingRepository.listItems(PROJECT, target.id())
            .collectList().block(Duration.ofSeconds(10));
        assertThat(afterOracleItems).hasSize(2);
        assertThat(afterOracleItems.stream().filter(item -> item.input().id() != null
            && item.input().id().equals(sourceItems.get(1).id().toString()))
            .findFirst().orElseThrow().labelStatus()).isEqualTo(LabelStatus.ADJUDICATED);
        assertThat(earlyWorkingRepository.findItem(PROJECT, target.id(), editedEarlyItem.id())
            .block(Duration.ofSeconds(10))).satisfies(item -> {
                assertThat(item.input()).isEqualTo(manualInput);
                assertThat(item.oracle()).isEqualTo(manualOracle);
                assertThat(item.revision()).isEqualTo(2);
            });
        assertThat(earlyWorkingRepository.findItem(PROJECT, target.id(), archivedEarlyItem.id())
            .block(Duration.ofSeconds(10)).lifecycle()).isEqualTo(ItemLifecycle.ARCHIVED);

        var readinessSnapshot = objectMapper.createObjectNode()
            .put("schemaVersion",
                "push-quality-golden-dataset-readiness-v1")
            .put("goldenDatasetId", target.id().toString())
            .put("evaluatorCode", target.evaluatorCode())
            .put("waveId", waveId.toString())
            .put("status", "READY")
            .put("labeledCount", 120)
            .put("oraclePositiveCount", 60)
            .put("oracleNegativeCount", 60)
            .put("minimumSliceCount", 120)
            .put("agreementAlpha", 0.98)
            .put("agreementAlphaLower", 0.90)
            .put("agreementCiHalfWidth", 0.04);
        String readinessHash =
            new PushEvaluatorQualityCanonicalizer(objectMapper)
                .sha256(readinessSnapshot);
        var readinessCommand =
            new PushGoldenDatasetAnnotationPort.AssessReadiness(
                UUID.fromString(
                    "76900000-0000-4000-8000-000000000050"
                ),
                UUID.fromString(
                    "76900000-0000-4000-8000-000000000051"
                ),
                PROJECT, target.id(), target.evaluatorCode(), waveId,
                9, 3, "READY", 120, 120, 60, 60, 120,
                0.98, 0.90, 0.04, objectMapper.createArrayNode(),
                readinessSnapshot, readinessHash,
                goldenHash(target.id(), "readiness-request"),
                goldenHash(target.id(), "readiness-key"),
                CURATOR.toString(), CURATOR, UUID.randomUUID(),
                voteAt.plusSeconds(120)
            );
        // V870 is a separate source-intent gate. This fixture deliberately
        // does not invent the two final human confirmations required by that
        // gate, so an AI-generated source must remain non-ready and
        // unpublished.
        boolean readinessBlocked;
        try {
            datasetAnnotationRepository
                .assessReadiness(readinessCommand)
                .block(Duration.ofSeconds(30));
            readinessBlocked = false;
        } catch (PushQualityFailure failure) {
            assertThat(failure).hasMessage(
                "GOLDEN_DATASET_READINESS_CONSTRAINT_CONFLICT"
            );
            readinessBlocked = true;
        }
        assertThat(readinessBlocked).isTrue();
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_golden_dataset_readiness_assessments
             WHERE golden_dataset_id = '%s'
            """.formatted(target.id()))).isZero();
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_golden_dataset_release_candidates
             WHERE golden_dataset_id = '%s'
            """.formatted(target.id()))).isZero();
        assertThat(datasetRepository.find(PROJECT, target.id())
            .block(Duration.ofSeconds(10)).status())
            .isNotEqualTo("READY_TO_PUBLISH");
        if (readinessBlocked) {
            return;
        }
        var ready = datasetAnnotationRepository
            .assessReadiness(readinessCommand)
            .block(Duration.ofSeconds(30));
        var readyReplay = datasetAnnotationRepository
            .assessReadiness(readinessCommand)
            .block(Duration.ofSeconds(30));
        assertThat(ready).isNotNull();
        assertThat(ready.status()).isEqualTo("READY");
        assertThat(ready.datasetStatus()).isEqualTo("READY_TO_PUBLISH");
        assertThat(ready.datasetRevision()).isEqualTo(10);
        assertThat(ready.readinessHash()).hasSize(64);
        assertThat(readyReplay).isNotNull();
        assertThat(readyReplay.idempotentReplay()).isTrue();
        assertThat(datasetRepository.find(PROJECT, target.id())
            .block(Duration.ofSeconds(10)).readinessHash())
            .isEqualTo(ready.readinessHash());
        var siblingAfterReadiness = datasetRepository.find(
            PROJECT, sibling.id()
        ).block(Duration.ofSeconds(10));
        assertThat(siblingAfterReadiness).isNotNull();
        assertThat(siblingAfterReadiness.status())
            .isEqualTo(sibling.status());
        assertThat(siblingAfterReadiness.aggregateRevision())
            .isEqualTo(sibling.aggregateRevision());

        var releaseContext = datasetReleaseRepository.findContext(
            PROJECT, target.id()
        ).block(Duration.ofSeconds(10));
        assertThat(releaseContext).isNotNull();
        assertThat(releaseContext.status()).isEqualTo("READY_TO_PUBLISH");
        assertThat(releaseContext.itemCount()).isEqualTo(120);
        assertThat(releaseContext.contaminationStatus()).isEqualTo("CLEAN");
        List<PushGoldenDatasetReleasePort.ReleaseSource> releaseSources =
            datasetReleaseRepository.listReleaseSources(PROJECT, target.id())
                .collectList().block(Duration.ofSeconds(20));
        assertThat(releaseSources).isNotNull().hasSize(120);
        List<PushGoldenDatasetReleasePort.MaterializedSource>
            materializedSources = releaseSources.stream()
                .map(source -> new PushGoldenDatasetReleasePort
                    .MaterializedSource(
                        source.id(), source.ordinal(), source.sourceKey(),
                        source.contentSha256(), source.normalizedSha256(),
                        source.sliceCodes(), source.oracleSnapshot(),
                        source.oracleHash(), source.finalLabel(),
                        new NormalizedContent(
                            "Independent title " + source.ordinal(),
                            "Independent body " + source.ordinal(),
                            "Independent insight " + source.ordinal(),
                            "Independent evidence " + source.ordinal()
                        )
                    ))
                .toList();
        var materializeCommand = new PushGoldenDatasetReleasePort
            .MaterializeRelease(
                UUID.fromString(
                    "76900000-0000-4000-8000-000000000052"
                ),
                UUID.fromString(
                    "76900000-0000-4000-8000-000000000053"
                ),
                UUID.fromString(
                    "76900000-0000-4000-8000-000000000054"
                ),
                UUID.fromString(
                    "76900000-0000-4000-8000-000000000055"
                ),
                UUID.fromString(
                    "76900000-0000-4000-8000-000000000059"
                ),
                PROJECT, target.id(), 10, CURATOR.toString(), CURATOR,
                goldenHash(target.id(), "release-materialize-key"),
                goldenHash(target.id(), "release-materialize-request"),
                UUID.randomUUID(), voteAt.plusSeconds(180),
                materializedSources, "HUMAN_INDEPENDENT", null,
                "HUMAN_REVIEW", null, null, target.evaluatorCode()
            );
        var releaseCandidate = datasetReleaseRepository
            .materialize(materializeCommand)
            .block(Duration.ofSeconds(60));
        var releaseCandidateReplay = datasetReleaseRepository
            .materialize(materializeCommand)
            .block(Duration.ofSeconds(30));
        assertThat(releaseCandidate).isNotNull();
        assertThat(releaseCandidate.goldenDatasetId())
            .isEqualTo(target.id());
        assertThat(releaseCandidate.evaluatorCode())
            .isEqualTo(target.evaluatorCode());
        assertThat(releaseCandidate.status())
            .isEqualTo("MATERIALIZED");
        assertThat(releaseCandidate.itemCount()).isEqualTo(120);
        assertThat(releaseCandidate.datasetRevision()).isEqualTo(11);
        assertThat(releaseCandidate.revisionContentHash()).hasSize(64);
        assertThat(releaseCandidate.oracleManifestHash()).hasSize(64);
        assertThat(releaseCandidate.releaseHash()).hasSize(64);
        assertThat(releaseCandidateReplay).isNotNull();
        assertThat(releaseCandidateReplay.idempotentReplay()).isTrue();
        var materializedDataset = datasetRepository.find(PROJECT, target.id())
            .block(Duration.ofSeconds(10));
        assertThat(materializedDataset).isNotNull();
        assertThat(materializedDataset.materializedDatasetId())
            .isEqualTo(releaseCandidate.datasetId());
        assertThat(materializedDataset.materializedRevisionId())
            .isEqualTo(releaseCandidate.revisionId());
        assertThat(materializedDataset.publishedDatasetId()).isNull();
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_datasets
             WHERE id = '%s'
               AND project_id = '%s'
               AND purpose = 'HELD_OUT'
            """.formatted(
                releaseCandidate.datasetId(), PROJECT
            ))).isOne();
        Map<UUID, PushGoldenDatasetReleasePort.MaterializedSource> sourceById =
            materializedSources.stream().collect(Collectors.toMap(
                PushGoldenDatasetReleasePort.MaterializedSource::id,
                source -> source
            ));
        List<RevisionItemSnapshot> executableItems = datasetTestRunRepository
            .loadRevisionItems(releaseCandidate.revisionId())
            .collectList().block(Duration.ofSeconds(20));
        assertThat(executableItems).isNotNull().hasSize(120);
        assertThat(executableItems).allSatisfy(item -> {
            var source = sourceById.get(item.itemId());
            assertThat(source).isNotNull();
            assertThat(item.input().title())
                .isEqualTo(source.content().title());
            assertThat(item.input().body())
                .isEqualTo(source.content().description());
            assertThat(item.input().locale()).isEqualTo("und");
            assertThat(item.input().platform()).isEqualTo("PUSH");
            assertThat(item.input().campaignType())
                .isEqualTo("GOLDEN_HELD_OUT");
            assertThat(item.input().id())
                .isEqualTo(source.id().toString());
            assertThat(item.input().insightTitle())
                .isEqualTo(source.content().insightTitle());
            assertThat(item.input().insightDescription())
                .isEqualTo(source.content().insightDescription());
            assertThat(item.input().subjectGroupKey())
                .isEqualTo(source.id().toString());
            assertThat(item.input().sourceRunId()).isNull();
            assertThat(item.input().artifactLocator()).isNull();
            Decision expected = "PASS".equals(source.finalLabel())
                ? Decision.PASS : Decision.BLOCK;
            assertThat(item.oracle().overallVerdict()).isEqualTo(expected);
            assertThat(item.oracle().evaluatorExpectations())
                .containsOnlyKeys(target.evaluatorCode());
            var expectation = item.oracle().evaluatorExpectations()
                .get(target.evaluatorCode());
            assertThat(expectation.decision()).isEqualTo(expected);
            assertThat(expectation.minimumScore()).isNull();
            assertThat(expectation.maximumScore()).isNull();
            assertThat(expectation.findingCodes()).isEmpty();
        });
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_dataset_items item
             WHERE item.dataset_id = '%s'
               AND item.project_id = '%s'
               AND item.user_id = item.id::TEXT
               AND item.subject_group_key = item.id::TEXT
               AND item.insight_title IS NOT NULL
               AND item.insight_description IS NOT NULL
               AND item.evaluator_expectations ? '%s'
               AND item.evaluator_expectations -> '%s' ->> 'decision'
                   = item.overall_verdict
               AND item.evaluator_expectations -> '%s' -> 'findingCodes'
                   = '[]'::JSONB
            """.formatted(
                releaseCandidate.datasetId(), PROJECT,
                target.evaluatorCode(), target.evaluatorCode(),
                target.evaluatorCode()
            ))).isEqualTo(120);

        // Independent control is pinned to releaseCandidate.revisionId(). The
        // canonical head may already accept a successor edit before the
        // candidate is published without changing that frozen snapshot.
        var candidateHeadBeforeCrud = mutableDatasetRepository.findDataset(
            PROJECT, releaseCandidate.datasetId()
        ).block(Duration.ofSeconds(10));
        assertThat(candidateHeadBeforeCrud).isNotNull();
        UUID candidateCrudItemId = UUID.fromString(
            "76900000-0000-4000-8000-000000000068"
        );
        Instant candidateCrudAt = voteAt.plusSeconds(190);
        var candidateCrudOracle = new Oracle(
            Decision.PASS,
            Map.of(target.evaluatorCode(), new EvaluatorExpectation(
                Decision.PASS, null, null, List.of()
            ))
        );
        var candidateCrudItem = mutableDatasetRepository.createItem(
            new PushDatasetPort.CreateItemCommand(
                candidateCrudItemId, PROJECT, releaseCandidate.datasetId(),
                "Candidate working value",
                new PushInput(
                    "Candidate working title", "Candidate working body",
                    "ru-RU", "PUSH", "GOLDEN_HELD_OUT",
                    candidateCrudItemId.toString(), "Candidate insight",
                    "Candidate evidence", candidateCrudItemId.toString()
                ),
                candidateCrudOracle, LabelStatus.ADJUDICATED,
                CURATOR.toString(), candidateCrudAt
            )
        ).block(Duration.ofSeconds(20));
        assertThat(candidateCrudItem).isNotNull();
        assertThat(mutableDatasetRepository.findItem(
            PROJECT, releaseCandidate.datasetId(), candidateCrudItemId
        ).block(Duration.ofSeconds(10)).oracle()).isEqualTo(candidateCrudOracle);
        var archivedCandidateCrudItem = mutableDatasetRepository.updateItem(
            new PushDatasetPort.UpdateItemCommand(
                PROJECT, releaseCandidate.datasetId(), candidateCrudItemId,
                candidateCrudItem.revision(), candidateCrudItem.name(),
                candidateCrudItem.input(), candidateCrudItem.oracle(),
                candidateCrudItem.labelStatus(), ItemLifecycle.ARCHIVED,
                CURATOR.toString(), candidateCrudAt.plusSeconds(1)
            )
        ).block(Duration.ofSeconds(20));
        assertThat(archivedCandidateCrudItem).isNotNull();
        assertThat(archivedCandidateCrudItem.lifecycle())
            .isEqualTo(ItemLifecycle.ARCHIVED);
        assertThat(mutableDatasetRepository.findDataset(
            PROJECT, releaseCandidate.datasetId()
        ).block(Duration.ofSeconds(10)).revision())
            .isEqualTo(candidateHeadBeforeCrud.revision() + 2);
        assertThat(datasetTestRunRepository.loadRevisionItems(
            releaseCandidate.revisionId()
        ).collectList().block(Duration.ofSeconds(20)))
            .containsExactlyElementsOf(executableItems);

        UUID replayComparisonId = UUID.fromString(
            "76900000-0000-4000-8000-000000000060"
        );
        UUID replayProductionDatasetId = UUID.fromString(
            "76900000-0000-4000-8000-000000000061"
        );
        UUID replayProductionRevisionId = UUID.fromString(
            "76900000-0000-4000-8000-000000000062"
        );
        assertThat(comparisonRepository.isGoldenEvidenceCompatible(
            PROJECT, releaseCandidate.revisionId(), target.evaluatorCode(),
            target.anchorEvaluatorVersionId()
        ).block(Duration.ofSeconds(10)))
            .as("an exact materialized candidate is replayable before release")
            .isTrue();
        assertThat(comparisonRepository.isGoldenEvidenceCompatible(
            PROJECT, releaseCandidate.revisionId(), sibling.evaluatorCode(),
            sibling.anchorEvaluatorVersionId()
        ).block(Duration.ofSeconds(10)))
            .as("pre-release compatibility is evaluator-local")
            .isFalse();

        ExactReleaseReplayFixture replayFixture = seedExactReleaseReplay(
            target, releaseCandidate, replayComparisonId,
            replayProductionDatasetId, replayProductionRevisionId
        );
        // The canonical dataset head is the editable working revision shown by
        // the unified Golden UI. CRUD must advance only that head; the exact
        // certified revision and its 120 snapshots stay byte-for-byte stable.
        var headBeforeCrud = mutableDatasetRepository.findDataset(
            PROJECT, releaseCandidate.datasetId()
        ).block(Duration.ofSeconds(10));
        assertThat(headBeforeCrud).isNotNull();
        assertThat(headBeforeCrud.revision())
            .isPositive();
        UUID crudItemId = UUID.fromString(
            "76900000-0000-4000-8000-000000000067"
        );
        Instant crudAt = voteAt.plusSeconds(300);
        var crudInput = new PushInput(
            "Golden CRUD title", "Golden CRUD body", "ru-RU", "PUSH",
            "GOLDEN_HELD_OUT", crudItemId.toString(),
            "Golden CRUD insight", "Golden CRUD evidence",
            crudItemId.toString()
        );
        var crudOracle = new Oracle(
            Decision.PASS,
            Map.of(target.evaluatorCode(), new EvaluatorExpectation(
                Decision.PASS, null, null, List.of()
            ))
        );
        var createdWorkingItem = mutableDatasetRepository.createItem(
            new PushDatasetPort.CreateItemCommand(
                crudItemId, PROJECT, releaseCandidate.datasetId(),
                "Golden CRUD value", crudInput, crudOracle,
                LabelStatus.ADJUDICATED, CURATOR.toString(), crudAt
            )
        ).block(Duration.ofSeconds(20));
        assertThat(createdWorkingItem).isNotNull();
        assertThat(createdWorkingItem.oracle()).isEqualTo(crudOracle);

        var editedOracle = new Oracle(
            Decision.BLOCK,
            Map.of(target.evaluatorCode(), new EvaluatorExpectation(
                Decision.BLOCK, null, null, List.of("LIVE_CRUD")
            ))
        );
        var editedWorkingItem = mutableDatasetRepository.updateItem(
            new PushDatasetPort.UpdateItemCommand(
                PROJECT, releaseCandidate.datasetId(), crudItemId,
                createdWorkingItem.revision(), "Golden CRUD value edited",
                new PushInput(
                    crudInput.title(), "Golden CRUD body edited",
                    crudInput.locale(), crudInput.platform(),
                    crudInput.campaignType(), crudInput.id(),
                    crudInput.insightTitle(), crudInput.insightDescription(),
                    crudInput.subjectGroupKey()
                ),
                editedOracle, LabelStatus.ADJUDICATED,
                ItemLifecycle.ACTIVE, CURATOR.toString(),
                crudAt.plusSeconds(1)
            )
        ).block(Duration.ofSeconds(20));
        assertThat(editedWorkingItem).isNotNull();
        assertThat(editedWorkingItem.oracle()).isEqualTo(editedOracle);

        var archivedWorkingItem = mutableDatasetRepository.updateItem(
            new PushDatasetPort.UpdateItemCommand(
                PROJECT, releaseCandidate.datasetId(), crudItemId,
                editedWorkingItem.revision(), editedWorkingItem.name(),
                editedWorkingItem.input(), editedWorkingItem.oracle(),
                editedWorkingItem.labelStatus(), ItemLifecycle.ARCHIVED,
                CURATOR.toString(), crudAt.plusSeconds(2)
            )
        ).block(Duration.ofSeconds(20));
        assertThat(archivedWorkingItem).isNotNull();
        assertThat(archivedWorkingItem.lifecycle())
            .isEqualTo(ItemLifecycle.ARCHIVED);
        assertThat(mutableDatasetRepository.listItems(
            PROJECT, releaseCandidate.datasetId()
        ).collectList().block(Duration.ofSeconds(20))).hasSize(120);
        assertThat(mutableDatasetRepository.findDataset(
            PROJECT, releaseCandidate.datasetId()
        ).block(Duration.ofSeconds(10)).revision())
            .isEqualTo(headBeforeCrud.revision() + 3);
        assertThat(datasetTestRunRepository.loadRevisionItems(
            releaseCandidate.revisionId()
        ).collectList().block(Duration.ofSeconds(20)))
            .containsExactlyElementsOf(executableItems);
        assertThatThrownBy(() -> executeSql("""
            UPDATE push_quality_dataset_revisions
               SET content_sha256 = repeat('0', 64)
             WHERE id = '%s'
            """.formatted(releaseCandidate.revisionId())))
            .hasMessageContaining("append-only");
        assertThatThrownBy(() -> executeSql("""
            UPDATE push_quality_dataset_revision_items
               SET item_name = item_name || ' changed'
             WHERE revision_id = '%s'
            """.formatted(releaseCandidate.revisionId())))
            .hasMessageContaining("append-only");
        var controlIsolationReferences = datasetRepository
            .listControlIsolationReferences(
                PROJECT, target.id(), releaseCandidate.datasetId(),
                releaseCandidate.revisionId(),
                Instant.parse("2100-01-01T00:00:00Z")
            ).collectList().block(Duration.ofSeconds(20));
        assertThat(controlIsolationReferences).isNotNull()
            .anySatisfy(reference -> {
                assertThat(reference.storageKind())
                    .isEqualTo("PER_EVALUATOR_GOLDEN");
                assertThat(reference.ownerId()).isEqualTo(target.id());
            })
            .anySatisfy(reference -> assertThat(reference.candidateKey())
                .startsWith("dataset-revision:" + replayProductionRevisionId))
            .noneSatisfy(reference -> assertThat(reference.candidateKey())
                .startsWith("dataset-revision:" + releaseCandidate.revisionId()))
            .noneSatisfy(reference -> assertThat(reference.candidateKey())
                .startsWith("dataset:" + releaseCandidate.datasetId() + ":"));
        var sourceIsolationReferences = datasetRepository.listIsolationReferences(
            PROJECT, target.id(), Instant.parse("2100-01-01T00:00:00Z")
        ).collectList().block(Duration.ofSeconds(20));
        assertThat(sourceIsolationReferences).isNotNull()
            .anySatisfy(reference -> {
                assertThat(reference.candidateKey())
                    .startsWith("dataset-revision:" + releaseCandidate.revisionId());
                assertThat(reference.inlineContent()).isNotNull();
            });
        assertThat(comparisonRepository.isGoldenEvidenceCompatible(
            PROJECT, releaseCandidate.revisionId(), target.evaluatorCode(),
            target.anchorEvaluatorVersionId()
        ).block(Duration.ofSeconds(10)))
            .as("the exact evaluator anchor may replay its own release")
            .isTrue();
        assertThat(comparisonRepository.isGoldenEvidenceCompatible(
            PROJECT, releaseCandidate.revisionId(), sibling.evaluatorCode(),
            sibling.anchorEvaluatorVersionId()
        ).block(Duration.ofSeconds(10)))
            .as("a sibling evaluator cannot replay another dataset")
            .isFalse();
        var siblingAfterPublication = datasetRepository.find(
            PROJECT, sibling.id()
        ).block(Duration.ofSeconds(10));
        assertThat(siblingAfterPublication).isNotNull();
        assertThat(siblingAfterPublication.status())
            .isEqualTo(sibling.status());
        assertThat(siblingAfterPublication.aggregateRevision())
            .isEqualTo(sibling.aggregateRevision());

        var partialProgress = datasetRepository.progress(PROJECT, programId)
            .block(Duration.ofSeconds(10));
        assertThat(partialProgress).isNotNull();
        assertThat(partialProgress.total()).isEqualTo(evaluators.size());
        assertThat(partialProgress.published()).isZero();
        assertThat(partialProgress.ready()).isOne();
        assertThat(partialProgress.blocked()).isZero();
        assertThat(partialProgress.inProgress())
            .isEqualTo(evaluators.size() - 1);
        assertThat(partialProgress.allPublished()).isFalse();
        assertThat(partialProgress.stage()).isEqualTo("NOT_STARTED");
        assertThat(partialProgress.runStatus()).isEqualTo("NOT_STARTED");
        assertThat(partialProgress.stageCompleted()).isZero();
        assertThat(partialProgress.stageRequired()).isZero();
        assertThat(partialProgress.activityFresh()).isFalse();
        assertThat(partialProgress.sourceItemCount()).isPositive();
        assertThat(partialProgress.requiredSourceItemCount())
            .isGreaterThan(partialProgress.sourceItemCount());
        assertThat(partialProgress.annotationUnitCount()).isPositive();
        assertThat(partialProgress.reviewVoteCount()).isPositive();
        assertThat(partialProgress.oracleCount()).isPositive();
        assertThat(partialProgress.updatedAt())
            .isAfterOrEqualTo(partialProgress.startedAt());
        assertThat(partialProgress.staleAfterSeconds()).isEqualTo(900);

        List<PushGoldenDatasetPort.DatasetSummary> collisionTargets =
            datasetRepository.list(PROJECT, programId)
                .filter(value -> !value.id().equals(target.id()))
                .take(4).collectList().block(Duration.ofSeconds(10));
        assertThat(collisionTargets).isNotNull().hasSize(4);
        List<String> collisionKinds = List.of(
            "EXACT", "NORMALIZED", "SEMANTIC", "TEMPLATE"
        );
        for (int index = 0; index < collisionKinds.size(); index++) {
            var collisionTarget = collisionTargets.get(index);
            freezeIndependentDataset(
                collisionTarget, programId,
                Instant.parse("2026-09-06T00:31:00Z")
                    .plusSeconds(index)
            );
            String kind = collisionKinds.get(index);
            String collisionHash = switch (kind) {
                case "EXACT" -> goldenHash(target.id(), "exact-1");
                case "NORMALIZED" ->
                    goldenHash(target.id(), "normalized-1");
                case "SEMANTIC" -> goldenHash(target.id(), "semantic-1");
                case "TEMPLATE" -> goldenHash(target.id(), "template-1");
                default -> throw new IllegalStateException(kind);
            };
            var collisionCommand = collisionImport(
                collisionTarget, kind, collisionHash, index
            );

            assertThatThrownBy(() -> datasetRepository
                .importCorpus(collisionCommand)
                .block(Duration.ofSeconds(30)))
                .isInstanceOf(PushQualityFailure.class)
                .hasMessageContaining(
                    "GOLDEN_DATASET_IMPORT_OVERLAP_OR_CONSTRAINT_CONFLICT"
                );
            var unchanged = datasetRepository.find(
                PROJECT, collisionTarget.id()
            ).block(Duration.ofSeconds(10));
            assertThat(unchanged).isNotNull();
            assertThat(unchanged.status()).isEqualTo("REGISTRY_FROZEN");
            assertThat(unchanged.aggregateRevision()).isEqualTo(2);
            assertThat(unchanged.sourceItemCount()).isZero();
            assertThat(count("""
                SELECT count(*)
                  FROM push_quality_golden_dataset_imports
                 WHERE golden_dataset_id = '%s'
                """.formatted(collisionTarget.id()))).isZero();
        }
    }

    @Test
    void createsOneAtomicDraftUnderConcurrentReplayAndRejectsKeyReuse()
        throws Exception {
        var isolated = isolatedDraftFixture("concurrent-current-draft");
        var profile = isolated.profile();
        var evaluators = isolated.evaluators();
        assertThat(profile).isNotNull();
        assertThat(evaluators).isNotNull().isNotEmpty();

        String idempotency = "1".repeat(64);
        String fingerprint = "2".repeat(64);
        PushGoldenProgramPort.CreateDraft first = command(
            isolated.projectId(),
            UUID.fromString("75800000-0000-4000-8000-000000000101"),
            UUID.fromString("75800000-0000-4000-8000-000000000102"),
            idempotency, fingerprint, profile, evaluators, false
        );
        PushGoldenProgramPort.CreateDraft concurrentReplay = command(
            isolated.projectId(),
            UUID.fromString("75800000-0000-4000-8000-000000000103"),
            UUID.fromString("75800000-0000-4000-8000-000000000104"),
            idempotency, fingerprint, profile, evaluators, false
        );

        List<PushGoldenProgramPort.DraftProgram> results =
            reactor.core.publisher.Flux.merge(
                repository.createDraft(first),
                repository.createDraft(concurrentReplay)
            ).collectList().block(Duration.ofSeconds(30));

        assertThat(results).isNotNull().hasSize(2);
        assertThat(results).extracting(PushGoldenProgramPort.DraftProgram::id)
            .containsOnly(results.getFirst().id());
        assertThat(results.getFirst().id())
            .isIn(first.id(), concurrentReplay.id());
        assertThat(results).extracting(
            PushGoldenProgramPort.DraftProgram::idempotentReplay
        ).containsExactlyInAnyOrder(false, true);
        assertThat(results).allSatisfy(value -> {
            assertThat(value.status()).isEqualTo("DRAFT");
            assertThat(value.evaluatorPlanCount()).isEqualTo(evaluators.size());
            assertThat(value.requestFingerprint()).isEqualTo(fingerprint);
        });
        assertThat(count("""
            SELECT count(*) FROM push_quality_golden_programs
             WHERE project_id = '%s'
               AND created_by = '75700000-0000-4000-8000-000000000015'
               AND idempotency_key_hash = repeat('1', 64)
            """.formatted(isolated.projectId()))).isOne();
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_golden_evaluator_plans plan
              JOIN push_quality_golden_programs program
                ON program.id = plan.program_id
             WHERE program.idempotency_key_hash = repeat('1', 64)
            """)).isEqualTo(evaluators.size());
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_golden_program_events event
              JOIN push_quality_golden_programs program
                ON program.id = event.program_id
             WHERE program.idempotency_key_hash = repeat('1', 64)
            """)).isOne();

        PushGoldenProgramPort.CreateDraft mismatch = command(
            isolated.projectId(),
            UUID.randomUUID(), UUID.randomUUID(), idempotency,
            "3".repeat(64), profile, evaluators, false
        );
        assertThatThrownBy(() -> repository.createDraft(mismatch)
            .block(Duration.ofSeconds(10)))
            .isInstanceOf(PushQualityFailure.class)
            .hasMessageContaining("GOLDEN_DRAFT_IDEMPOTENCY_KEY_REUSED");

        UUID invalidProgram = UUID.fromString(
            "75800000-0000-4000-8000-000000000105"
        );
        var invalidScope = isolatedDraftFixture("invalid-current-draft");
        PushGoldenProgramPort.CreateDraft invalid = command(
            invalidScope.projectId(),
            invalidProgram,
            UUID.fromString("75800000-0000-4000-8000-000000000106"),
            "4".repeat(64), "5".repeat(64), invalidScope.profile(), invalidScope.evaluators(), true
        );
        assertThatThrownBy(() -> repository.createDraft(invalid)
            .block(Duration.ofSeconds(20))).isInstanceOf(RuntimeException.class);
        assertThat(count("""
            SELECT count(*) FROM push_quality_golden_programs
             WHERE id = '75800000-0000-4000-8000-000000000105'
            """)).isZero();
        assertThat(count("""
            SELECT count(*) FROM push_quality_golden_evaluator_plans
             WHERE program_id = '75800000-0000-4000-8000-000000000105'
            """)).isZero();
        assertThat(count("""
            SELECT count(*) FROM push_quality_golden_program_events
             WHERE program_id = '75800000-0000-4000-8000-000000000105'
            """)).isZero();
    }


    private static void persistWorkingSourcePayload(UUID datasetId, UUID sourceId)
        throws Exception {
        var content = new NormalizedContent("Сыр и ёжик 🧀", "Проверка точного текста",
            "Предпочтения", "Без подмены кириллицы");
        byte[] payload = PushNormalizedContentCodec.encode(content);
        fixtureDatabase.sql("""
                INSERT INTO push_quality_dataset_artifacts (
                    project_id, artifact_kind, scope_id, artifact_id, payload,
                    content_sha256, content_length, reference_sha256
                ) VALUES (:project, 'GOLDEN_DATASET_SOURCE', :dataset, :source,
                    :payload, encode(digest(:payload, 'sha256'), 'hex'),
                    octet_length(:payload), :reference)
                ON CONFLICT DO NOTHING
                """)
            .bind("project", PROJECT).bind("dataset", datasetId).bind("source", sourceId)
            .bind("payload", payload)
            .bind("reference", PushContentFingerprints.normalizedContentHash(content))
            .fetch().rowsUpdated().block(Duration.ofSeconds(10));
    }

    private record DraftFixture(UUID projectId, PushGoldenProgramPort.ProfilePublication profile,
                                List<PushGoldenProgramPort.EvaluatorCandidate> evaluators) { }

    private static DraftFixture isolatedDraftFixture(String scope) throws Exception {
        UUID projectId = replayUuid(PROJECT,scope+":project");
        UUID profileId = replayUuid(PROJECT,scope+":profile");
        UUID publicationId = replayUuid(PROJECT,scope+":publication");
        try (Connection connection = POSTGRES.createConnection(""); Statement statement = connection.createStatement()) {
            seedPipelineProjectFixture(statement,projectId,profileId,publicationId,scope,scope);
        }
        return new DraftFixture(projectId,repository.findPublication(projectId,publicationId).block(Duration.ofSeconds(10)),
            repository.listActiveLlmEvaluators(projectId,publicationId).collectList().block(Duration.ofSeconds(10)));
    }

    private static UUID fixtureIdentity(String scope, String purpose) {
        return UUID.nameUUIDFromBytes(("current-golden-fixture:"+scope+":"+purpose)
            .getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }


    private static String goldenHash(UUID programId, String purpose) {
        return PushEvaluatorQualityPolicyService.sha256Text(
            programId + ":" + purpose
        );
    }

    private static ExactReleaseReplayFixture seedExactReleaseReplay(
        PushGoldenDatasetPort.DatasetSummary target,
        PushGoldenDatasetReleasePort.ReleaseCandidate candidate,
        UUID comparisonId,
        UUID productionDatasetId,
        UUID productionRevisionId
    ) throws Exception {
        ExactReplayAnchor anchor = exactReplayAnchor(target);
        UUID publicationId = replayUuid(target.id(), "publication");
        UUID productionItemId = replayUuid(target.id(), "production-item");
        UUID calibrationDatasetId = replayUuid(
            target.id(), "calibration-dataset"
        );
        UUID calibrationRevisionId = replayUuid(
            target.id(), "calibration-revision"
        );
        UUID calibrationItemId = replayUuid(
            target.id(), "calibration-item"
        );
        UUID calibrationRunId = replayUuid(target.id(), "calibration-run");
        UUID pilotId = replayUuid(target.id(), "annotation-pilot");
        UUID pilotSlotId = replayUuid(target.id(), "annotation-pilot-slot");
        UUID annotationBatchId = replayUuid(
            target.id(), "production-annotation-batch"
        );
        UUID goldenRunId = replayUuid(target.id(), "golden-run");
        UUID productionRunId = replayUuid(target.id(), "production-run");
        UUID goldenObservationId = replayUuid(
            target.id(), "golden-observation"
        );
        UUID productionObservationId = replayUuid(
            target.id(), "production-observation"
        );
        UUID goldenSlotId = replayUuid(target.id(), "golden-slot");
        UUID productionSlotId = replayUuid(target.id(), "production-slot");
        UUID goldenSliceId = replayUuid(target.id(), "golden-slice");
        UUID productionSliceId = replayUuid(
            target.id(), "production-slice"
        );
        String productionRevisionHash = goldenHash(
            target.id(), "replay-production-revision"
        );
        String calibrationRevisionHash = goldenHash(
            target.id(), "replay-calibration-revision"
        );
        String goldenPopulation = goldenHash(
            target.id(), "replay-golden-population"
        );
        String productionPopulation = goldenHash(
            target.id(), "replay-production-population"
        );
        String goldenManifest = goldenHash(
            target.id(), "replay-golden-manifest"
        );
        String productionManifest = goldenHash(
            target.id(), "replay-production-manifest"
        );
        String productionSampling = goldenHash(
            target.id(), "replay-production-sampling"
        );
        String contentHash = goldenHash(target.id(), "replay-content");
        String metricSnapshotHash = goldenHash(
            target.id(), "replay-metrics"
        );
        String pilotSnapshot = objectMapper.createObjectNode()
            .put("mode", "INITIAL_BASELINE")
            .put("policyVersionId", anchor.policyVersionId().toString())
            .put("datasetRevisionId", calibrationRevisionId.toString())
            .put("profilePublicationId", publicationId.toString())
            .put("candidateRunId", calibrationRunId.toString())
            .put("targetSize", 1)
            .toString();
        String pilotHash = goldenHash(target.id(), "replay-pilot-snapshot");

        try (Connection connection = POSTGRES.createConnection("")) {
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                seedReplayPublication(
                    statement, target, anchor, publicationId
                );
                seedReplayDataset(
                    statement, target.evaluatorCode(), productionDatasetId,
                    productionRevisionId, productionItemId,
                    "PRODUCTION_MONITORING", productionRevisionHash
                );
                seedReplayDataset(
                    statement, target.evaluatorCode(), calibrationDatasetId,
                    calibrationRevisionId, calibrationItemId, "CALIBRATION",
                    calibrationRevisionHash
                );
                seedReplayRun(
                    statement, target, anchor, publicationId,
                    calibrationRunId, calibrationDatasetId,
                    calibrationRevisionId, "CALIBRATION", 1,
                    "calibration"
                );
                seedReplayPilot(
                    statement, target, anchor, publicationId,
                    calibrationDatasetId, calibrationRevisionId,
                    calibrationRevisionHash, calibrationRunId, pilotId,
                    pilotSlotId, pilotSnapshot, pilotHash
                );
                seedReplayProductionBatch(
                    statement, target, anchor, productionDatasetId,
                    productionRevisionId, annotationBatchId, pilotId,
                    pilotSnapshot, pilotHash, productionSampling
                );
                seedReplayRun(
                    statement, target, anchor, publicationId, goldenRunId,
                    candidate.datasetId(), candidate.revisionId(), "HELD_OUT",
                    candidate.itemCount(), "golden"
                );
                seedReplayRun(
                    statement, target, anchor, publicationId,
                    productionRunId, productionDatasetId,
                    productionRevisionId, "PRODUCTION_MONITORING", 1,
                    "production"
                );
                seedReplayObservation(
                    statement, target, anchor, goldenObservationId,
                    goldenRunId, candidate.datasetId(), candidate.revisionId(),
                    "GOLDEN", null, candidate.itemCount(), goldenPopulation,
                    goldenManifest, "golden"
                );
                seedReplayObservation(
                    statement, target, anchor, productionObservationId,
                    productionRunId, productionDatasetId,
                    productionRevisionId, "PRODUCTION", annotationBatchId, 1,
                    productionPopulation, productionManifest, "production"
                );
                seedReplayComparison(
                    statement, target, candidate, anchor, publicationId,
                    comparisonId, productionDatasetId, productionRevisionId,
                    goldenRunId, productionRunId, goldenObservationId,
                    productionObservationId, goldenSlotId, productionSlotId,
                    goldenSliceId, productionSliceId, goldenPopulation,
                    productionPopulation, goldenManifest, productionManifest,
                    productionSampling, contentHash, metricSnapshotHash
                );
                connection.commit();
            } catch (Exception failure) {
                connection.rollback();
                throw failure;
            }
        }
        return new ExactReleaseReplayFixture(
            anchor.policyVersionId(), contentHash, metricSnapshotHash
        );
    }

    private static ExactReplayAnchor exactReplayAnchor(
        PushGoldenDatasetPort.DatasetSummary target
    ) throws Exception {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(("""
                 SELECT policy.id AS policy_id,
                        policy.content_hash AS policy_content_hash,
                        version.content_digest AS artifact_digest,
                        version.created_by AS version_author_id
                   FROM push_evaluator_template_versions version
                   JOIN push_evaluator_quality_policy_versions policy
                     ON policy.project_id = '%s'
                    AND policy.evaluator_code = version.evaluator_code
                    AND policy.status = 'PUBLISHED'
                  WHERE version.id = '%s'
                    AND version.evaluator_code = '%s'
                  ORDER BY policy.version_number DESC
                  LIMIT 1
                 """).formatted(
                 PROJECT, target.anchorEvaluatorVersionId(),
                 target.evaluatorCode()
             ))) {
            assertThat(result.next()).isTrue();
            return new ExactReplayAnchor(
                result.getObject("policy_id", UUID.class),
                result.getString("policy_content_hash"),
                result.getString("artifact_digest"),
                result.getString("version_author_id")
            );
        }
    }

    private static void seedReplayPublication(
        Statement statement,
        PushGoldenDatasetPort.DatasetSummary target,
        ExactReplayAnchor anchor,
        UUID publicationId
    ) throws SQLException {
        statement.executeUpdate(("""
            INSERT INTO push_evaluator_profile_publications (
                id, project_id, profile_id, profile_version,
                publication_version, evaluator_bindings_json,
                execution_plan_digest, published_by, published_at
            )
            SELECT '%s', '%s', '%s', 2,
                   'push-evaluator-profile-v1-publication-v1',
                   jsonb_build_array(jsonb_build_object(
                       'evaluatorCode', version.evaluator_code,
                       'evaluatorVersionId', version.id,
                       'evaluatorVersion', version.version_number,
                       'definitionDigest', version.content_digest,
                       'executionConfiguration',
                           version.runtime_configuration_json
                   )), '%s', 'golden-replay-fixture',
                   '2026-09-06T04:10:00Z'
              FROM push_evaluator_template_versions version
             WHERE version.id = '%s'
               AND version.evaluator_code = '%s'
               AND version.content_digest = '%s'
            """).formatted(
            publicationId, PROJECT, PROFILE,
            goldenHash(target.id(), "replay-publication"),
            target.anchorEvaluatorVersionId(), target.evaluatorCode(),
            anchor.artifactDigest()
        ));
    }

    private static void seedReplayDataset(
        Statement statement,
        String evaluatorCode,
        UUID datasetId,
        UUID revisionId,
        UUID itemId,
        String purpose,
        String revisionHash
    ) throws SQLException {
        statement.executeUpdate(("""
            INSERT INTO push_quality_datasets (
                id, project_id, name, description, purpose, status, revision,
                created_by, created_at, updated_by, updated_at
            ) VALUES (
                '%s', '%s', 'V770 exact replay %s %s', '', '%s', 'ACTIVE', 1,
                'golden-replay-fixture', '2026-09-06T04:11:00Z',
                'golden-replay-fixture', '2026-09-06T04:11:00Z'
            )
            """).formatted(
            datasetId, PROJECT, evaluatorCode, purpose, purpose
        ));
        statement.executeUpdate(("""
            INSERT INTO push_quality_dataset_items (
                id, project_id, dataset_id, item_name, push_title, push_body,
                locale, platform, campaign_type, overall_verdict,
                evaluator_expectations, label_status, lifecycle, revision,
                created_by, created_at, updated_by, updated_at
            ) VALUES (
                '%s', '%s', '%s', 'Independent replay item',
                'Independent replay title', 'Independent replay body',
                'ru', 'PUSH', 'PROMO', 'PASS', '{}', 'ADJUDICATED',
                'ACTIVE', 1, 'golden-replay-fixture',
                '2026-09-06T04:11:00Z', 'golden-replay-fixture',
                '2026-09-06T04:11:00Z'
            )
            """).formatted(itemId, PROJECT, datasetId));
        statement.executeUpdate(("""
            INSERT INTO push_quality_dataset_revisions (
                id, project_id, dataset_id, revision_number, dataset_revision,
                purpose, item_count, content_sha256, created_by, created_at
            ) VALUES (
                '%s', '%s', '%s', 1, 1, '%s', 1, '%s',
                'golden-replay-fixture', '2026-09-06T04:11:00Z'
            )
            """).formatted(
            revisionId, PROJECT, datasetId, purpose, revisionHash
        ));
        statement.executeUpdate(("""
            INSERT INTO push_quality_dataset_revision_items (
                revision_id, item_id, ordinal, item_revision, item_name,
                input_snapshot, oracle_snapshot, label_status,
                project_id, dataset_id
            ) VALUES (
                '%s', '%s', 1, 1, 'Independent replay item',
                '{"title":"Independent replay title",'
                    '"description":"Independent replay body"}',
                '{"label":"PASS"}', 'ADJUDICATED', '%s', '%s'
            )
            """).formatted(revisionId, itemId, PROJECT, datasetId));
    }

    private static void seedReplayRun(
        Statement statement,
        PushGoldenDatasetPort.DatasetSummary target,
        ExactReplayAnchor anchor,
        UUID publicationId,
        UUID runId,
        UUID datasetId,
        UUID revisionId,
        String purpose,
        int itemCount,
        String seed
    ) throws SQLException {
        statement.executeUpdate(("""
            INSERT INTO push_quality_dataset_test_runs (
                id, project_id, dataset_id, dataset_revision_id,
                profile_publication_id, profile_id, profile_version,
                execution_plan_digest, run_plan, purpose, status, revision,
                attempt, item_count, completed_item_count, failed_item_count,
                request_fingerprint, idempotency_key_hash, metrics,
                created_by, created_at, started_at, updated_at, completed_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', '%s', 2, '%s',
                '{"request":{"profilePublicationId":"%s"},'
                    '"publicationId":"%s"}',
                '%s', 'COMPLETED', 1, 1, %d, %d, 0, '%s', '%s', '{}',
                'golden-replay-worker', '2026-09-06T04:12:00Z',
                '2026-09-06T04:12:01Z', '2026-09-06T04:12:02Z',
                '2026-09-06T04:12:02Z'
            )
            """).formatted(
            runId, PROJECT, datasetId, revisionId, publicationId, PROFILE,
            goldenHash(target.id(), "replay-run-plan-" + seed),
            publicationId, publicationId, purpose, itemCount, itemCount,
            goldenHash(target.id(), "replay-run-request-" + seed),
            goldenHash(target.id(), "replay-run-key-" + seed)
        ));
        statement.executeUpdate(("""
            INSERT INTO push_quality_dataset_test_run_bindings (
                run_id, project_id, dataset_id, dataset_revision_id,
                evaluator_code, evaluator_version_id,
                evaluator_version_number, artifact_digest,
                output_schema_digest, binding_fingerprint, created_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', '%s', %d, '%s', '%s', '%s',
                '2026-09-06T04:12:00Z'
            )
            """).formatted(
            runId, PROJECT, datasetId, revisionId, target.evaluatorCode(),
            target.anchorEvaluatorVersionId(),
            target.anchorEvaluatorVersionNumber(), anchor.artifactDigest(),
            goldenHash(target.id(), "replay-output-schema-" + seed),
            goldenHash(target.id(), "replay-binding-" + seed)
        ));
        statement.executeUpdate(("""
            INSERT INTO push_quality_dataset_test_run_items (
                run_id, revision_item_id, ordinal, item_snapshot, status,
                prediction, quality, completed_at, project_id, dataset_id,
                dataset_revision_id
            )
            SELECT '%s', item.item_id, item.ordinal, item.input_snapshot,
                   'COMPLETED', jsonb_build_object(
                       '%s', jsonb_build_object('decision', 'PASS')
                   ), '{}', '2026-09-06T04:12:02Z', '%s', '%s', '%s'
              FROM push_quality_dataset_revision_items item
             WHERE item.revision_id = '%s'
               AND item.project_id = '%s'
               AND item.dataset_id = '%s'
            """).formatted(
            runId, target.evaluatorCode(), PROJECT, datasetId, revisionId,
            revisionId, PROJECT, datasetId
        ));
    }

    private static void seedReplayPilot(
        Statement statement,
        PushGoldenDatasetPort.DatasetSummary target,
        ExactReplayAnchor anchor,
        UUID publicationId,
        UUID calibrationDatasetId,
        UUID calibrationRevisionId,
        String calibrationRevisionHash,
        UUID calibrationRunId,
        UUID pilotId,
        UUID pilotSlotId,
        String pilotSnapshot,
        String pilotHash
    ) throws SQLException {
        statement.executeUpdate(("""
            INSERT INTO push_evaluator_quality_annotation_pilots (
                id, project_id, evaluator_code, mode, policy_version_id,
                policy_content_hash, dataset_id, dataset_revision_id,
                dataset_content_hash, item_lineage_digest,
                profile_publication_id, candidate_version_id,
                candidate_version_number, candidate_artifact_digest,
                design_effect, expected_usable_fraction,
                simulation_replications, deterministic_seed, status,
                request_fingerprint, idempotency_key_hash,
                aggregate_revision, created_by, correlation_id,
                created_at, updated_at
            )
            SELECT '%s', '%s', '%s', 'INITIAL_BASELINE', '%s', '%s',
                   '%s', '%s', '%s',
                   encode(digest(string_agg(
                       item.item_id::TEXT || ':' || item.ordinal::TEXT || ':'
                       || item.label_status || ':' || encode(digest(
                           item.oracle_snapshot::TEXT, 'sha256'
                       ), 'hex'), '|' ORDER BY item.ordinal, item.item_id
                   ), 'sha256'), 'hex'),
                   '%s', '%s', %d, '%s', 1, 0.9, 1000, 77001,
                   'REQUESTED', '%s', '%s', 1, 'golden-replay-fixture', '%s',
                   '2026-09-06T04:13:00Z', '2026-09-06T04:13:00Z'
              FROM push_quality_dataset_revision_items item
             WHERE item.revision_id = '%s'
             GROUP BY item.revision_id
            """).formatted(
            pilotId, PROJECT, target.evaluatorCode(),
            anchor.policyVersionId(), anchor.policyContentHash(),
            calibrationDatasetId, calibrationRevisionId,
            calibrationRevisionHash, publicationId,
            target.anchorEvaluatorVersionId(),
            target.anchorEvaluatorVersionNumber(), anchor.artifactDigest(),
            goldenHash(target.id(), "replay-pilot-request"),
            goldenHash(target.id(), "replay-pilot-key"),
            replayUuid(target.id(), "pilot-correlation"),
            calibrationRevisionId
        ));
        statement.executeUpdate(("""
            INSERT INTO push_evaluator_quality_annotation_pilot_slots (
                id, pilot_id, project_id, evaluator_code,
                policy_version_id, side, dataset_id, dataset_revision_id,
                profile_publication_id, evaluator_version_id,
                evaluator_version_number, artifact_digest,
                request_fingerprint, idempotency_key_hash, status,
                fencing_token, aggregate_revision, attempt,
                created_at, updated_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', 'CANDIDATE', '%s', '%s',
                '%s', '%s', %d, '%s', '%s', '%s', 'RESERVED', 0, 1, 1,
                '2026-09-06T04:13:00Z', '2026-09-06T04:13:00Z'
            )
            """).formatted(
            pilotSlotId, pilotId, PROJECT, target.evaluatorCode(),
            anchor.policyVersionId(), calibrationDatasetId,
            calibrationRevisionId, publicationId,
            target.anchorEvaluatorVersionId(),
            target.anchorEvaluatorVersionNumber(), anchor.artifactDigest(),
            goldenHash(target.id(), "replay-pilot-slot-request"),
            goldenHash(target.id(), "replay-pilot-slot-key")
        ));
        statement.executeUpdate(("""
            UPDATE push_evaluator_quality_annotation_pilots
               SET status = 'RUN_SLOTS_RESERVED', aggregate_revision = 2,
                   updated_at = '2026-09-06T04:13:01Z'
             WHERE id = '%s'
            """).formatted(pilotId));
        statement.executeUpdate(("""
            UPDATE push_evaluator_quality_annotation_pilot_slots
               SET status = 'QUEUED', test_run_id = '%s',
                   run_profile_publication_id = '%s', aggregate_revision = 2,
                   updated_at = '2026-09-06T04:13:02Z'
             WHERE id = '%s'
            """).formatted(calibrationRunId, publicationId, pilotSlotId));
        statement.executeUpdate(("""
            UPDATE push_evaluator_quality_annotation_pilots
               SET status = 'RUNNING', aggregate_revision = 3,
                   updated_at = '2026-09-06T04:13:03Z'
             WHERE id = '%s'
            """).formatted(pilotId));
        statement.executeUpdate(("""
            UPDATE push_evaluator_quality_annotation_pilot_slots
               SET status = 'RUNNING', aggregate_revision = 3,
                   updated_at = '2026-09-06T04:13:04Z'
             WHERE id = '%s'
            """).formatted(pilotSlotId));
        statement.executeUpdate(("""
            UPDATE push_evaluator_quality_annotation_pilot_slots
               SET status = 'COMPLETED', aggregate_revision = 4,
                   updated_at = '2026-09-06T04:13:05Z'
             WHERE id = '%s'
            """).formatted(pilotSlotId));
        statement.executeUpdate(("""
            UPDATE push_evaluator_quality_annotation_pilots
               SET status = 'AGGREGATING', aggregate_revision = 4,
                   updated_at = '2026-09-06T04:13:06Z'
             WHERE id = '%s'
            """).formatted(pilotId));
        statement.executeUpdate(("""
            UPDATE push_evaluator_quality_annotation_pilots
               SET status = 'READY', ready_snapshot = '%s'::jsonb,
                   snapshot_hash = '%s', sample_size_method = 'sample-size-v3',
                   target_size = 1, observed_size = 1, remaining_size = 0,
                   aggregate_revision = 5,
                   updated_at = '2026-09-06T04:13:07Z',
                   ready_at = '2026-09-06T04:13:07Z'
             WHERE id = '%s'
            """).formatted(pilotSnapshot, pilotHash, pilotId));
    }

    private static void seedReplayProductionBatch(
        Statement statement,
        PushGoldenDatasetPort.DatasetSummary target,
        ExactReplayAnchor anchor,
        UUID productionDatasetId,
        UUID productionRevisionId,
        UUID annotationBatchId,
        UUID pilotId,
        String pilotSnapshot,
        String pilotHash,
        String samplingDesignDigest
    ) throws SQLException {
        statement.executeUpdate(("""
            INSERT INTO push_quality_annotation_batches (
                id, project_id, evaluator_code, policy_version_id,
                source_type, status, sampling_frame_snapshot,
                sampling_frame_hash, selected_sample_manifest,
                selected_sample_hash, sampling_design_digest,
                target_size, selected_size, adjudicated_size,
                remaining_labels, retention_policy_version,
                raw_content_retention_until, retention_hold_active,
                published_dataset_id, published_revision_id,
                pilot_snapshot_id, pilot_snapshot, pilot_hash,
                sample_size_method, sample_size_calculated_at,
                aggregate_revision, created_by, created_at, updated_at
            ) VALUES (
                '%s', '%s', '%s', '%s', 'PRODUCTION_MONITORING',
                'PUBLISHED', '{}', '%s', '{}', '%s', '%s',
                1, 1, 1, 0, 'production-content-retention-v1',
                CURRENT_TIMESTAMP - INTERVAL '1 day', TRUE,
                '%s', '%s', '%s', '%s'::jsonb, '%s',
                'sample-size-v3', '2026-09-06T04:13:07Z', 7,
                'golden-replay-fixture', CURRENT_TIMESTAMP - INTERVAL '2 days',
                CURRENT_TIMESTAMP - INTERVAL '2 days'
            )
            """).formatted(
            annotationBatchId, PROJECT, target.evaluatorCode(),
            anchor.policyVersionId(),
            goldenHash(target.id(), "replay-sampling-frame"),
            goldenHash(target.id(), "replay-selected-sample"),
            samplingDesignDigest, productionDatasetId, productionRevisionId,
            pilotId, pilotSnapshot, pilotHash
        ));
    }

    private static void seedReplayObservation(
        Statement statement,
        PushGoldenDatasetPort.DatasetSummary target,
        ExactReplayAnchor anchor,
        UUID observationId,
        UUID runId,
        UUID datasetId,
        UUID revisionId,
        String sourceType,
        UUID annotationBatchId,
        int itemCount,
        String populationFingerprint,
        String manifestDigest,
        String seed
    ) throws SQLException {
        String annotationSql = annotationBatchId == null
            ? "NULL" : "'" + annotationBatchId + "'";
        statement.executeUpdate(("""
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
                %d, %d, %d, 0, 0, 0, 'projector-v1', 'calculator-v1',
                'statistics-v1', 'rng-v1', '2026-09-06T04:15:00Z'
            )
            """).formatted(
            observationId, PROJECT, target.evaluatorCode(),
            target.anchorEvaluatorVersionId(),
            target.anchorEvaluatorVersionNumber(), anchor.artifactDigest(),
            sourceType, datasetId, revisionId, runId, annotationSql,
            manifestDigest, populationFingerprint,
            goldenHash(target.id(), "replay-slice-" + seed),
            goldenHash(target.id(), "replay-config-" + seed),
            goldenHash(target.id(), "replay-evidence-" + seed),
            itemCount, itemCount, itemCount
        ));
    }

    private static void seedReplayComparison(
        Statement statement,
        PushGoldenDatasetPort.DatasetSummary target,
        PushGoldenDatasetReleasePort.ReleaseCandidate candidate,
        ExactReplayAnchor anchor,
        UUID publicationId,
        UUID comparisonId,
        UUID productionDatasetId,
        UUID productionRevisionId,
        UUID goldenRunId,
        UUID productionRunId,
        UUID goldenObservationId,
        UUID productionObservationId,
        UUID goldenSlotId,
        UUID productionSlotId,
        UUID goldenSliceId,
        UUID productionSliceId,
        String goldenPopulation,
        String productionPopulation,
        String goldenManifest,
        String productionManifest,
        String productionSampling,
        String contentHash,
        String metricSnapshotHash
    ) throws SQLException {
        long baselineHeadRevision = 0;
        try (ResultSet result = statement.executeQuery(("""
            SELECT COALESCE((
                       SELECT aggregate_revision
                         FROM push_evaluator_quality_baseline_heads
                        WHERE project_id = '%s'
                          AND evaluator_code = '%s'
                   ), 0)
            """).formatted(PROJECT, target.evaluatorCode()))) {
            assertThat(result.next()).isTrue();
            baselineHeadRevision = result.getLong(1);
        }
        statement.executeUpdate(("""
            INSERT INTO push_evaluator_quality_comparisons (
                id, project_id, evaluator_code, purpose, comparison_type,
                baseline_version_id, baseline_version_number,
                baseline_artifact_digest, candidate_version_id,
                candidate_version_number, candidate_artifact_digest,
                candidate_author_id, policy_version_id, status,
                request_fingerprint, idempotency_key_hash,
                baseline_head_revision_at_creation, aggregate_revision,
                created_by, created_at, updated_at
            ) VALUES (
                '%s', '%s', '%s', 'APPROVAL', 'INITIAL_BASELINE',
                NULL, NULL, NULL, '%s', %d, '%s', '%s', '%s',
                'RUN_SLOTS_RESERVED', '%s', '%s', %d, 1,
                'golden-replay-fixture', '2026-09-06T04:16:00Z',
                '2026-09-06T04:16:00Z'
            )
            """).formatted(
            comparisonId, PROJECT, target.evaluatorCode(),
            target.anchorEvaluatorVersionId(),
            target.anchorEvaluatorVersionNumber(), anchor.artifactDigest(),
            anchor.versionAuthorId(), anchor.policyVersionId(),
            goldenHash(target.id(), "replay-comparison-request"),
            goldenHash(target.id(), "replay-comparison-key"),
            baselineHeadRevision
        ));
        seedReplayEvidenceReference(
            statement, target, comparisonId, "GOLDEN", candidate.datasetId(),
            candidate.revisionId(), goldenPopulation, goldenManifest, null,
            candidate.itemCount()
        );
        seedReplayEvidenceReference(
            statement, target, comparisonId, "PRODUCTION",
            productionDatasetId, productionRevisionId, productionPopulation,
            productionManifest, productionSampling, 1
        );
        seedReplayComparisonSlot(
            statement, target, anchor, publicationId, comparisonId,
            goldenSlotId, "GOLDEN", candidate.datasetId(),
            candidate.revisionId(), goldenRunId, "golden"
        );
        seedReplayComparisonSlot(
            statement, target, anchor, publicationId, comparisonId,
            productionSlotId, "PRODUCTION", productionDatasetId,
            productionRevisionId, productionRunId, "production"
        );
        seedReplayComparisonSlice(
            statement, target, comparisonId, goldenSliceId, "GOLDEN",
            candidate.datasetId(), candidate.revisionId(),
            goldenObservationId, goldenRunId, goldenPopulation,
            goldenManifest, null, "golden"
        );
        seedReplayComparisonSlice(
            statement, target, comparisonId, productionSliceId, "PRODUCTION",
            productionDatasetId, productionRevisionId,
            productionObservationId, productionRunId, productionPopulation,
            productionManifest, productionSampling, "production"
        );
        for (String status : new String[]{
            "EVIDENCE_RUNS_QUEUED", "EVIDENCE_RUNNING",
            "OBSERVATIONS_PROJECTING", "CALCULATING"
        }) {
            statement.executeUpdate(("""
                UPDATE push_evaluator_quality_comparisons
                   SET status = '%s',
                       aggregate_revision = aggregate_revision + 1,
                       updated_at = '2026-09-06T04:16:30Z'
                 WHERE id = '%s'
                """).formatted(status, comparisonId));
        }
        statement.executeUpdate(("""
            UPDATE push_evaluator_quality_comparisons
               SET status = 'READY', content_hash = '%s',
                   metric_snapshot_hash = '%s',
                   recommendation = 'INITIAL_BASELINE_READY',
                   recommendation_reasons = '[]',
                   aggregate_revision = aggregate_revision + 1,
                   updated_at = '2026-09-06T04:17:00Z',
                   ready_at = '2026-09-06T04:17:00Z'
             WHERE id = '%s'
            """).formatted(contentHash, metricSnapshotHash, comparisonId));
    }

    private static void seedReplayEvidenceReference(
        Statement statement,
        PushGoldenDatasetPort.DatasetSummary target,
        UUID comparisonId,
        String sourceType,
        UUID datasetId,
        UUID revisionId,
        String populationFingerprint,
        String manifestDigest,
        String samplingDesignDigest,
        int itemCount
    ) throws SQLException {
        String samplingSql = samplingDesignDigest == null
            ? "NULL" : "'" + samplingDesignDigest + "'";
        statement.executeUpdate(("""
            INSERT INTO push_evaluator_quality_comparison_evidence_refs (
                comparison_id, project_id, evaluator_code, source_type,
                dataset_id, dataset_revision_id, oracle_authority_model,
                population_fingerprint,
                manifest_digest, sampling_design_digest, label_status,
                labeled_count, target_count, remaining_count,
                effective_sample_size, created_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', '%s', 'UNKNOWN', '%s', '%s', %s,
                'READY', %d, %d, 0, %d, '2026-09-06T04:16:00Z'
            )
            """).formatted(
            comparisonId, PROJECT, target.evaluatorCode(), sourceType,
            datasetId, revisionId, populationFingerprint, manifestDigest,
            samplingSql, itemCount, itemCount, itemCount
        ));
    }

    private static void seedReplayComparisonSlot(
        Statement statement,
        PushGoldenDatasetPort.DatasetSummary target,
        ExactReplayAnchor anchor,
        UUID publicationId,
        UUID comparisonId,
        UUID slotId,
        String sourceType,
        UUID datasetId,
        UUID revisionId,
        UUID runId,
        String seed
    ) throws SQLException {
        statement.executeUpdate(("""
            INSERT INTO push_evaluator_quality_comparison_run_slots (
                id, comparison_id, project_id, evaluator_code, source_type,
                side, dataset_id, dataset_revision_id, profile_publication_id,
                evaluator_version_id, evaluator_version_number,
                artifact_digest, request_fingerprint, idempotency_key_hash,
                status, fencing_token, aggregate_revision, attempt,
                created_at, updated_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', 'CANDIDATE', '%s', '%s',
                '%s', '%s', %d, '%s', '%s', '%s', 'RESERVED', 0, 1, 1,
                '2026-09-06T04:16:10Z', '2026-09-06T04:16:10Z'
            )
            """).formatted(
            slotId, comparisonId, PROJECT, target.evaluatorCode(), sourceType,
            datasetId, revisionId, publicationId,
            target.anchorEvaluatorVersionId(),
            target.anchorEvaluatorVersionNumber(), anchor.artifactDigest(),
            goldenHash(target.id(), "replay-slot-request-" + seed),
            goldenHash(target.id(), "replay-slot-key-" + seed)
        ));
        statement.executeUpdate(("""
            UPDATE push_evaluator_quality_comparison_run_slots
               SET status = 'QUEUED', test_run_id = '%s', fencing_token = 1,
                   aggregate_revision = 2,
                   updated_at = '2026-09-06T04:16:11Z'
             WHERE id = '%s'
            """).formatted(runId, slotId));
        statement.executeUpdate(("""
            UPDATE push_evaluator_quality_comparison_run_slots
               SET status = 'RUNNING', aggregate_revision = 3,
                   updated_at = '2026-09-06T04:16:12Z'
             WHERE id = '%s'
            """).formatted(slotId));
        statement.executeUpdate(("""
            UPDATE push_evaluator_quality_comparison_run_slots
               SET status = 'COMPLETED', aggregate_revision = 4,
                   updated_at = '2026-09-06T04:16:13Z'
             WHERE id = '%s'
            """).formatted(slotId));
    }

    private static void seedReplayComparisonSlice(
        Statement statement,
        PushGoldenDatasetPort.DatasetSummary target,
        UUID comparisonId,
        UUID sliceId,
        String sourceType,
        UUID datasetId,
        UUID revisionId,
        UUID observationId,
        UUID runId,
        String populationFingerprint,
        String manifestDigest,
        String samplingDesignDigest,
        String seed
    ) throws SQLException {
        String samplingSql = samplingDesignDigest == null
            ? "NULL" : "'" + samplingDesignDigest + "'";
        statement.executeUpdate(("""
            INSERT INTO push_evaluator_quality_comparison_slices (
                id, comparison_id, project_id, evaluator_code, source_type,
                dataset_id, dataset_revision_id, baseline_observation_id,
                candidate_observation_id, baseline_test_run_id,
                candidate_test_run_id, population_fingerprint,
                manifest_digest, sampling_design_digest,
                slice_definition_digest, created_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s', '%s', '%s', NULL, '%s', NULL,
                '%s', '%s', '%s', %s, '%s', '2026-09-06T04:16:20Z'
            )
            """).formatted(
            sliceId, comparisonId, PROJECT, target.evaluatorCode(), sourceType,
            datasetId, revisionId, observationId, runId,
            populationFingerprint, manifestDigest, samplingSql,
            goldenHash(target.id(), "replay-slice-definition-" + seed)
        ));
    }

    private static UUID replayUuid(UUID goldenDatasetId, String purpose) {
        return UUID.nameUUIDFromBytes((
            "v770-exact-release-replay:" + goldenDatasetId + ":" + purpose
        ).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private record ExactReplayAnchor(
        UUID policyVersionId,
        String policyContentHash,
        String artifactDigest,
        String versionAuthorId
    ) {
    }

    private record ExactReleaseReplayFixture(
        UUID policyVersionId,
        String contentHash,
        String metricSnapshotHash
    ) {
    }


    private static void executeSql(String sql) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }

    private static void seedAuthoritativeProjectFixture() throws Exception {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            statement.executeUpdate("""
                INSERT INTO iam_users (
                    id, account_type, identity_source, username,
                    normalized_username, display_name, password_hash,
                    status, interactive_login_allowed
                ) VALUES
                    ('75700000-0000-4000-8000-000000000011',
                     'HUMAN', 'LOCAL', 'golden-annotator-one',
                     'golden-annotator-one', 'Golden Annotator One',
                     '{noop}golden-one', 'ACTIVE', TRUE),
                    ('75700000-0000-4000-8000-000000000012',
                     'HUMAN', 'LOCAL', 'golden-annotator-two',
                     'golden-annotator-two', 'Golden Annotator Two',
                     '{noop}golden-two', 'ACTIVE', TRUE),
                    ('75700000-0000-4000-8000-000000000013',
                     'HUMAN', 'LOCAL', 'golden-adjudicator',
                     'golden-adjudicator', 'Golden Adjudicator',
                     '{noop}golden-three', 'ACTIVE', TRUE),
                    ('75700000-0000-4000-8000-000000000014',
                     'HUMAN', 'LOCAL', 'golden-qa-lead',
                     'golden-qa-lead', 'Golden QA Lead',
                     '{noop}golden-four', 'ACTIVE', TRUE),
                    ('75700000-0000-4000-8000-000000000015',
                     'HUMAN', 'LOCAL', 'golden-curator',
                     'golden-curator', 'Golden Curator',
                     '{noop}golden-curator', 'ACTIVE', TRUE)
                """);
            statement.executeUpdate("""
                INSERT INTO iam_users (
                    id, account_type, identity_source, username,
                    normalized_username, display_name, password_hash,
                    status, interactive_login_allowed
                ) VALUES
                    ('75700000-0000-4000-8000-000000000021',
                     'HUMAN', 'LOCAL', 'golden-multi-role',
                     'golden-multi-role', 'Golden Multi Role',
                     '{noop}golden-multi', 'ACTIVE', TRUE),
                    ('75700000-0000-4000-8000-000000000022',
                     'HUMAN', 'LOCAL', 'golden-no-role-one',
                     'golden-no-role-one', 'Golden No Role One',
                     '{noop}golden-none-one', 'ACTIVE', TRUE),
                    ('75700000-0000-4000-8000-000000000023',
                     'HUMAN', 'LOCAL', 'golden-no-role-two',
                     'golden-no-role-two', 'Golden No Role Two',
                     '{noop}golden-none-two', 'ACTIVE', TRUE),
                    ('75700000-0000-4000-8000-000000000024',
                     'HUMAN', 'LOCAL', 'golden-no-role-three',
                     'golden-no-role-three', 'Golden No Role Three',
                     '{noop}golden-none-three', 'ACTIVE', TRUE),
                    ('75700000-0000-4000-8000-000000000025',
                     'HUMAN', 'LOCAL', 'golden-no-role-main',
                     'golden-no-role-main', 'Golden No Role Main',
                     '{noop}golden-none-main', 'ACTIVE', TRUE)
                """);
            statement.executeUpdate("""
                INSERT INTO iam_user_roles (user_id, role_id, reason)
                SELECT actor.id, role.id, 'V757 clean repository fixture'
                  FROM iam_users actor
            CROSS JOIN iam_roles role
                 WHERE actor.id IN (
                     '75700000-0000-4000-8000-000000000011',
                     '75700000-0000-4000-8000-000000000012',
                     '75700000-0000-4000-8000-000000000013',
                     '75700000-0000-4000-8000-000000000014'
                 )
                   AND role.code = 'ADMIN'
                """);
            statement.executeUpdate("""
                INSERT INTO iam_user_roles (user_id, role_id, reason)
                SELECT actor.id, role.id, 'V758 powerless USER fixture'
                  FROM iam_users actor
            CROSS JOIN iam_roles role
                 WHERE actor.id IN (
                     '75700000-0000-4000-8000-000000000021',
                     '75700000-0000-4000-8000-000000000022',
                     '75700000-0000-4000-8000-000000000023',
                     '75700000-0000-4000-8000-000000000024',
                     '75700000-0000-4000-8000-000000000025',
                     '75700000-0000-4000-8000-000000000015'
                 )
                   AND role.code = 'USER'
                """);
            statement.executeUpdate("""
                INSERT INTO test_case_projects (id, name, status, created_by)
                VALUES (
                    '75700000-0000-4000-8000-000000000001',
                    'All LLM Golden program', 'ACTIVE', 'golden-test'
                )
                """);
            statement.executeUpdate("""
                INSERT INTO test_case_projects (id, name, status, created_by)
                VALUES (
                    '75700000-0000-4000-8000-000000000002',
                    'Golden role matching negative', 'ACTIVE', 'golden-test'
                )
                """);
            statement.executeUpdate("""
                INSERT INTO test_case_projects (id, name, status, created_by)
                VALUES (
                    '75700000-0000-4000-8000-000000000006',
                    'Golden draft without humans', 'ACTIVE', 'golden-test'
                )
                """);
            statement.executeUpdate("""
                INSERT INTO test_case_projects (id, name, status, created_by)
                VALUES (
                    '75700000-0000-4000-8000-000000000009',
                    'Golden active draft guard', 'ACTIVE', 'golden-test'
                )
                """);
            statement.executeUpdate("""
                INSERT INTO project_memberships (
                    project_id, user_id, granted_by, grant_reason
                )
                SELECT '75700000-0000-4000-8000-000000000001', actor.id,
                       '75700000-0000-4000-8000-000000000011',
                       'V757 clean repository fixture'
                  FROM iam_users actor
                 WHERE actor.id IN (
                     '75700000-0000-4000-8000-000000000011',
                     '75700000-0000-4000-8000-000000000012',
                     '75700000-0000-4000-8000-000000000013',
                     '75700000-0000-4000-8000-000000000014',
                     '75700000-0000-4000-8000-000000000015'
                 )
                """);
            statement.executeUpdate("""
                INSERT INTO project_memberships (
                    project_id, user_id, granted_by, grant_reason
                )
                SELECT '75700000-0000-4000-8000-000000000002', actor.id,
                       '75700000-0000-4000-8000-000000000021',
                       'V758 distinct-role negative fixture'
                  FROM iam_users actor
                 WHERE actor.id IN (
                     '75700000-0000-4000-8000-000000000021',
                     '75700000-0000-4000-8000-000000000022',
                     '75700000-0000-4000-8000-000000000023',
                     '75700000-0000-4000-8000-000000000024'
                 )
                """);
            statement.executeUpdate("""
                INSERT INTO project_memberships (
                    project_id, user_id, granted_by, grant_reason
                ) VALUES (
                    '75700000-0000-4000-8000-000000000001',
                    '75700000-0000-4000-8000-000000000025',
                    '75700000-0000-4000-8000-000000000011',
                    'V758 permission negative fixture'
                )
                """);
            statement.executeUpdate("""
                INSERT INTO iam_user_permissions (
                    user_id, permission_id, assigned_by, reason
                )
                SELECT '75700000-0000-4000-8000-000000000015',
                       permission.id,
                       '75700000-0000-4000-8000-000000000015',
                       'V761 independent Golden curator fixture'
                  FROM iam_permissions permission
                 WHERE permission.code = 'PUSH_QUALITY_GOLDEN_CURATE'
                """);
            statement.executeUpdate("""
                INSERT INTO iam_user_permissions (
                    user_id, permission_id, assigned_by, reason
                )
                SELECT '75700000-0000-4000-8000-000000000021',
                       permission.id,
                       '75700000-0000-4000-8000-000000000021',
                       'V758 one multi-role user fixture'
                  FROM iam_permissions permission
                 WHERE permission.code IN (
                     'PUSH_QUALITY_ANNOTATE',
                     'PUSH_QUALITY_ADJUDICATE',
                     'PUSH_QUALITY_EVALUATOR_APPROVE',
                     'PUSH_QUALITY_GOLDEN_CURATE'
                 )
                """);
            statement.executeUpdate("""
                INSERT INTO push_evaluation_profiles (
                    id, project_id, name, version, status,
                    profile_schema_version, platform_profile, brand_policy,
                    rules_json, thresholds_json, model_capability_profile,
                    config_fingerprint, created_by
                ) VALUES (
                    '75700000-0000-4000-8000-000000000003',
                    '75700000-0000-4000-8000-000000000001',
                    'All LLM Golden profile', 1, 'PUBLISHED',
                    'push-evaluation-profile-v1', '{}', '{}', '{}', '{}', '{}',
                    repeat('a', 64), 'golden-test'
                )
                """);
            statement.executeUpdate("""
                INSERT INTO push_evaluation_profiles (
                    id, project_id, name, version, status,
                    profile_schema_version, platform_profile, brand_policy,
                    rules_json, thresholds_json, model_capability_profile,
                    config_fingerprint, created_by
                ) VALUES (
                    '75700000-0000-4000-8000-000000000007',
                    '75700000-0000-4000-8000-000000000006',
                    'Golden no-human draft profile', 1, 'PUBLISHED',
                    'push-evaluation-profile-v1', '{}', '{}', '{}', '{}', '{}',
                    repeat('c', 64), 'golden-test'
                )
                """);
            statement.executeUpdate("""
                INSERT INTO push_evaluation_profiles (
                    id, project_id, name, version, status,
                    profile_schema_version, platform_profile, brand_policy,
                    rules_json, thresholds_json, model_capability_profile,
                    config_fingerprint, created_by
                ) VALUES (
                    '75700000-0000-4000-8000-000000000010',
                    '75700000-0000-4000-8000-000000000009',
                    'Golden active draft guard profile', 1, 'PUBLISHED',
                    'push-evaluation-profile-v1', '{}', '{}', '{}', '{}', '{}',
                    repeat('e', 64), 'golden-test'
                )
                """);
            statement.executeUpdate("""
                WITH binding_snapshot AS MATERIALIZED (
                    SELECT jsonb_agg(
                               jsonb_build_object(
                                   'evaluatorCode', definition.evaluator_code,
                                   'evaluatorVersionId', version.id,
                                   'evaluatorVersion', version.version_number,
                                   'definitionDigest', version.content_digest,
                                   'executionConfiguration',
                                       version.runtime_configuration_json
                               ) ORDER BY definition.evaluator_code
                           ) AS bindings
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
                )
                SELECT '75700000-0000-4000-8000-000000000004',
                       '75700000-0000-4000-8000-000000000001',
                       '75700000-0000-4000-8000-000000000003', 1,
                       'push-evaluator-profile-v1-publication-v1', bindings,
                       repeat('b', 64), 'golden-test', now()
                  FROM binding_snapshot
                """);
            statement.executeUpdate("""
                WITH binding_snapshot AS MATERIALIZED (
                    SELECT jsonb_agg(
                               jsonb_build_object(
                                   'evaluatorCode', definition.evaluator_code,
                                   'evaluatorVersionId', version.id,
                                   'evaluatorVersion', version.version_number,
                                   'definitionDigest', version.content_digest,
                                   'executionConfiguration',
                                       version.runtime_configuration_json
                               ) ORDER BY definition.evaluator_code
                           ) AS bindings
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
                )
                SELECT '75700000-0000-4000-8000-000000000008',
                       '75700000-0000-4000-8000-000000000006',
                       '75700000-0000-4000-8000-000000000007', 1,
                       'push-evaluator-profile-v1-publication-v1', bindings,
                       repeat('d', 64), 'golden-test', now()
                  FROM binding_snapshot
                """);
            statement.executeUpdate("""
                WITH binding_snapshot AS MATERIALIZED (
                    SELECT jsonb_agg(
                               jsonb_build_object(
                                   'evaluatorCode', definition.evaluator_code,
                                   'evaluatorVersionId', version.id,
                                   'evaluatorVersion', version.version_number,
                                   'definitionDigest', version.content_digest,
                                   'executionConfiguration',
                                       version.runtime_configuration_json
                               ) ORDER BY definition.evaluator_code
                           ) AS bindings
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
                )
                SELECT '75700000-0000-4000-8000-000000000020',
                       '75700000-0000-4000-8000-000000000009',
                       '75700000-0000-4000-8000-000000000010', 1,
                       'push-evaluator-profile-v1-publication-v1', bindings,
                       repeat('f', 64), 'golden-test', now()
                  FROM binding_snapshot
                """);
            statement.executeUpdate("""
                INSERT INTO push_evaluator_quality_policy_versions (
                    id, project_id, evaluator_code, version_number,
                    status, task_type, risk_mode, primary_metric,
                    policy_json, content_hash, author_id,
                    created_at, published_at
                )
                SELECT md5('v758-policy:' || definition.evaluator_code)::UUID,
                       '75700000-0000-4000-8000-000000000001',
                       definition.evaluator_code, 1, 'PUBLISHED',
                       'BINARY', 'BALANCED', 'F1', '{}'::JSONB,
                       encode(digest(convert_to(
                           'v758-policy:' || definition.evaluator_code,
                           'UTF8'
                       ), 'sha256'), 'hex'),
                       'golden-test', now(), now()
                  FROM push_evaluator_template_definitions definition
                  JOIN push_evaluator_template_versions current_version
                    ON current_version.id = definition.current_version_id
                   AND current_version.evaluator_code = definition.evaluator_code
                 WHERE definition.lifecycle_state = 'ACTIVE'
                   AND current_version.runtime_configuration_json
                       ->> 'mechanism' = 'LLM'
                """);
            statement.executeUpdate("""
                INSERT INTO push_evaluator_quality_policy_versions (
                    id, project_id, evaluator_code, version_number,
                    status, task_type, risk_mode, primary_metric,
                    policy_json, content_hash, author_id,
                    created_at, published_at
                )
                SELECT md5(
                           'v769-no-human-policy:'
                           || definition.evaluator_code
                       )::UUID,
                       '75700000-0000-4000-8000-000000000006',
                       definition.evaluator_code, 1, 'PUBLISHED',
                       'BINARY', 'BALANCED', 'F1', '{}'::JSONB,
                       encode(digest(convert_to(
                           'v769-no-human-policy:'
                           || definition.evaluator_code,
                           'UTF8'
                       ), 'sha256'), 'hex'),
                       'golden-test', now(), now()
                  FROM push_evaluator_template_definitions definition
                  JOIN push_evaluator_template_versions current_version
                    ON current_version.id = definition.current_version_id
                   AND current_version.evaluator_code =
                       definition.evaluator_code
                 WHERE definition.lifecycle_state = 'ACTIVE'
                   AND current_version.runtime_configuration_json
                       ->> 'mechanism' = 'LLM'
                """);
            statement.executeUpdate("""
                INSERT INTO push_evaluator_quality_policy_versions (
                    id, project_id, evaluator_code, version_number,
                    status, task_type, risk_mode, primary_metric,
                    policy_json, content_hash, author_id,
                    created_at, published_at
                )
                SELECT md5(
                           'v769-draft-guard-policy:'
                           || definition.evaluator_code
                       )::UUID,
                       '75700000-0000-4000-8000-000000000009',
                       definition.evaluator_code, 1, 'PUBLISHED',
                       'BINARY', 'BALANCED', 'F1', '{}'::JSONB,
                       encode(digest(convert_to(
                           'v769-draft-guard-policy:'
                           || definition.evaluator_code,
                           'UTF8'
                       ), 'sha256'), 'hex'),
                       'golden-test', now(), now()
                  FROM push_evaluator_template_definitions definition
                  JOIN push_evaluator_template_versions current_version
                    ON current_version.id = definition.current_version_id
                   AND current_version.evaluator_code =
                       definition.evaluator_code
                 WHERE definition.lifecycle_state = 'ACTIVE'
                    AND current_version.runtime_configuration_json
                        ->> 'mechanism' = 'LLM'
                """);
            seedPipelineProjectFixture(
                statement,
                PIPELINE_RECOVERY_PROJECT,
                PIPELINE_RECOVERY_PROFILE,
                PIPELINE_RECOVERY_PUBLICATION,
                "golden-pipeline-recovery",
                "Golden pipeline recovery isolation"
            );
            seedPipelineProjectFixture(
                statement,
                PIPELINE_CONCURRENCY_PROJECT,
                PIPELINE_CONCURRENCY_PROFILE,
                PIPELINE_CONCURRENCY_PUBLICATION,
                "golden-pipeline-concurrency",
                "Golden pipeline concurrency isolation"
            );
            connection.commit();
            connection.setAutoCommit(true);
        }
    }

    private static void seedPipelineProjectFixture(
        Statement statement,
        UUID projectId,
        UUID profileId,
        UUID publicationId,
        String fixtureKey,
        String projectName
    ) throws SQLException {
        statement.executeUpdate("""
            INSERT INTO test_case_projects (id, name, status, created_by)
            VALUES ('%s', '%s', 'ACTIVE', '%s')
            """.formatted(projectId, projectName, fixtureKey));
        statement.executeUpdate("""
            INSERT INTO project_memberships (
                project_id, user_id, granted_by, grant_reason
            )
            SELECT '%s', actor.id, '%s', '%s'
              FROM iam_users actor
             WHERE actor.id IN (
                 '%s', '%s', '%s', '%s', '%s'
             )
            """.formatted(
                projectId, REVIEWER_A, fixtureKey,
                REVIEWER_A, REVIEWER_B, ADJUDICATOR, QA_LEAD, CURATOR
            ));
        statement.executeUpdate("""
            INSERT INTO push_evaluation_profiles (
                id, project_id, name, version, status,
                profile_schema_version, platform_profile, brand_policy,
                rules_json, thresholds_json, model_capability_profile,
                config_fingerprint, created_by
            ) VALUES (
                '%s', '%s', '%s', 1, 'PUBLISHED',
                'push-evaluation-profile-v1', '{}', '{}', '{}', '{}', '{}',
                encode(digest(convert_to('%s:profile', 'UTF8'), 'sha256'),
                       'hex'),
                '%s'
            )
            """.formatted(
                profileId, projectId, projectName, fixtureKey, fixtureKey
            ));
        statement.executeUpdate("""
            WITH binding_snapshot AS MATERIALIZED (
                SELECT jsonb_agg(
                           jsonb_build_object(
                               'evaluatorCode', definition.evaluator_code,
                               'evaluatorVersionId', version.id,
                               'evaluatorVersion', version.version_number,
                               'definitionDigest', version.content_digest,
                               'executionConfiguration',
                                   version.runtime_configuration_json
                           ) ORDER BY definition.evaluator_code
                       ) AS bindings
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
            )
            SELECT '%s', '%s', '%s', 1,
                   'push-evaluator-profile-v1-publication-v1', bindings,
                   encode(digest(convert_to('%s:publication', 'UTF8'),
                                 'sha256'), 'hex'),
                   '%s', now()
              FROM binding_snapshot
            """.formatted(
                publicationId, projectId, profileId, fixtureKey, fixtureKey
            ));
        statement.executeUpdate("""
            INSERT INTO push_evaluator_quality_policy_versions (
                id, project_id, evaluator_code, version_number,
                status, task_type, risk_mode, primary_metric,
                policy_json, content_hash, author_id,
                created_at, published_at
            )
            SELECT md5('%s:policy:' || definition.evaluator_code)::UUID,
                   '%s', definition.evaluator_code, 1, 'PUBLISHED',
                   'BINARY', 'BALANCED', 'F1', '{}'::JSONB,
                   encode(digest(convert_to(
                       '%s:policy:' || definition.evaluator_code,
                       'UTF8'
                   ), 'sha256'), 'hex'),
                   '%s', now(), now()
              FROM push_evaluator_template_definitions definition
              JOIN push_evaluator_template_versions current_version
                ON current_version.id = definition.current_version_id
               AND current_version.evaluator_code =
                   definition.evaluator_code
             WHERE definition.lifecycle_state = 'ACTIVE'
               AND current_version.runtime_configuration_json
                   ->> 'mechanism' = 'LLM'
            """.formatted(
                fixtureKey, projectId, fixtureKey, fixtureKey
            ));
    }

    private static String catalogDigest(
        List<PushGoldenProgramPort.EvaluatorCandidate> evaluators
    ) {
        String canonical = evaluators.stream()
            .sorted(Comparator.comparing(
                PushGoldenProgramPort.EvaluatorCandidate::evaluatorCode
            ))
            .map(value -> value.evaluatorCode() + ":"
                + catalogValue(value.productionVersionId()) + ":"
                + catalogValue(value.productionVersionNumber()) + ":"
                + catalogValue(value.contentDigest()) + ":"
                + catalogValue(value.promptDigest()))
            .collect(Collectors.joining("|"));
        return PushEvaluatorQualityPolicyService.sha256Text(canonical);
    }

    private static PushGoldenProgramPort.CreateDraft command(
        UUID programId,
        UUID eventId,
        String idempotencyKeyHash,
        String requestFingerprint,
        PushGoldenProgramPort.ProfilePublication profile,
        List<PushGoldenProgramPort.EvaluatorCandidate> evaluators,
        boolean corruptLastPlan
    ) {
        return command(
            PROJECT, programId, eventId, idempotencyKeyHash,
            requestFingerprint, profile, evaluators, corruptLastPlan
        );
    }

    private static PushGoldenProgramPort.CreateDraft command(
        UUID projectId,
        UUID programId,
        UUID eventId,
        String idempotencyKeyHash,
        String requestFingerprint,
        PushGoldenProgramPort.ProfilePublication profile,
        List<PushGoldenProgramPort.EvaluatorCandidate> evaluators,
        boolean corruptLastPlan
    ) {
        List<PushGoldenProgramPort.DraftEvaluatorPlan> plans =
            new ArrayList<>();
        List<PushGoldenProgramPort.EvaluatorCandidate> sorted = evaluators
            .stream().sorted(Comparator.comparing(
                PushGoldenProgramPort.EvaluatorCandidate::evaluatorCode
            )).toList();
        for (int index = 0; index < sorted.size(); index++) {
            PushGoldenProgramPort.EvaluatorCandidate evaluator =
                sorted.get(index);
            UUID versionId = corruptLastPlan && index == sorted.size() - 1
                ? UUID.randomUUID() : evaluator.productionVersionId();
            plans.add(new PushGoldenProgramPort.DraftEvaluatorPlan(
                UUID.randomUUID(), evaluator.evaluatorCode(), versionId,
                evaluator.productionVersionNumber(), evaluator.contentDigest(),
                evaluator.promptDigest(), evaluator.profileBinding(),
                "BALANCED", evaluator.publishedPolicyVersionId(),
                120, 120, 600
            ));
        }
        return new PushGoldenProgramPort.CreateDraft(
            programId, eventId, projectId, profile,
            catalogDigest(evaluators), requestFingerprint,
            idempotencyKeyHash, CURATOR.toString(), UUID.randomUUID(),
            Instant.parse("2026-08-31T19:10:00Z"),
            60, 60, 60, 20, 0.80, 0.05, "PER_EVALUATOR_V1", plans
        );
    }

    private static int count(String sql) throws Exception {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getInt(1);
        }
    }

    private static com.svedentsov.qa.pushquality.evaluatorquality.application
        .PushGoldenDatasetPort.ParticipantAssignment datasetParticipant(
            UUID goldenDatasetId,
            UUID userId,
            String role
        ) throws Exception {
        return new com.svedentsov.qa.pushquality.evaluatorquality.application
            .PushGoldenDatasetPort.ParticipantAssignment(
                UUID.nameUUIDFromBytes((goldenDatasetId + ":" + role)
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                membershipId(userId),
                userId,
                role,
                "Independent role for exact evaluator dataset.",
                "HUMAN",
                null
            );
    }

    private static PushGoldenDatasetPort.ParticipantAssignment
    unbackedParticipant(UUID userId, String role) {
        return new PushGoldenDatasetPort.ParticipantAssignment(
            UUID.randomUUID(),
            null,
            userId,
            role,
            "Must be backed by an active project membership.",
            "HUMAN",
            null
        );
    }

    private static PushGoldenDatasetPort.FrozenRegistry
    freezeIndependentDataset(
        PushGoldenDatasetPort.DatasetSummary dataset,
        UUID programId,
        Instant occurredAt
    ) throws Exception {
        var registrySnapshot = objectMapper.createObjectNode()
            .put("schemaVersion", "push-quality-golden-dataset-registry-v1")
            .put("projectId", PROJECT.toString())
            .put("programId", programId.toString())
            .put("goldenDatasetId", dataset.id().toString())
            .put("evaluatorCode", dataset.evaluatorCode());
        List<PushGoldenDatasetPort.ParticipantAssignment> roster = List.of(
            datasetParticipant(dataset.id(), REVIEWER_A, "REVIEWER_A"),
            datasetParticipant(dataset.id(), REVIEWER_B, "REVIEWER_B"),
            datasetParticipant(dataset.id(), ADJUDICATOR, "ADJUDICATOR"),
            datasetParticipant(dataset.id(), QA_LEAD, "QA_LEAD"),
            new PushGoldenDatasetPort.ParticipantAssignment(
                UUID.nameUUIDFromBytes((dataset.id() + ":CURATOR")
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                null,
                CURATOR,
                "CURATOR",
                "Independent curator for exact evaluator dataset.",
                "HUMAN",
                null
            )
        );
        var command = new PushGoldenDatasetPort.FreezeRegistry(
            UUID.nameUUIDFromBytes((dataset.id() + ":freeze-event")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8)),
            PROJECT,
            dataset.id(),
            1,
            roster,
            registrySnapshot,
            goldenHash(dataset.id(), "freeze-request"),
            goldenHash(dataset.id(), "freeze-key"),
            CURATOR.toString(),
            CURATOR,
            UUID.randomUUID(),
            occurredAt,
            null
        );
        PushGoldenDatasetPort.FrozenRegistry result = datasetRepository
            .freezeRegistry(command).block(Duration.ofSeconds(20));
        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo("REGISTRY_FROZEN");
        return result;
    }

    private static PushGoldenDatasetPort.ImportCorpus collisionImport(
        PushGoldenDatasetPort.DatasetSummary dataset,
        String collisionKind,
        String collisionHash,
        int sequence
    ) {
        UUID importId = UUID.nameUUIDFromBytes(
            (dataset.id() + ":collision-import")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8)
        );
        Instant sourceCreatedAt = Instant.parse("2026-09-06T01:10:00Z")
            .plusSeconds(sequence);
        List<PushGoldenDatasetPort.ImportSourceItem> items =
            new ArrayList<>();
        for (int ordinal = 1; ordinal <= 120; ordinal++) {
            UUID sourceId = UUID.nameUUIDFromBytes(
                (dataset.id() + ":collision-source:" + ordinal)
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8)
            );
            String exact = goldenHash(dataset.id(), "exact-" + ordinal);
            String normalized = goldenHash(
                dataset.id(), "normalized-" + ordinal
            );
            String semantic = goldenHash(
                dataset.id(), "semantic-" + ordinal
            );
            String template = goldenHash(
                dataset.id(), "template-" + ordinal
            );
            if (ordinal == 1) {
                switch (collisionKind) {
                    case "EXACT" -> exact = collisionHash;
                    case "NORMALIZED" -> normalized = collisionHash;
                    case "SEMANTIC" -> semantic = collisionHash;
                    case "TEMPLATE" -> template = collisionHash;
                    default -> throw new IllegalStateException(collisionKind);
                }
            }
            items.add(new PushGoldenDatasetPort.ImportSourceItem(
                sourceId, ordinal, "collision-" + ordinal,
                sourceCreatedAt,
                "pushquality://projects/" + PROJECT
                    + "/golden-datasets/" + dataset.id() + "/source/"
                    + sourceId,
                exact, normalized, semantic, template,
                objectMapper.valueToTree(List.of("BASE")), false
            ));
        }
        var manifest = objectMapper.createObjectNode()
            .put("schemaVersion",
                "push-quality-golden-dataset-import-manifest-v1")
            .put("goldenDatasetId", dataset.id().toString())
            .put("evaluatorCode", dataset.evaluatorCode())
            .put("collisionKind", collisionKind)
            .put("rowCount", 120);
        return new PushGoldenDatasetPort.ImportCorpus(
            importId,
            UUID.nameUUIDFromBytes((dataset.id() + ":collision-event")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8)),
            dataset.id(), PROJECT, dataset.evaluatorCode(), 2,
            "collision.csv", goldenHash(dataset.id(), "artifact"), 4096,
            "pushquality://projects/" + PROJECT + "/golden-datasets/"
                + dataset.id() + "/imports/" + importId,
            sourceCreatedAt, manifest,
            goldenHash(dataset.id(), "import-request"),
            goldenHash(dataset.id(), "import-key"), CURATOR.toString(),
            CURATOR, UUID.randomUUID(),
            Instant.parse("2026-09-06T02:10:00Z").plusSeconds(sequence),
            items, List.of()
        );
    }

    private static UUID membershipId(UUID userId) throws Exception {
        try (Connection connection = POSTGRES.createConnection("");
             java.sql.PreparedStatement statement = connection.prepareStatement("""
                 SELECT id FROM project_memberships
                  WHERE project_id = ? AND user_id = ? AND revoked_at IS NULL
                 """)) {
            statement.setObject(1, PROJECT);
            statement.setObject(2, userId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getObject(1, UUID.class);
            }
        }
    }

    private static String participantInsert(
        String participantId,
        UUID programId,
        UUID membershipId,
        UUID participantIdValue,
        String role,
        UUID assignedBy
    ) {
        return """
            INSERT INTO push_quality_golden_program_participants (
                id, program_id, project_id, membership_id,
                participant_user_id, participant_role, assigned_by,
                assignment_reason, assigned_at
            ) VALUES (
                '%s', '%s', '75700000-0000-4000-8000-000000000001',
                '%s', '%s', '%s', '%s', 'V758 freeze proof', now()
            )
            """.formatted(
                participantId, programId, membershipId,
                participantIdValue, role, assignedBy
            );
    }

    private static String catalogValue(Object value) {
        return value == null ? "MISSING" : value.toString();
    }

    private static CatalogSnapshot readCatalogSnapshot() throws Exception {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                 SELECT (
                            SELECT jsonb_array_length(
                                       publication.evaluator_bindings_json
                                   )
                              FROM push_evaluator_profile_publications publication
                             WHERE publication.id =
                                   '75700000-0000-4000-8000-000000000004'
                        )::INTEGER AS binding_count,
                        count(*)::INTEGER AS llm_count,
                        encode(digest(convert_to(string_agg(
                            definition.evaluator_code || ':'
                            || COALESCE(production.id::TEXT, 'MISSING') || ':'
                            || COALESCE(
                                   production.version_number::TEXT, 'MISSING'
                               ) || ':'
                            || COALESCE(
                                   production.content_digest, 'MISSING'
                               ) || ':'
                            || COALESCE(
                                   production.prompt_digest, 'MISSING'
                               ),
                            '|' ORDER BY definition.evaluator_code
                        ), 'UTF8'), 'sha256'), 'hex') AS catalog_digest
                   FROM push_evaluator_template_definitions definition
                   JOIN push_evaluator_template_versions current_version
                     ON current_version.id = definition.current_version_id
                    AND current_version.evaluator_code =
                        definition.evaluator_code
              LEFT JOIN push_evaluator_template_versions production
                     ON production.id = definition.production_version_id
                    AND production.evaluator_code = definition.evaluator_code
                  WHERE definition.lifecycle_state = 'ACTIVE'
                    AND current_version.runtime_configuration_json
                        ->> 'mechanism' = 'LLM'
                 """)) {
            assertThat(result.next()).isTrue();
            return new CatalogSnapshot(
                result.getInt("binding_count"),
                result.getInt("llm_count"),
                result.getString("catalog_digest")
            );
        }
    }

    private record CatalogSnapshot(
        int totalBindingCount,
        int llmEvaluatorCount,
        String llmCatalogDigest
    ) {
    }
}
