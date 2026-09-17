package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort;
import com.svedentsov.qa.pushquality.application
        .PushQualityAuditReceiptBoundary;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .RowEvaluationStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .CancelCommand;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.Resource;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts
        .GlobalEvaluatorContent;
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

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Tag("push-quality-postgres")
class PushQualityMigrationPostgresTest {

    @Test
    void removesTheDiscontinuedProfileReleasePolicyAndRemapsTheDraftFingerprint()
            throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(text(statement, """
                    SELECT form_json #>>
                        '{evaluatorBindings,0,releasePolicyVersionId}'
                      FROM push_evaluation_profile_drafts
                     WHERE id = '%s'
                    """.formatted(RELEASE_POLICY_DRAFT_ID))).isNull();
            assertThat(text(statement, """
                    SELECT config_fingerprint
                      FROM push_evaluation_profile_drafts
                     WHERE id = '%s'
                    """.formatted(RELEASE_POLICY_DRAFT_ID)))
                .isNotEqualTo("f".repeat(64))
                .matches("[0-9a-f]{64}");
        }
    }

    @Test void draftRepositoryPreservesEvaluatorSelectionInMigratedDatabase() {
        var factory=ConnectionFactories.get("r2dbc:postgresql://"+postgres.getUsername()+":"+postgres.getPassword()+"@"
            +postgres.getHost()+":"+postgres.getMappedPort(5432)+"/"+postgres.getDatabaseName());
        var repository=new PostgresPushProfileDraftRepository(DatabaseClient.create(factory),
            new ObjectMapper().findAndRegisterModules(),new R2dbcTransactionManager(factory));
        var source=com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.recommendedPreset();
        var form=new com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ConfigurableProfileForm(
            source.schemaVersion(),"Evaluator selection persistence","Exact selection",source.preset(),
            List.of(new com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.EvaluatorSelection(
                "CHECK_SELECTION",UUID.randomUUID(),java.util.Map.of(),java.util.Map.of(),true)));
        var id=UUID.randomUUID();
        var project=UUID.fromString(PROJECT_ID);
        var created=repository.createDraft(new com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.CreateDraftCommand(
            id,project,UUID.randomUUID(),"release-policy-"+id,form,"e".repeat(64),"migration-test",Instant.now()))
            .block(Duration.ofSeconds(15));
        assertThat(created).isNotNull();
        var restored=repository.findDraft(project,id).block(Duration.ofSeconds(15));
        assertThat(restored.form()).isEqualTo(form);
        assertThat(repository.findDraft(UUID.randomUUID(),id).block(Duration.ofSeconds(15))).isNull();
    }

    private static final String PROJECT_ID = "10000000-0000-0000-0000-000000000001";
    private static final String PROFILE_ID = "20000000-0000-0000-0000-000000000001";
    private static final String RUN_ID = "30000000-0000-0000-0000-000000000001";
    private static final String LEGACY_READY_RUN_ID =
            "30000000-0000-0000-0000-000000000002";
    private static final String LEGACY_MAPPING_RUN_ID =
            "30000000-0000-0000-0000-000000000003";
    private static final String LEGACY_ORIGIN_ID =
            "40000000-0000-0000-0000-000000000001";
    private static final String LEGACY_CONTENT_ID =
            "50000000-0000-0000-0000-000000000001";
    private static final String LEGACY_ROW_ID =
            "60000000-0000-0000-0000-000000000001";
    private static final String LEGACY_ROW_EVALUATION_ID =
            "70000000-0000-0000-0000-000000000001";
    private static final String RETAINED_EVALUATOR_CODE =
            "TOV_MIGRATION_RETAINED";
    private static final String RETAINED_PROMPT_VERSION_ID =
            "80000000-0000-0000-0000-000000000001";
    private static final String RETAINED_PROMPT_ARTIFACT_ID =
            "80000000-0000-0000-0000-000000000002";
    private static final String EXTERNAL_METAPHOR_BASE_VERSION_ID =
            "63800000-0000-4000-8000-000000000001";
    private static final String EXTERNAL_PART_COHERENCE_BASE_VERSION_ID =
            "53b42080-e04f-471c-af09-e549cbab6e75";
    private static final String EXTERNAL_AUDIENCE_BASE_VERSION_ID =
            "e0bb5681-32ee-4d15-b35f-1265739b8b4e";
    private static final String EXTERNAL_EMOJI_REPLACEMENT_BASE_VERSION_ID =
            "03e7d7db-f94c-44d3-8d87-b6082e1a17d5";
    private static final String EXTERNAL_DARKSTORE_BASE_VERSION_ID =
            "66600000-0000-4000-8000-000000000001";
    private static final String EXTERNAL_POSITIONING_BASE_VERSION_ID =
            "66600000-0000-4000-8000-000000000002";
    private static final String EXTERNAL_SITUATIONAL_FACT_BASE_VERSION_ID =
            "66600000-0000-4000-8000-000000000003";
    private static final String EXTERNAL_USER_BENEFIT_COMPACT_VERSION_ID =
            "65600000-0000-4000-8000-000000000001";
    private static final String LINEAGE_PROFILE_ID =
            "73400000-0000-4000-8000-000000000001";
    private static final String LINEAGE_PROFILE_FAMILY_ID =
            "73400000-0000-4000-8000-000000000007";
    private static final String LINEAGE_PUBLICATION_ID =
            "73400000-0000-4000-8000-000000000002";
    private static final String LINEAGE_DATASET_ID =
            "73400000-0000-4000-8000-000000000003";
    private static final String LINEAGE_ITEM_ID =
            "73400000-0000-4000-8000-000000000004";
    private static final String LINEAGE_REVISION_ID =
            "73400000-0000-4000-8000-000000000005";
    private static final String LINEAGE_RUN_ID =
            "73400000-0000-4000-8000-000000000006";
    private static final String RELEASE_POLICY_FAMILY_ID =
            "88600000-0000-4000-8000-000000000001";
    private static final String RELEASE_POLICY_DRAFT_ID =
            "88600000-0000-4000-8000-000000000002";
    private static final AtomicInteger ROW_NUMBER = new AtomicInteger(1_000);

    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(
            org.testcontainers.utility.DockerImageName.parse(
                "pgvector/pgvector:pg16@sha256:1d533553fefe4f12e5d80c7b80622ba0c382abb5758856f52983d8789179f0fb"
            ).asCompatibleSubstituteFor("postgres"))
            .withDatabaseName("qa_agent_platform_pushquality")
            .withUsername("qa")
            .withPassword("qa");

    @Test
    void standaloneDiagnosticAdaptersUseTheFullyMigratedOperationalSchema(@org.junit.jupiter.api.io.TempDir java.nio.file.Path artifactRoot) throws Exception {
        ConnectionFactory factory=ConnectionFactories.get("r2dbc:postgresql://"+postgres.getUsername()+":"+postgres.getPassword()+"@"
            +postgres.getHost()+":"+postgres.getMappedPort(5432)+"/"+postgres.getDatabaseName());
        try (Connection connection=postgres.createConnection("");Statement statement=connection.createStatement()) {
            PushEvaluatorOperationalFullSchemaFixture.verify(statement,factory,artifactRoot);
        }
    }

    @Test
    void datasetDraftIsClassifiedBeforeQueueAndFailedPreparationCannotResumeIt() throws Exception {
        UUID datasetRun=UUID.randomUUID(), draft=UUID.randomUUID(), otherDraft=UUID.randomUUID(), project=UUID.fromString(PROJECT_ID);
        try(Connection connection=postgres.createConnection(""); Statement statement=connection.createStatement()) {
            // Current full-schema metadata fixture; no model, live project or oracle read.
            statement.executeUpdate("""
                INSERT INTO push_quality_dataset_test_runs(id,project_id,dataset_id,dataset_revision_id,profile_publication_id,
                    profile_id,profile_version,execution_plan_digest,run_plan,purpose,status,revision,attempt,item_count,
                    request_fingerprint,idempotency_key_hash,created_by,created_at,updated_at)
                VALUES('%s','%s','%s','%s','%s','%s',1,repeat('b',64),'{}','REGRESSION','PREPARING',1,1,1,
                    repeat('c',64),repeat('e',64),'v786-scope-fixture',now(),now());
                INSERT INTO push_evaluation_runs(id,project_id,owner_id,preflight_status,status,run_type,created_at,uploaded_at)
                VALUES('%s','%s','scope-fixture','READY','UPLOADED','INITIAL',now(),now()),
                    ('%s','%s','scope-fixture','READY','UPLOADED','INITIAL',now(),now());
                """.formatted(datasetRun,project,LINEAGE_DATASET_ID,LINEAGE_REVISION_ID,LINEAGE_PUBLICATION_ID,LINEAGE_PROFILE_ID,
                    draft,project,otherDraft,project));
            ConnectionFactory factory=ConnectionFactories.get("r2dbc:postgresql://"+postgres.getUsername()+":"+postgres.getPassword()+"@"
                +postgres.getHost()+":"+postgres.getMappedPort(5432)+"/"+postgres.getDatabaseName());
            var database=DatabaseClient.create(factory);
            var tests=new com.svedentsov.qa.pushquality.dataset.infrastructure.PostgresPushDatasetTestRunRepository(
                database,new ObjectMapper().findAndRegisterModules(),new R2dbcTransactionManager(factory));
            tests.bindOperationalDraft(project,datasetRun,1,draft).block();
            tests.bindOperationalDraft(project,datasetRun,1,draft).block(); // Same draft replay is harmless.
            assertThat(database.sql("SELECT public.push_quality_execution_scope_v1(:project,:run) AS scope")
                .bind("project",project).bind("run",draft).map((row,metadata)->row.get("scope",String.class)).one().block()).isEqualTo("DATASET_TEST");
            assertThat(tests.findRun(project,datasetRun).block().operationalRunId()).isNull();
            assertThat(tests.attachOperationalRun(project,datasetRun,1,draft,Instant.now()).block()).isNull();
            assertThat(tests.findRun(project,datasetRun).block().status().name()).isEqualTo("PREPARING");
            assertThatThrownBy(()->tests.bindOperationalDraft(project,datasetRun,99,otherDraft).block()).hasMessage("PUSH_DATASET_OPERATIONAL_SCOPE_CONFLICT");
            assertThatThrownBy(()->tests.bindOperationalDraft(UUID.randomUUID(),datasetRun,1,otherDraft).block()).hasMessage("PUSH_DATASET_OPERATIONAL_SCOPE_CONFLICT");
            assertThatThrownBy(()->tests.bindOperationalDraft(project,datasetRun,1,otherDraft).block()).hasMessageContaining("uq_push_run_dataset_test_scope");
            assertThatThrownBy(()->statement.executeUpdate("UPDATE push_evaluation_runs SET dataset_test_run_id=NULL WHERE id='"+draft+"'"))
                .hasMessageContaining("immutable");
            assertThatThrownBy(()->statement.executeUpdate("UPDATE push_quality_dataset_test_runs SET operational_run_id='"+draft+"' WHERE id='"+datasetRun+"'"))
                .hasMessageContaining("must match its admitted draft");
            assertThatThrownBy(()->statement.executeUpdate("""
                INSERT INTO push_agentops_publication_outbox(id,project_id,run_id,publication_type,status,next_attempt_at,created_at,updated_at,metadata_expires_at)
                VALUES(gen_random_uuid(),'%s','%s','COMPLETED_BATCH_SCORECARD','PENDING',now(),now(),now(),now()+interval '1 day')
                """.formatted(project,draft))).hasMessageContaining("Test execution cannot publish a production quality scorecard");
            tests.failRun(project,datasetRun,1,"TEST_PREPARER_INTERRUPTED",Instant.now()).block();
            assertThatThrownBy(()->statement.executeUpdate("""
                UPDATE push_evaluation_runs SET status='VALIDATING',started_at=clock_timestamp(),profile_id='%s',profile_version=1,
                    column_mapping_json='{}',input_snapshot_hash=repeat('1',64),config_fingerprint=repeat('2',64) WHERE id='%s'
                """.formatted(LINEAGE_PROFILE_ID,draft))).hasMessageContaining("Dataset test is no longer admitted");
            assertThat(database.sql("SELECT version FROM push_evaluation_runs WHERE id=:run").bind("run",draft)
                .map((row,metadata)->row.get("version",Long.class)).one().block()).isZero();
        }
    }

    @Test
    void diagnosticInvokerGuardsPinPublicRelationsWithoutRelaxingDefinerFunctions() throws Exception {
        try(Connection connection=postgres.createConnection(""); Statement statement=connection.createStatement()) {
            try(ResultSet source=statement.executeQuery("""
                SELECT prosrc FROM pg_proc
                 WHERE oid='public.guard_push_evaluator_test_run_item()'::regprocedure
                """)) {
                assertThat(source.next()).isTrue();
                assertThat(source.getString(1))
                    .contains("DECLARE job public.push_evaluator_test_runs;")
                    .contains("JOIN public.push_row_evaluations evaluation")
                    .doesNotContain("public.public.");
            }
            try(ResultSet functions=statement.executeQuery("""
                SELECT count(*) FROM pg_proc function JOIN pg_namespace schema ON schema.oid=function.pronamespace
                 WHERE schema.nspname='public' AND function.proname IN (
                     'guard_push_evaluator_test_run','guard_push_evaluator_test_run_item','check_push_evaluator_test_selection_count',
                     'guard_push_diagnostic_operational_run','guard_push_diagnostic_operational_evaluation','reject_push_diagnostic_legacy_queue',
                     'guard_push_evaluator_test_work','revoke_cancelled_push_evaluator_test_authority','guard_cancelled_diagnostic_attempt_v784')
                   AND NOT function.prosecdef AND function.proconfig @> ARRAY['search_path=pg_catalog, pg_temp']::text[]
                """)) {
                assertThat(functions.next()).isTrue(); assertThat(functions.getInt(1)).isEqualTo(9);
            }
            try(ResultSet functions=statement.executeQuery("""
                SELECT count(*) FROM pg_proc function JOIN pg_namespace schema ON schema.oid=function.pronamespace
                 WHERE schema.nspname='public' AND function.proname IN ('reserve_push_semantic_budget_attempt','reserve_push_semantic_budget_attempt_schema_aware')
                   AND function.prosecdef AND function.proconfig @> ARRAY['search_path=pg_catalog, pg_temp']::text[]
                """)) {
                assertThat(functions.next()).isTrue(); assertThat(functions.getInt(1)).isEqualTo(2);
            }
        }
    }

    @Test
    void standaloneDiagnosticLlmUsesExactVersionAndSharedLedger(@org.junit.jupiter.api.io.TempDir java.nio.file.Path artifactRoot) throws Exception {
        verifyDiagnosticLlm(artifactRoot,PushEvaluatorDiagnosticLlmFullSchemaFixture.Scenario.SUCCESS);
    }

    @Test
    void standaloneDiagnosticConcurrentReplayAndWorkersChargeOnce(@org.junit.jupiter.api.io.TempDir java.nio.file.Path artifactRoot) throws Exception {
        verifyDiagnosticLlm(artifactRoot,PushEvaluatorDiagnosticLlmFullSchemaFixture.Scenario.CONCURRENT_REPLAY);
    }

    @Test
    void standaloneDiagnosticLlmRecoversDurableResultWithoutAnotherProviderCall(@org.junit.jupiter.api.io.TempDir java.nio.file.Path artifactRoot) throws Exception {
        verifyDiagnosticLlm(artifactRoot,PushEvaluatorDiagnosticLlmFullSchemaFixture.Scenario.LOST_COMPLETION);
    }

    @Test
    void standaloneDiagnosticLlmChargesBothBoundedProviderAttempts(@org.junit.jupiter.api.io.TempDir java.nio.file.Path artifactRoot) throws Exception {
        verifyDiagnosticLlm(artifactRoot,PushEvaluatorDiagnosticLlmFullSchemaFixture.Scenario.RETRYABLE_OUTPUT_FAILURE);
    }

    private void verifyDiagnosticLlm(java.nio.file.Path artifactRoot, PushEvaluatorDiagnosticLlmFullSchemaFixture.Scenario scenario) throws Exception {
        ConnectionFactory factory=ConnectionFactories.get("r2dbc:postgresql://"+postgres.getUsername()+":"+postgres.getPassword()+"@"
            +postgres.getHost()+":"+postgres.getMappedPort(5432)+"/"+postgres.getDatabaseName());
        try (Connection connection=postgres.createConnection("");Statement statement=connection.createStatement()) {
            PushEvaluatorDiagnosticLlmFullSchemaFixture.verify(statement,factory,artifactRoot,scenario);
        }
    }

    @Test
    void standaloneDiagnosticLlmCancelKeepsInflightResultAndCostAndSkipsNextItem(@org.junit.jupiter.api.io.TempDir java.nio.file.Path artifactRoot) throws Exception {
        verifyDiagnosticLlm(artifactRoot,PushEvaluatorDiagnosticLlmFullSchemaFixture.Scenario.CANCEL_AFTER_RESULT);
    }

    @Test
    void standaloneDiagnosticLlmBudgetStopsAnotherProviderRetry(@org.junit.jupiter.api.io.TempDir java.nio.file.Path artifactRoot) throws Exception {
        verifyDiagnosticLlm(artifactRoot,PushEvaluatorDiagnosticLlmFullSchemaFixture.Scenario.EXHAUSTED_OUTPUT_FAILURE);
    }

    @Test
    void standaloneDiagnosticLlmAmbiguousTimeoutChargesOnceWithoutRedrive(@org.junit.jupiter.api.io.TempDir java.nio.file.Path artifactRoot) throws Exception {
        verifyDiagnosticLlm(artifactRoot,PushEvaluatorDiagnosticLlmFullSchemaFixture.Scenario.AMBIGUOUS_TIMEOUT);
    }

    @Test
    void standaloneDiagnosticLlmAmbiguousTransportChargesOnceWithoutRedrive(@org.junit.jupiter.api.io.TempDir java.nio.file.Path artifactRoot) throws Exception {
        verifyDiagnosticLlm(artifactRoot,PushEvaluatorDiagnosticLlmFullSchemaFixture.Scenario.AMBIGUOUS_UNAVAILABLE);
    }

    @Test
    void projectBudgetPreventsDiagnosticProviderDispatchOnTheRealWorker(@org.junit.jupiter.api.io.TempDir java.nio.file.Path artifactRoot) throws Exception {
        verifyDiagnosticLlm(artifactRoot,PushEvaluatorDiagnosticLlmFullSchemaFixture.Scenario.PROJECT_BUDGET_EXHAUSTED);
    }

    @Test
    void cancelledDiagnosticRecoversDurableResultWithoutSourceOrModel(@org.junit.jupiter.api.io.TempDir java.nio.file.Path artifactRoot) throws Exception {
        verifyDiagnosticLlm(artifactRoot,PushEvaluatorDiagnosticLlmFullSchemaFixture.Scenario.CANCEL_RECOVER_DURABLE_RESULT);
    }

    @Test
    void cancelledDiagnosticRepairsPaidExchangeWithoutSourceOrResult(@org.junit.jupiter.api.io.TempDir java.nio.file.Path artifactRoot) throws Exception {
        verifyDiagnosticLlm(artifactRoot,PushEvaluatorDiagnosticLlmFullSchemaFixture.Scenario.CANCEL_RECOVER_EXCHANGE);
    }

    @Test
    void cancelledDiagnosticRetainsUnknownReservationAndRecoversLateUsage(@org.junit.jupiter.api.io.TempDir java.nio.file.Path artifactRoot) throws Exception {
        verifyDiagnosticLlm(artifactRoot,PushEvaluatorDiagnosticLlmFullSchemaFixture.Scenario.CANCEL_UNKNOWN_THEN_LATE_USAGE);
    }

    @Test
    void cancelledDiagnosticSettlesReservedQueuedAttemptWithoutInvoking(@org.junit.jupiter.api.io.TempDir java.nio.file.Path artifactRoot) throws Exception {
        verifyDiagnosticLlm(artifactRoot,PushEvaluatorDiagnosticLlmFullSchemaFixture.Scenario.CANCEL_RECOVER_QUEUED_ATTEMPT);
    }

    @BeforeAll
    static void migrate() throws SQLException {
        postgres.start();
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
        // Exercise upgrades of the actual platform, not a partial module-installation
        // baseline that omits J6 and other required production tables.
        var platform = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration").target("466").load();
        PushQualityMigrationTestSupport.migrateAllPending(platform);
        platform.validate();
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO test_case_projects(id, name, created_by)
                    VALUES ('%s', 'Push quality test', 'migration-test')
                    """.formatted(PROJECT_ID));
        }

        Flyway throughV470 = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("470")
                .load();
        PushQualityMigrationTestSupport.migrateAllPending(throughV470);

        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_runs (
                        id, project_id, owner_id, preflight_status, status, run_type,
                        created_at, uploaded_at
                    ) VALUES
                        ('%s', '%s', 'legacy-owner', 'PASSED', 'UPLOADED', 'INITIAL',
                         now(), now()),
                        ('%s', '%s', 'legacy-owner', 'FAILED', 'UPLOADED', 'INITIAL',
                         now(), now())
                    """.formatted(
                    LEGACY_READY_RUN_ID,
                    PROJECT_ID,
                    LEGACY_MAPPING_RUN_ID,
                    PROJECT_ID
            ));
            statement.executeUpdate("""
                    INSERT INTO push_content_revisions (
                        id, project_id, origin_row_id, content_hash,
                        encrypted_artifact_locator, content_visibility,
                        created_by, created_at, retention_deadline
                    ) VALUES (
                        '%s', '%s', '%s', repeat('1', 64),
                        'pushquality://legacy/content', 'AVAILABLE',
                        'migration-test', now() - interval '3 minutes',
                        now() + interval '1 day'
                    )
                    """.formatted(
                    LEGACY_CONTENT_ID,
                    PROJECT_ID,
                    LEGACY_ORIGIN_ID
            ));
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_rows (
                        id, project_id, run_id, row_number, origin_row_id,
                        user_id_hmac, content_hash, requires_human_review,
                        display_metrics_json, created_at, updated_at
                    ) VALUES (
                        '%s', '%s', '%s', 1, '%s',
                        repeat('2', 64), repeat('1', 64), true,
                        '{"titleGraphemes":11}', now() - interval '3 minutes',
                        now() - interval '1 minute'
                    )
                    """.formatted(
                    LEGACY_ROW_ID,
                    PROJECT_ID,
                    LEGACY_READY_RUN_ID,
                    LEGACY_ORIGIN_ID
            ));
            statement.executeUpdate("""
                    INSERT INTO push_row_evaluations (
                        id, project_id, source_run_id, root_run_id,
                        source_row_id, origin_row_id, content_revision_id,
                        revision_number, trigger, status,
                        contributes_to_batch_verdict, system_verdict,
                        quality_score, max_severity, profile_version,
                        rule_version, recommendation_policy_version,
                        idempotency_key_hash, created_by, created_at,
                        started_at, completed_at
                    ) VALUES (
                        '%s', '%s', '%s', '%s',
                        '%s', '%s', '%s',
                        1, 'BATCH_INITIAL', 'COMPLETED',
                        true, 'PASS', 98.5, 'INFO', 1,
                        'rules-v1', 'recommendations-v1',
                        repeat('3', 64), 'migration-test',
                        now() - interval '3 minutes',
                        now() - interval '2 minutes',
                        now() - interval '1 minute'
                    )
                    """.formatted(
                    LEGACY_ROW_EVALUATION_ID,
                    PROJECT_ID,
                    LEGACY_READY_RUN_ID,
                    LEGACY_READY_RUN_ID,
                    LEGACY_ROW_ID,
                    LEGACY_ORIGIN_ID,
                    LEGACY_CONTENT_ID
            ));
            statement.executeUpdate("""
                    UPDATE push_evaluation_rows
                       SET initial_row_evaluation_id = '%s',
                           latest_row_evaluation_id = '%s'
                     WHERE id = '%s'
                    """.formatted(
                    LEGACY_ROW_EVALUATION_ID,
                    LEGACY_ROW_EVALUATION_ID,
                    LEGACY_ROW_ID
            ));
        }

        Flyway throughV578 = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("578")
                .load();
        PushQualityMigrationTestSupport.migrateAllPending(throughV578);

        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            insertRetainedEvaluatorAndPrompt(statement);
        }

        // These two global definitions existed in the deployed catalog before
        // V638, but were originally published through the administrative API
        // rather than a Flyway seed. Recreate that migration-boundary state so
        // a clean integration database exercises the same forward history.
        Flyway throughV637 = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("637")
                .load();
        PushQualityMigrationTestSupport.migrateAllPending(throughV637);

        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            insertExternallyPublishedGlobalEvaluatorBases(statement);
        }

        Flyway throughV642 = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("642")
                .load();
        PushQualityMigrationTestSupport.migrateAllPending(throughV642);

        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            normalizeExternalCatalogPublicationTimes(statement);
            insertExternallyPublishedCurrentVersions(statement);
        }

        Flyway throughV656 = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("656")
                .load();
        PushQualityMigrationTestSupport.migrateAllPending(throughV656);

        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            insertExternallyCompactedUserBenefitVersion(statement);
        }

        Flyway throughV661 = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("661")
                .load();
        PushQualityMigrationTestSupport.migrateAllPending(throughV661);

        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(text(statement, """
                    SELECT string_agg(target.evaluator_code, ','
                                      ORDER BY target.evaluator_code)
                      FROM (VALUES
                          ('INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS'),
                          ('TOV_FORMAT_FIT'),
                          ('TOV_HEALTH_FACT_GROUNDING'),
                          ('TOV_INFORMATION_ORDER'),
                          ('TOV_PERSONALIZATION_GROUNDING'),
                          ('TOV_RUSSIAN_LANGUAGE_CORRECTNESS')
                      ) target(evaluator_code)
                      JOIN push_evaluator_template_definitions definition
                        ON definition.evaluator_code = target.evaluator_code
                       AND definition.lifecycle_state = 'ACTIVE'
                       AND definition.current_version_id =
                           definition.production_version_id
                    """))
                    .isEqualTo(
                            "INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS,"
                            + "TOV_FORMAT_FIT,TOV_HEALTH_FACT_GROUNDING,"
                            + "TOV_INFORMATION_ORDER,"
                            + "TOV_PERSONALIZATION_GROUNDING,"
                            + "TOV_RUSSIAN_LANGUAGE_CORRECTNESS"
                    );
        }

        Flyway throughV671 = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("671")
                .load();
        PushQualityMigrationTestSupport.migrateAllPending(throughV671);

        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM push_evaluator_template_definitions definition
                      JOIN push_evaluator_template_versions version
                        ON version.id = definition.current_version_id
                       AND version.id = definition.production_version_id
                     WHERE definition.evaluator_code IN (
                         'TOV_USER_BENEFIT',
                         'TOV_PART_COHERENCE',
                         'TOV_FORMAT_FIT'
                     )
                       AND definition.lifecycle_state = 'ACTIVE'
                       AND (
                           char_length(version.compiled_prompt) + 697 > 4000
                           OR octet_length(version.compiled_prompt) + 1173 > 16384
                           OR jsonb_array_length(
                                  version.content_json #> '{numericRubric,procedure}'
                              ) < 7
                           OR version.compiled_prompt NOT LIKE
                                  '%Поле score остаётся последним%'
                           OR EXISTS (
                               SELECT 1
                                 FROM jsonb_array_elements(
                                     COALESCE(
                                         version.runtime_configuration_json->'inputs',
                                         '[]'::jsonb
                                     )
                                 ) input
                                WHERE input->>'source' IN (
                                    'LOCALE', 'CAMPAIGN_TYPE', 'PLATFORM',
                                    'PROVIDER_PROFILE', 'CAMPAIGN_CONTEXT'
                                )
                           )
                       )
                    """))
                    .as("V672 evaluator inputs")
                    .isZero();
        }

        Flyway throughV733 = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("733")
                .load();
        PushQualityMigrationTestSupport.migrateAllPending(throughV733);

        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            insertV734LegacyLineageFixture(statement);
        }

        Flyway throughV885 = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("885")
                .load();
        PushQualityMigrationTestSupport.migrateAllPending(throughV885);

        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            insertV886LegacyReleasePolicyFixture(statement);
        }

        Flyway flyway = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("886")
                .load();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);
        flyway.validate();
        PushQualityMigrationTestSupport.assertRepeatIsNoOp(flyway);

        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_profiles (
                        id, project_id, name, version, status, profile_schema_version,
                        platform_profile, brand_policy, rules_json, thresholds_json,
                        model_capability_profile, config_fingerprint,
                        created_by
                    ) VALUES (
                        '%s', '%s', 'default', 1, 'PUBLISHED', 'push-evaluation-profile-v1',
                        '{}', '{}', '{}', '{}', '{}', repeat('a', 64), 'migration-test'
                    )
                    """.formatted(PROFILE_ID, PROJECT_ID));
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_runs (
                        id, project_id, owner_id, source_artifact_uri, source_sha256,
                        preflight_status, status, run_type, created_at, uploaded_at
                    ) VALUES (
                        '%s', '%s', 'owner-1', 'pushquality://source/one',
                        repeat('b', 64), 'READY', 'UPLOADED', 'INITIAL', now(), now()
                    )
                    """.formatted(RUN_ID, PROJECT_ID));
        }
    }

    @AfterAll
    static void stopPostgres() {
        postgres.stop();
    }

    @Test
    void migrationCreatesPushSchemaWithOnlyExplicitRawIdsAndNoPublicGrants()
            throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.tables
                     WHERE table_schema = 'public'
                       AND table_name LIKE 'push_%'
                    """)).isPositive();
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.columns
                     WHERE table_schema = 'public'
                       AND table_name LIKE 'push_%'
                       AND (
                           column_name IN (
                               'title', 'raw_content', 'model_response',
                               'reasoning', 'chain_of_thought'
                           )
                           OR (
                               column_name = 'body'
                               AND table_name NOT IN (
                                   'push_quality_golden_inference_requests',
                                   'push_quality_golden_inference_responses',
                                   'push_quality_golden_recorded_call_responses'
                               )
                           )
                       )
                    """)).isZero();
            assertThat(text(statement, """
                    SELECT COALESCE(string_agg(
                               table_name || ':' || udt_name || ':' || is_nullable,
                               ',' ORDER BY table_name
                           ), '')
                      FROM information_schema.columns
                     WHERE table_schema = 'public'
                       AND column_name = 'body'
                       AND table_name IN (
                           'push_quality_golden_inference_requests',
                           'push_quality_golden_inference_responses',
                           'push_quality_golden_recorded_call_responses'
                       )
                    """)).as("approved PostgreSQL-only Golden payload columns")
                    .isEqualTo(
                        "push_quality_golden_inference_requests:bytea:NO,"
                            + "push_quality_golden_inference_responses:bytea:YES,"
                            + "push_quality_golden_recorded_call_responses:bytea:NO"
                    );
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.columns
                     WHERE table_schema = 'public'
                       AND column_name = 'user_id'
                       AND table_name IN (
                           'push_evaluation_rows',
                           'push_quality_dataset_items'
                       )
                    """)).isEqualTo(2L);
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.columns
                     WHERE table_schema = 'public'
                       AND table_name LIKE 'push_%'
                       AND column_name = 'user_id'
                       AND table_name NOT IN (
                           'push_evaluation_rows',
                           'push_quality_dataset_items'
                       )
                    """)).as("unexpected push user_id columns").isZero();
        }
    }

    @Test
    void v734BackfillsNonEmptyDatasetLineageAndRestoresExactGuards()
            throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(text(statement, """
                    SELECT project_id || ':' || dataset_id
                      FROM push_quality_dataset_revision_items
                     WHERE revision_id = '%s'
                       AND item_id = '%s'
                    """.formatted(LINEAGE_REVISION_ID, LINEAGE_ITEM_ID)))
                    .isEqualTo(PROJECT_ID + ":" + LINEAGE_DATASET_ID);
            assertThat(text(statement, """
                    SELECT project_id || ':' || dataset_id || ':'
                           || dataset_revision_id
                      FROM push_quality_dataset_test_run_items
                     WHERE run_id = '%s'
                       AND revision_item_id = '%s'
                    """.formatted(LINEAGE_RUN_ID, LINEAGE_ITEM_ID)))
                    .isEqualTo(
                            PROJECT_ID + ":" + LINEAGE_DATASET_ID + ":"
                                    + LINEAGE_REVISION_ID
                    );
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.columns
                     WHERE table_schema = 'public'
                       AND is_nullable = 'NO'
                       AND (
                           (table_name = 'push_quality_dataset_revision_items'
                            AND column_name IN ('project_id', 'dataset_id'))
                           OR
                           (table_name = 'push_quality_dataset_test_run_items'
                            AND column_name IN (
                                'project_id', 'dataset_id', 'dataset_revision_id'
                            ))
                       )
                    """)).isEqualTo(5L);
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM pg_constraint
                     WHERE conname IN (
                         'fk_push_quality_dataset_revision_item_revision_scope',
                         'fk_push_quality_dataset_revision_item_source_scope',
                         'fk_push_quality_dataset_test_run_item_run_scope',
                         'fk_push_quality_dataset_test_run_item_revision_item'
                     )
                       AND convalidated
                    """)).isEqualTo(4L);
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM pg_trigger
                     WHERE tgname IN (
                         'trg_push_quality_dataset_revision_items_append_only',
                         'trg_push_quality_dataset_test_run_items_guard'
                     )
                       AND tgenabled = 'O'
                       AND NOT tgisinternal
                    """)).isEqualTo(2L);

            assertThatThrownBy(() -> statement.executeUpdate("""
                    UPDATE push_quality_dataset_revision_items
                       SET item_name = 'mutated'
                     WHERE revision_id = '%s'
                       AND item_id = '%s'
                    """.formatted(LINEAGE_REVISION_ID, LINEAGE_ITEM_ID)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("append-only");
            assertThatThrownBy(() -> statement.executeUpdate("""
                    UPDATE push_quality_dataset_test_run_items
                       SET item_snapshot = '{"title":"mutated"}'
                     WHERE run_id = '%s'
                       AND revision_item_id = '%s'
                    """.formatted(LINEAGE_RUN_ID, LINEAGE_ITEM_ID)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("snapshot is immutable");
        }
    }

    @Test
    void headPhysicallyRetiresImprovementAndRemediationStorage() throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.columns
                     WHERE table_schema = 'public'
                       AND table_name IN (
                           'push_row_evaluations',
                           'push_evaluation_findings'
                       )
                       AND (
                           column_name IN (
                               'recommendation_policy_version',
                               'improvement_plan_json',
                               'requires_external_fact'
                           )
                           OR column_name LIKE 'remediation%'
                       )
                    """)).isZero();
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM pg_class
                     WHERE oid = to_regclass(
                         'public.push_semantic_finding_lineage'
                     )
                    """)).isZero();
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM pg_constraint
                     WHERE pg_get_constraintdef(oid) LIKE '%REMEDIATION_PLAN%'
                    """)).isZero();
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM pg_proc
                     WHERE pronamespace = 'public'::regnamespace
                       AND proname IN (
                           'guard_terminal_push_row_evaluation',
                           'promote_push_evaluation_batch',
                           'push_quality_product_row_snapshots_v1',
                           'reserve_push_semantic_budget_attempt',
                           'reserve_push_semantic_budget_attempt_schema_aware'
                       )
                       AND lower(pg_get_functiondef(oid)) ~
                           '(remediation|improvement_plan|recommendation_policy)'
                    """)).isZero();
        }
    }

    @Test
    void headHasNoProjectScopedEvaluatorStorage() throws SQLException {
        try (Connection connection = postgres.createConnection("")) {
            try (Statement statement = connection.createStatement()) {
                assertThat(scalar(statement, """
                        SELECT count(*)
                          FROM unnest(ARRAY[
                              'push_evaluator_definitions',
                              'push_evaluator_definition_events',
                              'push_evaluator_prompt_definitions',
                              'push_evaluator_prompt_versions',
                              'push_evaluator_prompt_artifacts'
                          ]) relation_name
                         WHERE to_regclass(
                             'public.' || relation_name
                         ) IS NOT NULL
                        """)).isZero();
            }
        }
    }

    @Test
    void operationLedgerContractIsQueryableVersionedAndRuntimeReadable() throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            String versionedKeyHash = "7".repeat(64);
            String versionedRequestFingerprint = "8".repeat(64);
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_run_commands (
                        id, project_id, run_id, command_type,
                        idempotency_key_hash, actor_id, reason_code,
                        previous_run_status, result_run_status,
                        operation_generation, request_fingerprint,
                        occurred_at
                    ) VALUES (
                        'f1200000-0000-0000-0000-000000000001',
                        '%s', '%s', 'CANCEL', '%s', 'ref11-test',
                        'REF11_VERSIONED_OPERATION',
                        'UPLOADED', 'CANCELLED', 7, '%s', now()
                    )
                    """.formatted(
                    PROJECT_ID,
                    RUN_ID,
                    versionedKeyHash,
                    versionedRequestFingerprint
            ));
            String legacyKeyHash = "9".repeat(64);
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_run_commands (
                        id, project_id, run_id, command_type,
                        idempotency_key_hash, actor_id, reason_code,
                        previous_run_status, result_run_status, occurred_at
                    ) VALUES (
                        'f1200000-0000-0000-0000-000000000002',
                        '%s', '%s', 'DRAFT_EXPIRE', '%s', 'ref11-test',
                        'REF11_LEGACY_OPERATION',
                        'UPLOADED', 'CANCELLED', now()
                    )
                    """.formatted(
                    PROJECT_ID,
                    RUN_ID,
                    legacyKeyHash
            ));
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.columns
                     WHERE table_schema = 'public'
                       AND table_name IN (
                           'push_evaluation_run_commands',
                           'push_row_evaluation_commands',
                           'push_corrected_run_inputs',
                           'push_evaluation_exports',
                           'push_personalization_decisions',
                           'push_personalization_send_events',
                           'push_personalization_outcomes'
                       )
                       AND column_name = 'operation_generation'
                    """)).isEqualTo(7);
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.columns
                     WHERE table_schema = 'public'
                       AND table_name IN (
                           'push_evaluation_run_commands',
                           'push_personalization_decisions',
                           'push_personalization_send_events',
                           'push_personalization_outcomes'
                       )
                       AND column_name = 'request_fingerprint'
                       AND is_nullable = 'NO'
                    """)).isEqualTo(4);
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.views
                     WHERE table_schema = 'public'
                       AND table_name = 'push_quality_operation_ledger_v1'
                    """)).isOne();
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM push_quality_operation_ledger_v1
                     WHERE operation_generation >= 0
                       AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
                       AND request_fingerprint ~ '^[0-9a-f]{64}$'
                    """)).isGreaterThanOrEqualTo(2);
            assertThat(text(statement, """
                    SELECT operation_kind || ':' || scope_type || ':'
                           || scope_primary_id || ':'
                           || operation_generation || ':'
                           || idempotency_key_hash || ':'
                           || request_fingerprint
                      FROM push_quality_operation_ledger_v1
                     WHERE idempotency_key_hash = '%s'
                    """.formatted(versionedKeyHash))).isEqualTo(
                    "RUN_CANCEL:RUN:" + RUN_ID + ":7:"
                            + versionedKeyHash + ":"
                            + versionedRequestFingerprint
            );
            assertThat(text(statement, """
                    SELECT operation_generation || ':'
                           || request_fingerprint
                      FROM push_quality_operation_ledger_v1
                     WHERE idempotency_key_hash = '%s'
                    """.formatted(legacyKeyHash)))
                    .isEqualTo("0:" + legacyKeyHash);
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.role_table_grants
                     WHERE table_schema = 'public'
                       AND table_name = 'push_quality_operation_ledger_v1'
                       AND grantee = 'qa_runtime'
                       AND privilege_type = 'SELECT'
                    """)).isOne();
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.role_table_grants
                     WHERE table_schema = 'public'
                       AND table_name = 'push_quality_operation_ledger_v1'
                       AND grantee = 'PUBLIC'
                    """)).isZero();
        }
    }

    @Test
    void cutoverRemovesLegacyRunsAndRegistersClosedAuditBoundary() throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM push_evaluation_runs
                     WHERE id IN ('%s', '%s')
                    """.formatted(
                    LEGACY_READY_RUN_ID,
                    LEGACY_MAPPING_RUN_ID
            ))).isZero();

            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM audit_retention_policies
                     WHERE retention_class = 'PUSH_QUALITY_AUDIT'
                       AND retain_for = interval '365 days'
                       AND enabled
                       AND updated_by = 'PCQG-E0-08_APPROVED'
                    """)).isOne();

            insertValidPushQualityCoordinates(statement, "audit_runtime_source_receipts");

            assertThatThrownBy(() -> statement.executeUpdate("""
                    INSERT INTO audit_runtime_source_receipts (
                        producer_id, expected_event_type, occurred_at, source_system,
                        source_record_type, source_record_id, source_sequence
                    ) VALUES (
                        'pushquality-boundary', 'pushquality.upload.completed', now(),
                        'pushquality', 'push_evaluation_lifecycle_event',
                        '30000000-0000-0000-0000-000000000001', 0
                    )
                    """))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("ck_audit_runtime_receipt_contract");

            assertThatThrownBy(() -> statement.executeUpdate("""
                    INSERT INTO audit_source_expectations (
                        producer_id, expected_event_type, expected_at, source_system,
                        source_record_type, source_record_id, source_sequence
                    ) VALUES (
                        'pushquality-boundary', 'pushquality.export.completed', now(),
                        'pushquality', 'push_evaluation_lifecycle_event',
                        '30000000-0000-0000-0000-000000000001:EXPORT_COMPLETED', 0
                    )
                    """))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("ck_audit_source_expectation_contract");
        }
    }

    @Test
    void databaseEnforcesExplicitStartAndFreezesStartedConfiguration() throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThatThrownBy(() -> statement.executeUpdate("""
                    UPDATE push_evaluation_runs
                       SET status = 'EVALUATING'
                     WHERE id = '%s'
                    """.formatted(RUN_ID)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("chk_push_evaluation_runs_");

            statement.executeUpdate("""
                    UPDATE push_evaluation_runs
                       SET status = 'VALIDATING',
                           started_at = now(),
                           profile_id = '%s',
                           profile_version = 1,
                           column_mapping_json = '{
                             "schemaVersion":"push-candidate-row-v2",
                             "requiredHeaders":["push_title","push_text"],
                             "ignoredHeaders":[],
                             "columnMapping":{
                               "id":"id",
                               "insightTitle":"insight_title",
                               "insightDescription":"insight_description",
                               "pushTitle":"push_title",
                               "pushText":"push_text"
                             }
                           }',
                           input_snapshot_json = '{"schemaVersion":"push-input-snapshot-v1"}',
                           input_snapshot_hash = repeat('c', 64),
                           config_fingerprint = repeat('d', 64),
                           updated_at = now()
                     WHERE id = '%s'
                    """.formatted(PROFILE_ID, RUN_ID));

            assertThatThrownBy(() -> statement.executeUpdate("""
                    UPDATE push_evaluation_runs
                       SET column_mapping_json = '{"pushText":"different"}'
                     WHERE id = '%s'
                    """.formatted(RUN_ID)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("snapshot is immutable");
        }
    }

    @Test
    void publishedProfilesAreImmutableAndRuntimeHasOnlyDeclaredAccess() throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThatThrownBy(() -> statement.executeUpdate("""
                    UPDATE push_evaluation_profiles
                       SET name = 'changed'
                     WHERE id = '%s'
                    """.formatted(PROFILE_ID)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("profiles are immutable");

            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.role_table_grants
                     WHERE table_schema = 'public'
                       AND table_name LIKE 'push_%'
                       AND grantee = 'qa_runtime'
                    """)).isGreaterThan(0L);
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.role_table_grants
                     WHERE table_schema = 'public'
                       AND table_name IN (
                           'push_content_revisions',
                           'push_evaluation_findings',
                           'push_row_review_decisions',
                           'push_row_metric_results',
                           'push_evaluation_state_events'
                       )
                       AND grantee = 'qa_runtime'
                       AND privilege_type = 'DELETE'
                    """)).isZero();
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.role_table_grants
                     WHERE table_schema = 'public'
                       AND table_name IN (
                           'push_dashboard_snapshots',
                           'push_dashboard_snapshot_tokens'
                       )
                       AND grantee = 'qa_runtime'
                       AND privilege_type = 'DELETE'
                    """)).isEqualTo(2L);
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.role_table_grants
                     WHERE table_schema = 'public'
                       AND table_name = 'push_evaluator_template_definitions'
                       AND grantee = 'qa_runtime'
                       AND privilege_type = 'DELETE'
                    """)).isOne();
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.role_table_grants
                     WHERE table_schema = 'public'
                       AND table_name = 'push_evaluator_template_versions'
                       AND grantee = 'qa_runtime'
                       AND privilege_type = 'DELETE'
                    """)).isZero();
        }
    }

    @Test
    void headAlignsProductScenarioWithMarkdownTransportWithoutChangingApplicability()
            throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(scalar(statement, """
                    WITH RECURSIVE product_lineage AS (
                        SELECT head.id AS version_id,
                               head.base_version_id
                          FROM push_evaluator_template_definitions definition
                          JOIN push_evaluator_template_versions head
                            ON head.id = definition.current_version_id
                           AND head.id = definition.production_version_id
                         WHERE definition.evaluator_code =
                                   'TOV_PRODUCT_SCENARIO_FIT'
                        UNION ALL
                        SELECT base.id,
                               base.base_version_id
                          FROM product_lineage
                          JOIN push_evaluator_template_versions base
                            ON base.id = product_lineage.base_version_id
                    )
                    SELECT count(*)
                      FROM product_lineage
                      JOIN push_evaluator_template_versions successor
                        ON successor.id = product_lineage.version_id
                      JOIN push_evaluator_template_versions constructor_v12
                        ON constructor_v12.id = successor.base_version_id
                      JOIN push_evaluator_template_versions scenario_v11
                        ON scenario_v11.id = constructor_v12.base_version_id
                      JOIN push_evaluator_template_versions order_action
                        ON order_action.id = scenario_v11.base_version_id
                      JOIN push_evaluator_template_versions scope
                        ON scope.id = order_action.base_version_id
                     WHERE successor.evaluator_code =
                               'TOV_PRODUCT_SCENARIO_FIT'
                       AND successor.version_number = 13
                        AND successor.created_by =
                            'prompt-transport-alignment-v756'
                        AND constructor_v12.version_number = 12
                        AND constructor_v12.created_by =
                            'constructor-linked-prompt-v732'
                        AND scenario_v11.version_number = 11
                        AND order_action.version_number = 10
                        AND scope.version_number = 9
                        AND successor.runtime_configuration_json =
                            constructor_v12.runtime_configuration_json
                        AND successor.content_json #> '{applicability}' =
                            constructor_v12.content_json #> '{applicability}'
                        AND successor.content_json #>>
                            '{rendererConfiguration,configurationVersion}' =
                            'push-evaluator-template-renderer-configuration-v3'
                       AND successor.content_json #>
                           '{sourceTrace,sourceClauseIds}' ?
                           'SAMOKAT-20260829-ORDER-ACTION-SCENARIO-BOUNDARY'
                       AND successor.content_json #>
                           '{sourceTrace,sourceClauseIds}' ?
                           'SAMOKAT-20260829-EMPTY-CATALOG-SCENARIO-INVARIANT'
                       AND successor.content_json #>
                           '{sourceTrace,sourceClauseIds}' ?
                           'SAMOKAT-20260831-MARKDOWN-REFERENCE-TRANSPORT'
                       AND successor.compiled_prompt LIKE
                           '%Заберите его в удобное время%score=1%'
                       AND constructor_v12.compiled_prompt LIKE
                           '%contentState="AVAILABLE" и entries=[] означает%'
                       AND successor.compiled_prompt LIKE
                           '%Овощная смесь для жарки%Эта овощная смесь подходит для жарки%'
                       AND successor.compiled_prompt LIKE
                           '%Ответ score=1 для этого входа является ошибкой%'
                       AND successor.compiled_prompt LIKE
                           '%Markdown-таблицу «Справочные данные — Каталог продуктов»%'
                       AND successor.compiled_prompt LIKE
                           '%«Подходящих записей нет»%score=0.50%'
                       AND successor.compiled_prompt NOT LIKE
                           '%contentState%'
                       AND successor.compiled_prompt NOT LIKE
                           '%reference_product_catalog%'
                       AND lower(successor.compiled_prompt) NOT LIKE
                           '%entries%'
                       AND successor.compiled_prompt NOT LIKE
                           '%score=0,%'
                       AND successor.compiled_prompt LIKE
                           '%копируйте посимвольно%'
                       AND octet_length(
                           convert_to(successor.compiled_prompt, 'UTF8')
                       ) + 9 <= 16384
                    """))
                    .isEqualTo(1L);

            assertThat(text(statement, """
                    WITH RECURSIVE production_lineage AS (
                        SELECT definition.evaluator_code,
                               head.id AS version_id,
                               head.base_version_id
                          FROM push_evaluator_template_definitions definition
                          JOIN push_evaluator_template_versions head
                            ON head.id = definition.current_version_id
                           AND head.id = definition.production_version_id
                         WHERE definition.evaluator_code IN (
                             'TOV_HEALTH_CLAIM_GROUNDING',
                             'TOV_PRODUCT_PROPERTY_GROUNDING'
                         )
                        UNION ALL
                        SELECT production_lineage.evaluator_code,
                               base.id,
                               base.base_version_id
                          FROM production_lineage
                          JOIN push_evaluator_template_versions base
                            ON base.id = production_lineage.base_version_id
                    )
                    SELECT string_agg(
                               production_lineage.evaluator_code || ':' ||
                               version.version_number,
                               ',' ORDER BY production_lineage.evaluator_code
                           )
                      FROM production_lineage
                      JOIN push_evaluator_template_versions version
                        ON version.id = production_lineage.version_id
                     WHERE (
                         production_lineage.evaluator_code =
                             'TOV_HEALTH_CLAIM_GROUNDING'
                         AND version.version_number = 3
                     ) OR (
                         production_lineage.evaluator_code =
                             'TOV_PRODUCT_PROPERTY_GROUNDING'
                         AND version.version_number = 4
                     )
                    """))
                    .isEqualTo(
                        "TOV_HEALTH_CLAIM_GROUNDING:3,"
                            + "TOV_PRODUCT_PROPERTY_GROUNDING:4"
                    );
        }
    }

    @Test
    void productionHeadsUseHumanReadablePromptVocabulary() throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(text(statement, """
                    WITH RECURSIVE production_lineage AS (
                        SELECT definition.evaluator_code,
                               head.id AS version_id,
                               head.base_version_id
                          FROM push_evaluator_template_definitions definition
                          JOIN push_evaluator_template_versions head
                            ON head.id = definition.current_version_id
                           AND head.id = definition.production_version_id
                         WHERE definition.lifecycle_state = 'ACTIVE'
                        UNION ALL
                        SELECT production_lineage.evaluator_code,
                               base.id,
                               base.base_version_id
                          FROM production_lineage
                          JOIN push_evaluator_template_versions base
                            ON base.id = production_lineage.base_version_id
                    )
                    SELECT string_agg(
                               successor.evaluator_code || ':' ||
                               base.version_number || '>' ||
                               successor.version_number,
                               ',' ORDER BY successor.evaluator_code
                           )
                      FROM production_lineage
                      JOIN push_evaluator_template_versions successor
                        ON successor.id = production_lineage.version_id
                      JOIN push_evaluator_template_versions base
                        ON base.id = successor.base_version_id
                     WHERE successor.created_by =
                               'prompt-transport-alignment-v756'
                       AND successor.version_number = base.version_number + 1
                       AND successor.model_configuration_json IS NOT DISTINCT FROM
                           base.model_configuration_json
                       AND successor.runtime_configuration_json IS NOT DISTINCT FROM
                           base.runtime_configuration_json
                       AND successor.lint_issues_json IS NOT DISTINCT FROM
                           base.lint_issues_json
                    """))
                    .contains(
                        "TOV_PRODUCT_SCENARIO_FIT:12>13"
                    );

            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM push_evaluator_template_definitions definition
                      JOIN push_evaluator_template_versions version
                        ON version.id = definition.production_version_id
                     WHERE definition.lifecycle_state = 'ACTIVE'
                       AND (
                           version.compiled_prompt LIKE '%contentState%'
                        OR version.compiled_prompt LIKE '%versionRef%'
                        OR version.compiled_prompt LIKE '%PROJECT_REFERENCE%'
                        OR version.compiled_prompt ~
                             'reference_[a-z][a-z0-9_]*'
                        OR version.compiled_prompt ~
                             '(TOV|INSIGHT)_[A-Z0-9_]+'
                       )
                    """))
                    .isZero();

            assertThat(scalar(statement, """
                    WITH RECURSIVE production_lineage AS (
                        SELECT definition.evaluator_code,
                               head.id AS version_id,
                               head.base_version_id
                          FROM push_evaluator_template_definitions definition
                          JOIN push_evaluator_template_versions head
                            ON head.id = definition.current_version_id
                           AND head.id = definition.production_version_id
                         WHERE definition.lifecycle_state = 'ACTIVE'
                        UNION ALL
                        SELECT production_lineage.evaluator_code,
                               base.id,
                               base.base_version_id
                          FROM production_lineage
                          JOIN push_evaluator_template_versions base
                            ON base.id = production_lineage.base_version_id
                    )
                    SELECT count(*)
                      FROM production_lineage
                      JOIN push_evaluator_template_versions version
                        ON version.id = production_lineage.version_id
                     WHERE version.created_by =
                               'prompt-transport-alignment-v756'
                       AND (
                           version.content_digest <> encode(digest(convert_to(
                               version.content_json::text,
                               'UTF8'
                           ), 'sha256'), 'hex')
                           OR version.prompt_digest <> encode(digest(
                               convert_to('PQEV1', 'UTF8')
                               || int4send(octet_length(convert_to(
                                   version.compiled_prompt,
                                   'UTF8'
                               )))
                               || convert_to(version.compiled_prompt, 'UTF8'),
                               'sha256'
                           ), 'hex')
                       )
                    """))
                    .isZero();
        }
    }

    @Test
    void headPublishesDriftSafeSpecificityAndBenefitSuccessorsWithOnlyPromptDeltas()
            throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(text(statement, """
                    SELECT string_agg(
                               target.evaluator_code || ':' ||
                               base.version_number || '>' ||
                               successor.version_number,
                               ',' ORDER BY target.evaluator_code
                           )
                      FROM (VALUES
                          ('TOV_MESSAGE_SPECIFICITY', 3, 4,
                           'SAMOKAT-20260829-MESSAGE-SPECIFICITY-DECISION-TABLE'),
                          ('TOV_USER_BENEFIT', 17, 18,
                           'SAMOKAT-20260829-USER-BENEFIT-DECISION-TABLE')
                      ) target(
                          evaluator_code, base_version, successor_version,
                          source_clause_id
                      )
                      JOIN push_evaluator_template_definitions definition
                        ON definition.evaluator_code = target.evaluator_code
                       AND definition.lifecycle_state = 'ACTIVE'
                      JOIN push_evaluator_template_versions linked
                        ON linked.id = definition.current_version_id
                       AND linked.id = definition.production_version_id
                       AND linked.version_number =
                            target.successor_version + 1
                       AND linked.created_by =
                            'constructor-linked-prompt-v732'
                      JOIN push_evaluator_template_versions successor
                        ON successor.id = linked.base_version_id
                        AND successor.version_number = target.successor_version
                      JOIN push_evaluator_template_versions base
                        ON base.id = successor.base_version_id
                       AND base.version_number = target.base_version
                     WHERE successor.model_configuration_json =
                               base.model_configuration_json
                       AND successor.runtime_configuration_json =
                               base.runtime_configuration_json
                       AND successor.content_json #> '{applicability}'
                               IS NOT DISTINCT FROM
                               base.content_json #> '{applicability}'
                       AND successor.content_json #>>
                               '{rendererConfiguration,promptTemplate}' =
                               successor.compiled_prompt
                       AND successor.content_json #>
                               '{sourceTrace,sourceClauseIds}' ?
                               target.source_clause_id
                       AND successor.content_json - 'rendererConfiguration'
                               - 'sourceTrace' =
                           base.content_json - 'rendererConfiguration'
                               - 'sourceTrace'
                       AND (successor.content_json->'rendererConfiguration')
                               - 'promptTemplate' =
                           (base.content_json->'rendererConfiguration')
                               - 'promptTemplate'
                       AND (successor.content_json->'sourceTrace')
                               - 'sourceClauseIds' =
                           (base.content_json->'sourceTrace')
                               - 'sourceClauseIds'
                       AND successor.compiled_prompt LIKE
                               '%ОБЯЗАТЕЛЬНЫЙ ЧЕК-ЛИСТ%'
                       AND successor.compiled_prompt LIKE
                               '%ЗАКРЫТАЯ ТАБЛИЦА РЕШЕНИЙ%'
                       AND successor.compiled_prompt LIKE
                               '%JSON с полями reason, evidence, score именно в этом порядке%'
                        AND successor.compiled_prompt LIKE
                                '%score вычислите и запишите последним%'
                        AND linked.compiled_prompt LIKE
                                '%поля должны идти в порядке reason, evidence, score%'
                       AND octet_length(convert_to(
                               successor.compiled_prompt, 'UTF8'
                           )) + 9 <= 16384
                    """))
                    .isEqualTo(
                        "TOV_MESSAGE_SPECIFICITY:3>4,"
                            + "TOV_USER_BENEFIT:17>18"
                    );

            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM push_evaluator_template_definitions definition
                      JOIN push_evaluator_template_versions version
                        ON version.id = definition.current_version_id
                       AND version.id = definition.production_version_id
                     WHERE definition.evaluator_code =
                               'TOV_MESSAGE_SPECIFICITY'
                        AND version.version_number = 5
                       AND version.compiled_prompt LIKE
                           '%Доставка от 15 минут%Продукты уже в приложении%'
                       AND version.compiled_prompt LIKE
                           '%Витамин Д поддерживает нормальную работу иммунной системы%'
                       AND version.compiled_prompt LIKE
                           '%В этом йогурте нет добавленного сахара%'
                       AND version.compiled_prompt LIKE
                           '%Эта овощная смесь подходит для жарки%'
                       AND version.compiled_prompt LIKE
                           '%Краковская колбаса уже в приложении%'
                       AND version.compiled_prompt LIKE
                           '%Краковская колбаса подходит для гриля%'
                       AND version.compiled_prompt LIKE
                           '%Йогурт без сахара подходит для завтрака%'
                    """))
                    .isEqualTo(1L);

            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM push_evaluator_template_definitions definition
                      JOIN push_evaluator_template_versions version
                        ON version.id = definition.current_version_id
                       AND version.id = definition.production_version_id
                     WHERE definition.evaluator_code = 'TOV_USER_BENEFIT'
                        AND version.version_number = 19
                       AND version.compiled_prompt LIKE
                           '%Йогурт укрепляет иммунитет и снижает риск простуды%score=0.95%'
                       AND version.compiled_prompt LIKE
                           '%нет добавленного сахара%score=0.75%'
                       AND version.compiled_prompt LIKE
                           '%подходит для жарки%score=0.78%'
                    """))
                    .isEqualTo(1L);
        }
    }

    @Test
    void commandLedgerIsAppendOnlyAndNonClaimedJobsCannotRetainLeases()
            throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThatThrownBy(() -> statement.executeUpdate("""
                    INSERT INTO push_evaluation_jobs (
                        run_id, project_id, status, checkpoint_row_number,
                        lease_owner, lease_token, lease_expires_at,
                        next_attempt_at, created_at, updated_at
                    ) VALUES (
                        '%s', '%s', 'RETRY_WAIT', 0,
                        'stale-worker', gen_random_uuid(), now() + interval '1 minute',
                        now(), now(), now()
                    )
                    """.formatted(RUN_ID, PROJECT_ID)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("chk_push_evaluation_jobs_lease");

            statement.executeUpdate("""
                    INSERT INTO push_evaluation_run_commands (
                        id, project_id, run_id, command_type,
                        idempotency_key_hash, actor_id, reason_code,
                        previous_run_status, result_run_status, occurred_at
                    ) VALUES (
                        gen_random_uuid(), '%s', '%s', 'DRAFT_EXPIRE',
                        repeat('f', 64), 'retention-worker', 'DRAFT_EXPIRED',
                        'UPLOADED', 'CANCELLED', now()
                    )
                    """.formatted(PROJECT_ID, RUN_ID));

            assertThatThrownBy(() -> statement.executeUpdate("""
                    UPDATE push_evaluation_run_commands
                       SET reason_code = 'CHANGED'
                     WHERE run_id = '%s'
                    """.formatted(RUN_ID)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("append-only");

            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.role_table_grants
                     WHERE table_schema = 'public'
                       AND table_name = 'push_evaluation_run_commands'
                       AND grantee = 'qa_runtime'
                       AND privilege_type IN ('UPDATE', 'DELETE')
                    """)).isZero();
        }
    }

    @Test
    void cutoverRemovesLegacyRetentionStateAndEnforcesWorkCoordinates()
            throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM push_evaluation_runs
                     WHERE id IN ('%s', '%s')
                    """.formatted(LEGACY_READY_RUN_ID, LEGACY_MAPPING_RUN_ID)))
                    .isZero();
            assertThat(scalar(statement, """
                    SELECT count(*) FROM push_retention_work
                    """)).isZero();

            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM pg_indexes
                     WHERE schemaname = 'public'
                       AND indexname IN (
                           'idx_push_evaluation_runs_draft_expiry',
                           'idx_push_evaluation_runs_source_expiry',
                           'idx_push_evaluation_runs_metadata_expiry',
                           'idx_push_retention_work_claim'
                       )
                    """)).isEqualTo(4L);

            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.role_usage_grants
                     WHERE object_schema = 'public'
                       AND object_name = 'push_retention_sync_ticket_seq'
                       AND object_type = 'SEQUENCE'
                       AND grantee = 'qa_runtime'
                       AND privilege_type = 'USAGE'
                    """)).isOne();

            assertThatThrownBy(() -> statement.executeUpdate("""
                    INSERT INTO push_retention_work (
                        id, policy_version, work_type, project_id,
                        resource_id, run_id, export_id, status, phase
                    ) VALUES (
                        gen_random_uuid(), 'push-retention-v1', 'DRAFT_SOURCE', '%s',
                        gen_random_uuid(), '%s', NULL,
                        'PENDING', 'DISCOVERED'
                    )
                    """.formatted(PROJECT_ID, RUN_ID)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("chk_push_retention_work_coordinates");

            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.table_constraints
                     WHERE table_schema = 'public'
                       AND table_name = 'push_evaluation_runs'
                       AND constraint_name =
                           'chk_push_evaluation_runs_retention_deadlines'
                    """)).isOne();
        }
    }

    @Test
    void cutoverRemovesLegacyIndividualRevisionFacts()
            throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM push_row_evaluations
                     WHERE id = '%s'
                    """.formatted(LEGACY_ROW_EVALUATION_ID))).isZero();
        }
    }

    @Test
    void individualRevisionConstraintsAllowOnlyOneActiveEvaluationPerOrigin()
            throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            RowEvaluationFixture fixture = insertIndividualEvaluation(
                    statement,
                    "QUEUED",
                    0
            );

            assertThat(text(statement, """
                    SELECT requires_human_review || ':'
                           || (display_metrics_json ->> 'titleGraphemes')
                      FROM push_row_evaluations
                     WHERE id = '%s'
                    """.formatted(fixture.evaluationId())))
                    .isEqualTo("true:7");

            UUID competingEvaluationId = UUID.randomUUID();
            assertThatThrownBy(() -> statement.executeUpdate("""
                    INSERT INTO push_row_evaluations (
                        id, project_id, source_run_id, root_run_id,
                        source_row_id, origin_row_id, content_revision_id,
                        revision_number, trigger, status,
                        contributes_to_batch_verdict, semantic_state,
                        profile_version, rule_version,
                        semantic_cache_policy,
                        cache_status, idempotency_key_hash,
                        request_fingerprint, command_reason,
                        created_by
                    ) VALUES (
                        '%s', '%s', '%s', '%s',
                        '%s', '%s', '%s',
                        2, 'SAME_CONTENT', 'QUEUED',
                        false, 'NOT_REQUESTED',
                        1, 'rules-v1',
                        'ALLOW_REUSE',
                        'MISS', '%s',
                        '%s', 'Second individual request',
                        'migration-test'
                    )
                    """.formatted(
                    competingEvaluationId,
                    PROJECT_ID,
                    RUN_ID,
                    RUN_ID,
                    fixture.rowId(),
                    fixture.originId(),
                    fixture.contentRevisionId(),
                    hash(UUID.randomUUID()),
                    hash(competingEvaluationId)
            )))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining(
                            "uq_push_row_evaluations_active_origin"
                    );
        }
    }

    @Test
    void individualCommandAndJobContractsAreAppendOnlyAndLeaseFenced()
            throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            RowEvaluationFixture fixture = insertIndividualEvaluation(
                    statement,
                    "QUEUED",
                    0
            );
            UUID commandId = insertCreateCommand(statement, fixture);

            assertThatThrownBy(() -> statement.executeUpdate("""
                    UPDATE push_row_evaluation_commands
                       SET reason_code = 'CHANGED'
                     WHERE id = '%s'
                    """.formatted(commandId)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("append-only");

            assertThatThrownBy(() -> statement.executeUpdate("""
                    INSERT INTO push_row_evaluation_jobs (
                        row_evaluation_id, project_id, source_run_id,
                        source_row_id, status, last_command_id,
                        available_at, attempt_count, version,
                        created_at, updated_at
                    ) VALUES (
                        '%s', '%s', '%s',
                        '%s', 'RUNNING', '%s',
                        now(), 0, 0, now(), now()
                    )
                    """.formatted(
                    fixture.evaluationId(),
                    PROJECT_ID,
                    RUN_ID,
                    fixture.rowId(),
                    commandId
            )))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining(
                            "chk_push_row_evaluation_jobs_lease"
                    );

            insertReadyJob(statement, fixture, commandId);

            statement.executeUpdate("""
                    UPDATE push_row_evaluation_jobs
                       SET status = 'RUNNING',
                           lease_owner = 'worker-1',
                           lease_token = gen_random_uuid(),
                           lease_expires_at = now() - interval '1 minute',
                           attempt_count = attempt_count + 1,
                           version = version + 1,
                           started_at = now() - interval '2 minutes',
                           updated_at = now() - interval '2 minutes'
                     WHERE row_evaluation_id = '%s'
                    """.formatted(fixture.evaluationId()));

            assertThat(text(statement, """
                    SELECT status || ':' || attempt_count || ':' || version
                      FROM push_row_evaluation_jobs
                     WHERE row_evaluation_id = '%s'
                    """.formatted(fixture.evaluationId())))
                    .isEqualTo("RUNNING:1:1");

            assertThatThrownBy(() -> statement.executeUpdate("""
                    UPDATE push_row_evaluation_jobs
                       SET lease_expires_at = now() + interval '1 minute',
                           version = version + 1,
                           updated_at = now()
                     WHERE row_evaluation_id = '%s'
                    """.formatted(fixture.evaluationId())))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("requires a fresh claim token");

            statement.executeUpdate("""
                    UPDATE push_row_evaluation_jobs
                       SET lease_owner = 'worker-2',
                           lease_token = gen_random_uuid(),
                           lease_expires_at = now() + interval '1 minute',
                           attempt_count = attempt_count + 1,
                           version = version + 1,
                           updated_at = now()
                     WHERE row_evaluation_id = '%s'
                    """.formatted(fixture.evaluationId()));

            assertThat(text(statement, """
                    SELECT status || ':' || attempt_count || ':' || version
                      FROM push_row_evaluation_jobs
                     WHERE row_evaluation_id = '%s'
                    """.formatted(fixture.evaluationId())))
                    .isEqualTo("RUNNING:2:2");

            assertThatThrownBy(() -> statement.executeUpdate("""
                    UPDATE push_row_evaluation_jobs
                       SET lease_owner = 'worker-3',
                           lease_token = gen_random_uuid(),
                           lease_expires_at = now() + interval '2 minutes',
                           version = version + 1,
                           updated_at = now()
                     WHERE row_evaluation_id = '%s'
                    """.formatted(fixture.evaluationId())))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("lease identity is immutable");

            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.role_table_grants
                     WHERE table_schema = 'public'
                       AND table_name = 'push_row_evaluation_commands'
                       AND grantee = 'qa_runtime'
                       AND privilege_type IN ('UPDATE', 'DELETE')
                    """)).isZero();
        }
    }

    @Test
    void failedIndividualRevisionRequiresExactRetryCommandAndReadyJob()
            throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            RowEvaluationFixture fixture = insertIndividualEvaluation(
                    statement,
                    "FAILED",
                    1
            );
            UUID createCommandId = insertCreateCommand(statement, fixture);
            insertFailedJob(statement, fixture, createCommandId);

            assertThatThrownBy(() -> statement.executeUpdate("""
                    UPDATE push_row_evaluations
                       SET status = 'QUEUED',
                           failure_code = NULL,
                           completed_at = NULL,
                           version = version + 1
                     WHERE id = '%s'
                    """.formatted(fixture.evaluationId())))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("not command/job fenced");

            UUID retryCommandId = insertRetryCommand(statement, fixture);
            statement.executeUpdate("""
                    UPDATE push_row_evaluation_jobs
                       SET status = 'READY',
                           last_command_id = '%s',
                           failure_code = NULL,
                           failed_at = NULL,
                           completed_at = NULL,
                           available_at = now(),
                           updated_at = now(),
                           version = version + 1
                     WHERE row_evaluation_id = '%s'
                    """.formatted(retryCommandId, fixture.evaluationId()));

            statement.executeUpdate("""
                    UPDATE push_row_evaluations
                       SET status = 'QUEUED',
                           failure_code = NULL,
                           completed_at = NULL,
                           version = version + 1
                     WHERE id = '%s'
                    """.formatted(fixture.evaluationId()));

            assertThat(text(statement, """
                    SELECT status || ':' || attempt_count || ':' || version
                      FROM push_row_evaluations
                     WHERE id = '%s'
                    """.formatted(fixture.evaluationId())))
                    .isEqualTo("QUEUED:1:1");

            assertThatThrownBy(() -> statement.executeUpdate("""
                    UPDATE push_row_evaluations
                       SET request_fingerprint = repeat('f', 64),
                           version = version + 1
                     WHERE id = '%s'
                    """.formatted(fixture.evaluationId())))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("snapshot is immutable");
        }
    }

    @Test
    void finalCutoverRemovesCalibrationAndPurgesLegacyPromptAuthority()
            throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.tables
                     WHERE table_schema = 'public'
                       AND table_name LIKE 'push\\_%' ESCAPE '\\'
                       AND lower(table_name) LIKE '%calibrat%'
                    """)).isZero();
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.columns
                     WHERE table_schema = 'public'
                       AND table_name LIKE 'push\\_%' ESCAPE '\\'
                       AND lower(column_name) LIKE '%calibrat%'
                    """)).isZero();
            assertThat(text(statement, """
                    SELECT to_regclass('public.push_evaluator_definitions')
                           IS NULL
                           AND to_regclass(
                               'public.push_evaluator_prompt_versions'
                           ) IS NULL
                    """)).isEqualTo("t");
            assertThat(scalar(statement, """
                    SELECT legacy_evaluator_definitions_deleted
                      FROM push_numeric_cutover_purge_manifests
                     WHERE migration_version = 'V606'
                    """)).isPositive();
        }
    }

    @Test
    void numericFormulaLineageRoundTripsWithoutRewritingLegacyRows()
            throws SQLException {
        String digest = "c".repeat(64);
        String numericFormula = """
                {
                  "snapshotVersion":"push-profile-score-formula-snapshot-v1",
                  "engineVersion":"push-weighted-group-score-v1",
                  "formulaDigest":"%s",
                  "definition":{"schemaVersion":"push-profile-score-formula-v2"}
                }
                """.formatted(digest).replaceAll("\\s+", "");
        String rowResult = """
                {"scoreFormulaResult":{
                    "snapshotVersion":"push-row-score-formula-result-v1",
                    "engineVersion":"push-weighted-group-score-v1",
                    "formulaDigest":"%s",
                    "state":"COMPLETE",
                    "score":0.75,
                    "coverage":0.5,
                    "displayScore":75
                }}
                """.formatted(digest).replaceAll("\\s+", "");
        String auditResult = """
                {
                  "snapshotVersion":"push-audit-score-formula-result-v1",
                  "engineVersion":"push-weighted-group-score-v1",
                  "formulaDigest":"%s",
                  "state":"COMPLETE",
                  "score":0.75,
                  "coverage":0.5,
                  "displayScore":75
                }
                """.formatted(digest).replaceAll("\\s+", "");
        UUID familyId = UUID.randomUUID();
        UUID profileId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();

        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            String globalEvaluatorCode = text(statement, """
                    SELECT evaluator_code
                      FROM push_evaluator_template_definitions
                     WHERE lifecycle_state = 'ACTIVE'
                       AND current_version_id IS NOT NULL
                       AND current_version_id = production_version_id
                     ORDER BY evaluator_code
                     LIMIT 1
                    """);
            String globalEvaluatorVersionId = text(statement, """
                    SELECT current_version_id::TEXT
                      FROM push_evaluator_template_definitions
                     WHERE evaluator_code = '%s'
                    """.formatted(globalEvaluatorCode));
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_profile_families (
                        id, project_id, stable_key, display_name, description,
                        created_by, created_at, updated_by, updated_at
                    ) VALUES (
                        '%s', '%s', 'numeric-migration-%s',
                        'Numeric migration', '', 'migration-test', now(),
                        'migration-test', now()
                    )
                    """.formatted(familyId, PROJECT_ID, familyId));
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_profiles (
                        id, project_id, name, version, status,
                        profile_schema_version, platform_profile,
                        brand_policy, rules_json, thresholds_json,
                        model_capability_profile, config_fingerprint,
                        created_by
                    ) VALUES (
                        '%s', '%s', 'numeric-migration', 1, 'PUBLISHED',
                        'push-evaluation-profile-v1', '{}', '{}', '{}', '{}',
                        '{}', repeat('a', 64), 'migration-test'
                    )
                    """.formatted(profileId, PROJECT_ID));
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_profile_version_bindings (
                        profile_id, project_id, profile_family_id,
                        availability_status, profile_schema_version,
                        published_at
                    ) VALUES (
                        '%s', '%s', '%s', 'PUBLISHED',
                        'push-evaluation-profile-v1', now()
                    )
                    """.formatted(profileId, PROJECT_ID, familyId));
            statement.executeUpdate("""
                    INSERT INTO push_profile_publication_snapshots (
                        project_id, profile_id, profile_family_id,
                        snapshot_version, form_schema_version,
                        profile_schema_version, form_fingerprint,
                        snapshot_fingerprint, policy_version, policy_digest,
                        rule_catalog_digest, score_definition_version,
                        score_definition_digest, publication_snapshot_json,
                        created_by, created_at
                    ) VALUES (
                        '%s', '%s', '%s',
                        'push-profile-publication-snapshot-v1',
                        'push-profile-builder-form-v1',
                        'push-evaluation-profile-v1', repeat('a', 64),
                        repeat('b', 64), 'policy-v1', repeat('d', 64),
                        repeat('e', 64), 'push-profile-score-formula-v2',
                        '%s',
                        jsonb_build_object(
                            'snapshotVersion',
                                'push-profile-publication-snapshot-v1',
                            'formSchemaVersion',
                                'push-profile-builder-form-v1',
                            'profileSchemaVersion',
                                'push-evaluation-profile-v1',
                            'formFingerprint', repeat('a', 64),
                            'snapshotFingerprint', repeat('b', 64),
                            'resolvedEvaluators', jsonb_build_array(
                                jsonb_build_object(
                                    'evaluatorCode', '%s',
                                    'versionBinding', jsonb_build_object(
                                        'evaluatorVersionId', '%s'
                                    )
                                )
                            ),
                            'score', jsonb_build_object(
                                'definitionVersion',
                                    'push-profile-score-formula-v2',
                                'definitionDigest', '%s',
                                'scoreFormula', '%s'::jsonb
                            )
                        ),
                        'migration-test', now()
                    )
                    """.formatted(
                    PROJECT_ID,
                    profileId,
                    familyId,
                    digest,
                    globalEvaluatorCode,
                    globalEvaluatorVersionId,
                    digest,
                    numericFormula
            ));
            assertThat(text(statement, """
                    SELECT score_formula_schema_version || ':'
                           || score_formula_digest
                      FROM push_profile_publication_snapshots
                     WHERE project_id = '%s'
                       AND profile_id = '%s'
                    """.formatted(PROJECT_ID, profileId)))
                    .isEqualTo("push-profile-score-formula-v2:" + digest);

            RowEvaluationFixture row = insertIndividualEvaluation(
                    statement,
                    "QUEUED",
                    0,
                    rowResult
            );
            assertThat(text(statement, """
                    SELECT score_formula_engine_version || ':'
                           || score_formula_digest
                      FROM push_row_evaluations
                     WHERE id = '%s'
                    """.formatted(row.evaluationId())))
                    .isEqualTo("push-weighted-group-score-v1:" + digest);

            statement.executeUpdate("""
                    INSERT INTO push_evaluation_runs (
                        id, project_id, owner_id, source_artifact_uri,
                        source_sha256, preflight_status, status, run_type,
                        total_score, score_formula_result_json,
                        created_at, uploaded_at
                    ) VALUES (
                        '%s', '%s', 'numeric-owner',
                        'pushquality://source/numeric', repeat('f', 64),
                        'READY', 'UPLOADED', 'INITIAL', 75,
                        '%s'::jsonb, now(), now()
                    )
                    """.formatted(runId, PROJECT_ID, auditResult));
            assertThat(text(statement, """
                    SELECT score_formula_engine_version || ':'
                           || score_formula_digest || ':' || total_score
                      FROM push_evaluation_runs
                     WHERE id = '%s'
                    """.formatted(runId)))
                    .isEqualTo("push-weighted-group-score-v1:"
                            + digest + ":75.000");
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM push_evaluation_runs
                     WHERE project_id = gen_random_uuid()
                       AND id = '%s'
                    """.formatted(runId))).isZero();

            assertThatThrownBy(() -> statement.executeUpdate("""
                    UPDATE push_profile_publication_snapshots
                       SET created_by = 'mutated'
                     WHERE project_id = '%s'
                       AND profile_id = '%s'
                    """.formatted(PROJECT_ID, profileId)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("append-only");
            connection.rollback();
        }
    }

    @Test
    void allActiveEvaluatorVersionsDeserializeThroughPublicContracts()
            throws Exception {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        List<String> contractErrors = new ArrayList<>();
        int count = 0;
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                     SELECT definition.evaluator_code,
                            version.content_json::text AS content_json,
                            version.model_configuration_json::text
                                AS model_configuration_json,
                            version.runtime_configuration_json::text
                                AS runtime_configuration_json
                       FROM push_evaluator_template_definitions definition
                       JOIN push_evaluator_template_versions version
                         ON version.id = definition.current_version_id
                        AND version.id = definition.production_version_id
                      WHERE definition.lifecycle_state = 'ACTIVE'
                      ORDER BY definition.evaluator_code
                     """)) {
            while (result.next()) {
                String evaluatorCode = result.getString("evaluator_code");
                collectContractError(contractErrors, evaluatorCode, "content", () ->
                        mapper.readValue(
                                result.getString("content_json"),
                                GlobalEvaluatorContent.class));
                collectContractError(contractErrors, evaluatorCode, "model", () ->
                        mapper.readValue(
                                result.getString("model_configuration_json"),
                                ModelConfiguration.class));
                collectContractError(contractErrors, evaluatorCode, "runtime", () ->
                        mapper.readValue(
                                result.getString("runtime_configuration_json"),
                                RuntimeConfiguration.class));
                count++;
            }
        }
        assertThat(contractErrors).isEmpty();
        assertThat(count).isEqualTo(74);
    }

    private static void collectContractError(
            List<String> errors,
            String evaluatorCode,
            String document,
            ThrowingContractRead read
    ) {
        try {
            read.execute();
        } catch (Exception exception) {
            String message = exception.getMessage();
            int lineBreak = message == null ? -1 : message.indexOf('\n');
            errors.add(evaluatorCode + " " + document + ": "
                    + (message == null ? exception.getClass().getSimpleName()
                    : message.substring(0, lineBreak < 0 ? message.length() : lineBreak)));
        }
    }

    @FunctionalInterface
    private interface ThrowingContractRead {
        void execute() throws Exception;
    }

    @Test
    void insightEvaluatorPromptDigestsMatchRuntimeBinaryArtifacts()
            throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM push_evaluator_template_definitions definition
                      JOIN push_evaluator_template_versions version
                        ON version.id = definition.current_version_id
                       AND version.id = definition.production_version_id
                     WHERE definition.lifecycle_state = 'ACTIVE'
                       AND definition.evaluator_code IN (
                           'INSIGHT_RUSSIAN_AGREEMENT',
                           'INSIGHT_RUSSIAN_COLLOCATION',
                           'INSIGHT_RUSSIAN_GOVERNMENT',
                           'INSIGHT_RUSSIAN_ORTHOGRAPHY',
                           'INSIGHT_RUSSIAN_SYNTAX',
                           'INSIGHT_TITLE_DESCRIPTION_ALIGNMENT'
                       )
                       AND version.prompt_digest = encode(
                           digest(
                               convert_to('PQEV1', 'UTF8')
                               || int4send(octet_length(
                                   convert_to(
                                       version.compiled_prompt,
                                       'UTF8'
                                   )
                               ))
                               || convert_to(
                                   version.compiled_prompt,
                                   'UTF8'
                               ),
                               'sha256'
                           ),
                           'hex'
                       )
                    """))
                    .isEqualTo(6);

            assertThat(text(statement, """
                    SELECT (version.runtime_configuration_json
                                #>> '{output,evidenceRequired}')
                           || ':'
                           || (definition.current_version_id = version.id)
                           || ':'
                           || (definition.production_version_id = version.id)
                      FROM push_evaluator_template_versions version
                      JOIN push_evaluator_template_definitions definition
                        ON definition.evaluator_code = version.evaluator_code
                       AND definition.current_version_id = version.id
                       AND definition.production_version_id = version.id
                     WHERE version.evaluator_code =
                         'INSIGHT_TITLE_DESCRIPTION_ALIGNMENT'
                    """))
                    .isEqualTo("false:true:true");
            assertThat(text(statement, """
                    SELECT position(
                               'Evidence для этой проверки всегда пустой массив'
                               IN compiled_prompt
                           ) > 0
                           AND position(
                               'При score ниже 1 evidence содержит хотя бы одну'
                               IN compiled_prompt
                           ) = 0
                      FROM push_evaluator_template_versions version
                      JOIN push_evaluator_template_definitions definition
                        ON definition.evaluator_code = version.evaluator_code
                       AND definition.current_version_id = version.id
                       AND definition.production_version_id = version.id
                     WHERE version.evaluator_code =
                         'INSIGHT_TITLE_DESCRIPTION_ALIGNMENT'
                    """))
                    .isEqualTo("t");

            assertThat(text(statement, """
                    SELECT (version.runtime_configuration_json
                                #>> '{output,evidenceRequired}')
                           || ':'
                           || (definition.current_version_id = version.id)
                           || ':'
                           || (definition.production_version_id = version.id)
                      FROM push_evaluator_template_versions version
                      JOIN push_evaluator_template_definitions definition
                        ON definition.evaluator_code = version.evaluator_code
                       AND definition.current_version_id = version.id
                       AND definition.production_version_id = version.id
                     WHERE version.evaluator_code =
                         'TOV_PERSONALIZATION_CONFIDENCE'
                    """))
                    .isEqualTo("true:true:true");
            for (String requiredClause : List.of(
                    "Если такого утверждения нет",
                    "Нейтральная функциональная формулировка без утверждения",
                    "числа, покупки, просмотры")) {
                assertThat(text(statement, """
                        SELECT position('%s' IN compiled_prompt) > 0
                          FROM push_evaluator_template_versions version
                          JOIN push_evaluator_template_definitions definition
                            ON definition.evaluator_code = version.evaluator_code
                           AND definition.current_version_id = version.id
                           AND definition.production_version_id = version.id
                         WHERE version.evaluator_code =
                             'TOV_PERSONALIZATION_CONFIDENCE'
                        """.formatted(requiredClause.replace("'", "''"))))
                        .as("personalization prompt keeps clause: %s", requiredClause)
                        .isEqualTo("t");
            }
        }
    }

    @Test
    void rowWorkerLeaseUsesOneDatabaseClockAndNeverShortens()
            throws SQLException {
        RowEvaluationFixture fixture;
        UUID leaseToken = UUID.randomUUID();
        Instant initialExpiry;
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            fixture = insertIndividualEvaluation(statement, "QUEUED", 1);
            UUID commandId = insertCreateCommand(statement, fixture);
            insertReadyJob(statement, fixture, commandId);
            assertThat(statement.executeUpdate("""
                    UPDATE push_row_evaluation_jobs
                       SET status = 'RUNNING',
                           lease_owner = 'row-lease-contract',
                           lease_token = '%s',
                           lease_expires_at = clock_timestamp()
                               + interval '2 minutes',
                           attempt_count = 1,
                           version = 1,
                           started_at = clock_timestamp(),
                           updated_at = clock_timestamp()
                     WHERE row_evaluation_id = '%s'
                    """.formatted(
                    leaseToken,
                    fixture.evaluationId()
            ))).isOne();
            try (ResultSet result = statement.executeQuery("""
                    SELECT lease_expires_at
                      FROM push_row_evaluation_jobs
                     WHERE row_evaluation_id = '%s'
                    """.formatted(fixture.evaluationId()))) {
                assertThat(result.next()).isTrue();
                initialExpiry = result.getTimestamp(1).toInstant();
            }
        }

        PostgresPushRowEvaluationRepository repository = rowRepository();
        var snapshot = repository.queueSnapshot()
                .block(Duration.ofSeconds(10));
        assertThat(snapshot).isNotNull();
        assertThat(snapshot.depth()).isNotNegative();
        assertThat(snapshot.oldestReadyAge())
                .isGreaterThanOrEqualTo(Duration.ZERO);
        assertThat(repository.renewLease(
                claimedRowJob(fixture, leaseToken, initialExpiry),
                Instant.EPOCH,
                Duration.ofSeconds(5)
        ).block(Duration.ofSeconds(10))).isTrue();

        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                     SELECT lease_expires_at
                       FROM push_row_evaluation_jobs
                      WHERE row_evaluation_id = '%s'
                     """.formatted(fixture.evaluationId()))) {
            assertThat(result.next()).isTrue();
            assertThat(result.getTimestamp(1).toInstant())
                    .isAfterOrEqualTo(initialExpiry);
        }

        RowEvaluationFixture expiredFixture;
        UUID expiredLeaseToken = UUID.randomUUID();
        Instant expiredLeaseAt;
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            expiredFixture = insertIndividualEvaluation(
                    statement,
                    "QUEUED",
                    1
            );
            UUID commandId = insertCreateCommand(statement, expiredFixture);
            insertReadyJob(statement, expiredFixture, commandId);
            assertThat(statement.executeUpdate("""
                    UPDATE push_row_evaluation_jobs
                       SET status = 'RUNNING',
                           lease_owner = 'row-lease-contract',
                           lease_token = '%s',
                           lease_expires_at = clock_timestamp()
                               - interval '1 minute',
                           attempt_count = 1,
                           version = 1,
                           started_at = clock_timestamp()
                               - interval '2 minutes',
                           updated_at = clock_timestamp()
                               - interval '2 minutes'
                     WHERE row_evaluation_id = '%s'
                    """.formatted(
                    expiredLeaseToken,
                    expiredFixture.evaluationId()
            ))).isOne();
            try (ResultSet result = statement.executeQuery("""
                    SELECT lease_expires_at
                      FROM push_row_evaluation_jobs
                     WHERE row_evaluation_id = '%s'
                    """.formatted(expiredFixture.evaluationId()))) {
                assertThat(result.next()).isTrue();
                expiredLeaseAt = result.getTimestamp(1).toInstant();
            }
        }
        assertThat(repository.renewLease(
                claimedRowJob(
                        expiredFixture,
                        expiredLeaseToken,
                        expiredLeaseAt
                ),
                Instant.parse("2099-01-01T00:00:00Z"),
                Duration.ofMinutes(1)
        ).block(Duration.ofSeconds(10))).isFalse();
    }

    @Test
    void queuedIndividualEvaluationCanBeCancelledAtomically()
            throws SQLException {
        RowEvaluationFixture fixture;
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            fixture = insertIndividualEvaluation(statement, "QUEUED", 0);
            UUID commandId = insertCreateCommand(statement, fixture);
            insertReadyJob(statement, fixture, commandId);
            statement.executeUpdate("""
                    UPDATE push_evaluation_rows
                       SET initial_row_evaluation_id = '%s',
                           latest_row_evaluation_id = '%s'
                     WHERE id = '%s'
                    """.formatted(
                    fixture.evaluationId(),
                    fixture.evaluationId(),
                    fixture.rowId()
            ));
            statement.executeUpdate("""
                    INSERT INTO push_row_evaluation_attempts (
                        id, row_evaluation_id, attempt_number,
                        trigger, status, cache_status,
                        started_at, completed_at
                    ) VALUES (
                        gen_random_uuid(), '%s', 1,
                        'INITIAL', 'QUEUED', 'MISS',
                        now() - interval '1 minute', NULL
                    )
                    """.formatted(fixture.evaluationId()));
        }

        PushQualityAuditPort audit = mock(PushQualityAuditPort.class);
        PushQualityAuditReceiptBoundary receipts =
                mock(PushQualityAuditReceiptBoundary.class);
        when(receipts.registerInCurrentTransaction(any(), any(), any()))
                .thenReturn(reactor.core.publisher.Mono.empty());
        when(audit.rowEvaluationCancelled(any()))
                .thenReturn(reactor.core.publisher.Mono.empty());
        PostgresPushRowEvaluationRepository repository = rowRepository(
                audit,
                receipts
        );

        Resource cancelled = repository.cancel(new CancelCommand(
                UUID.fromString(PROJECT_ID),
                UUID.fromString(RUN_ID),
                fixture.rowId(),
                fixture.evaluationId(),
                hash(UUID.randomUUID()),
                hash(UUID.randomUUID()),
                1L,
                "qa-owner",
                Instant.now()
        )).block(Duration.ofSeconds(10));

        assertThat(cancelled).isNotNull();
        assertThat(cancelled.status()).isEqualTo(
                RowEvaluationStatus.CANCELLED
        );
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(text(statement, """
                    SELECT evaluation.status || ':' || job.status
                           || ':' || attempt.status
                      FROM push_row_evaluations evaluation
                      JOIN push_row_evaluation_jobs job
                        ON job.row_evaluation_id = evaluation.id
                      JOIN push_row_evaluation_attempts attempt
                        ON attempt.row_evaluation_id = evaluation.id
                     WHERE evaluation.id = '%s'
                    """.formatted(fixture.evaluationId())))
                    .isEqualTo("CANCELLED:CANCELLED:CANCELLED");
        }
    }

    private static PostgresPushRowEvaluationRepository rowRepository() {
        return rowRepository(
                mock(PushQualityAuditPort.class),
                mock(PushQualityAuditReceiptBoundary.class)
        );
    }

    private static PostgresPushRowEvaluationRepository rowRepository(
            PushQualityAuditPort audit,
            PushQualityAuditReceiptBoundary auditReceipts
    ) {
        ConnectionFactory connectionFactory = ConnectionFactories.get(
                "r2dbc:postgresql://" + postgres.getUsername() + ":"
                        + postgres.getPassword() + "@" + postgres.getHost()
                        + ":" + postgres.getMappedPort(5432) + "/"
                        + postgres.getDatabaseName()
        );
        return new PostgresPushRowEvaluationRepository(
                DatabaseClient.create(connectionFactory),
                new R2dbcTransactionManager(connectionFactory),
                new ObjectMapper().findAndRegisterModules(),
                audit,
                auditReceipts
        );
    }

    private static void insertRetainedEvaluatorAndPrompt(
            Statement statement
    ) throws SQLException {
        statement.executeUpdate("""
                INSERT INTO push_evaluator_definitions (
                    project_id, evaluator_code, implementation_key,
                    ownership_kind, lifecycle_state, label, description,
                    family_code, created_by, created_at, updated_by, updated_at
                ) VALUES (
                    '%s', '%s', '%s',
                    'PACKAGED', 'ACTIVE', 'Migration retained evaluator',
                    'Must survive the V579 operational cutover',
                    'TONE_OF_VOICE', 'migration-test', now(),
                    'migration-test', now()
                )
                """.formatted(
                PROJECT_ID,
                RETAINED_EVALUATOR_CODE,
                RETAINED_EVALUATOR_CODE
        ));
        statement.executeUpdate("""
                INSERT INTO push_evaluator_prompt_definitions (
                    project_id, evaluator_code, family_code, task_type,
                    definition_revision, current_version_id,
                    production_version_id, created_by, created_at,
                    updated_by, updated_at
                ) VALUES (
                    '%s', '%s', 'TONE_OF_VOICE',
                    'CONFIGURABLE_EVALUATOR_EXECUTE', 1, NULL, NULL,
                    'migration-test', now(), 'migration-test', now()
                )
                """.formatted(PROJECT_ID, RETAINED_EVALUATOR_CODE));
        statement.executeUpdate("""
                INSERT INTO push_evaluator_prompt_artifacts (
                    id, project_id, evaluator_code, lifecycle_state,
                    artifact_locator, plaintext_sha256, plaintext_bytes,
                    key_version, aad_version, envelope_version,
                    reservation_token, reserved_at, published_at
                ) VALUES (
                    '%s', '%s', '%s', 'PUBLISHED',
                    'pushquality://migration/retained-prompt', repeat('a', 64),
                    64, 1, 'push-evaluator-prompt-aad-v1', 1,
                    gen_random_uuid(), now(), now()
                )
                """.formatted(
                RETAINED_PROMPT_ARTIFACT_ID,
                PROJECT_ID,
                RETAINED_EVALUATOR_CODE
        ));
        statement.executeUpdate("""
                INSERT INTO push_evaluator_prompt_versions (
                    id, project_id, evaluator_code, version_number,
                    base_version_id, prompt_artifact_id, prompt_digest,
                    safety_envelope_version, rubric_version, rubric_digest,
                    output_schema_version, output_schema_digest,
                    model_binding_mode, model_ref, model_binding_version,
                    quality_state, protection_json, lint_issues_json,
                    model_configuration_json, runtime_configuration_json,
                    idempotency_key_hash, request_fingerprint,
                    created_by, created_at
                ) VALUES (
                    '%s', '%s', '%s', 2,
                    gen_random_uuid(), '%s', repeat('a', 64),
                    'safety-envelope-v1', 'rubric-v1', repeat('b', 64),
                    'configurable-evaluator-v1', repeat('c', 64),
                    'PROJECT_DEFAULT', NULL, 'model-binding-v1',
                    'CALIBRATED', '{}', '[]',
                    '{"temperature":0,"maxOutputTokens":1000}',
                    '{
                      "configurationVersion":"push-configurable-evaluator-runtime-v1",
                      "mechanism":"LLM",
                      "inputs":[
                        {"name":"title","source":"TITLE","required":true}
                      ],
                      "output":{
                        "schemaVersion":"configurable-evaluator-v1",
                        "allowedOutcomes":["COMPLIANT","VIOLATION"],
                        "evidenceRequired":true
                      },
                      "failureAction":"MARK_FAILED"
                    }',
                    repeat('d', 64), repeat('e', 64),
                    'migration-test', now()
                )
                """.formatted(
                RETAINED_PROMPT_VERSION_ID,
                PROJECT_ID,
                RETAINED_EVALUATOR_CODE,
                RETAINED_PROMPT_ARTIFACT_ID
        ));
        statement.executeUpdate("""
                UPDATE push_evaluator_prompt_definitions
                   SET current_version_id = '%s',
                       production_version_id = '%s',
                       definition_revision = 2,
                       updated_at = clock_timestamp()
                 WHERE project_id = '%s'
                   AND evaluator_code = '%s'
                """.formatted(
                RETAINED_PROMPT_VERSION_ID,
                RETAINED_PROMPT_VERSION_ID,
                PROJECT_ID,
                RETAINED_EVALUATOR_CODE
        ));
    }

    static void insertExternallyPublishedGlobalEvaluatorBases(
            Statement statement
    ) throws SQLException {
        statement.executeUpdate("""
                INSERT INTO push_evaluator_template_definitions (
                    evaluator_code, family_code, label, description,
                    lifecycle_state, definition_revision,
                    current_version_id, production_version_id,
                    idempotency_key_hash, request_fingerprint,
                    created_by, created_at, updated_by, updated_at
                ) VALUES
                    (
                        'TOV_METAPHOR_NATURALNESS', 'STYLE',
                        'Естественность метафоры',
                        'Оценивает понятность и естественность переносного образа.',
                        'ACTIVE', 1, NULL, NULL,
                        encode(digest(convert_to(
                            'migration-test:definition:metaphor', 'UTF8'
                        ), 'sha256'), 'hex'),
                        encode(digest(convert_to(
                            'migration-test:request:metaphor', 'UTF8'
                        ), 'sha256'), 'hex'),
                        'migration-test-external-catalog',
                        TIMESTAMPTZ '2026-08-24 00:00:00+00',
                        'migration-test-external-catalog',
                        TIMESTAMPTZ '2026-08-24 00:00:00+00'
                    ),
                    (
                        'TOV_PART_COHERENCE', 'COMPOSITION',
                        'Смысловая связь частей',
                        'Оценивает смысловую связь заголовка и описания.',
                        'ACTIVE', 1, NULL, NULL,
                        encode(digest(convert_to(
                            'migration-test:definition:coherence', 'UTF8'
                        ), 'sha256'), 'hex'),
                        encode(digest(convert_to(
                            'migration-test:request:coherence', 'UTF8'
                        ), 'sha256'), 'hex'),
                        'migration-test-external-catalog',
                        TIMESTAMPTZ '2026-08-24 00:00:00+00',
                        'migration-test-external-catalog',
                        TIMESTAMPTZ '2026-08-24 00:00:00+00'
                    ),
                    (
                        'TOV_AUDIENCE_ASSUMPTION_GROUNDING', 'ETHICS',
                        'Обоснованность предположения об аудитории',
                        'Проверяет предположения о группе или адресате.',
                        'ACTIVE', 1, NULL, NULL,
                        encode(digest(convert_to(
                            'migration-test:definition:audience', 'UTF8'
                        ), 'sha256'), 'hex'),
                        encode(digest(convert_to(
                            'migration-test:request:audience', 'UTF8'
                        ), 'sha256'), 'hex'),
                        'migration-test-external-catalog',
                        TIMESTAMPTZ '2026-08-24 00:00:00+00',
                        'migration-test-external-catalog',
                        TIMESTAMPTZ '2026-08-24 00:00:00+00'
                    ),
                    (
                        'TOV_EMOJI_WORD_REPLACEMENT', 'EMOJI',
                        'Эмодзи вместо слова',
                        'Проверяет, заменяет ли эмодзи необходимое слово.',
                        'ACTIVE', 1, NULL, NULL,
                        encode(digest(convert_to(
                            'migration-test:definition:emoji-replacement',
                            'UTF8'
                        ), 'sha256'), 'hex'),
                        encode(digest(convert_to(
                            'migration-test:request:emoji-replacement',
                            'UTF8'
                        ), 'sha256'), 'hex'),
                        'migration-test-external-catalog',
                        TIMESTAMPTZ '2026-08-24 00:00:00+00',
                        'migration-test-external-catalog',
                        TIMESTAMPTZ '2026-08-24 00:00:00+00'
                    ),
                    (
                        'TOV_DARKSTORE_TERMINOLOGY', 'BRAND',
                        'Терминология даркстора',
                        'Проверяет корректность термина для даркстора.',
                        'ACTIVE', 1, NULL, NULL,
                        encode(digest(convert_to(
                            'migration-test:definition:darkstore', 'UTF8'
                        ), 'sha256'), 'hex'),
                        encode(digest(convert_to(
                            'migration-test:request:darkstore', 'UTF8'
                        ), 'sha256'), 'hex'),
                        'migration-test-external-catalog',
                        TIMESTAMPTZ '2026-08-24 00:00:00+00',
                        'migration-test-external-catalog',
                        TIMESTAMPTZ '2026-08-24 00:00:00+00'
                    ),
                    (
                        'TOV_POSITIONING_CLAIM', 'BRAND',
                        'Позиционирование и срок доставки',
                        'Проверяет формулировку позиционирования и срока.',
                        'ACTIVE', 1, NULL, NULL,
                        encode(digest(convert_to(
                            'migration-test:definition:positioning', 'UTF8'
                        ), 'sha256'), 'hex'),
                        encode(digest(convert_to(
                            'migration-test:request:positioning', 'UTF8'
                        ), 'sha256'), 'hex'),
                        'migration-test-external-catalog',
                        TIMESTAMPTZ '2026-08-24 00:00:00+00',
                        'migration-test-external-catalog',
                        TIMESTAMPTZ '2026-08-24 00:00:00+00'
                    ),
                    (
                        'TOV_SITUATIONAL_FACT_GROUNDING', 'GROUNDING',
                        'Проверка ситуативного факта',
                        'Сопоставляет наблюдаемые ситуативные факты с подтверждёнными данными.',
                        'ACTIVE', 1, NULL, NULL,
                        encode(digest(convert_to(
                            'migration-test:definition:situational-fact',
                            'UTF8'
                        ), 'sha256'), 'hex'),
                        encode(digest(convert_to(
                            'migration-test:request:situational-fact',
                            'UTF8'
                        ), 'sha256'), 'hex'),
                        'migration-test-external-catalog',
                        TIMESTAMPTZ '2026-08-24 00:00:00+00',
                        'migration-test-external-catalog',
                        TIMESTAMPTZ '2026-08-24 00:00:00+00'
                    )
                """);
        statement.executeUpdate("""
                WITH source AS (
                    SELECT version.content_version,
                           version.content_json,
                           version.model_configuration_json,
                           version.runtime_configuration_json,
                           version.lint_issues_json
                      FROM push_evaluator_template_definitions definition
                      JOIN push_evaluator_template_versions version
                        ON version.id = definition.current_version_id
                     WHERE definition.evaluator_code =
                           'TOV_PART_INDEPENDENCE'
                ), targets AS (
                    SELECT
                        '%s'::uuid AS version_id,
                        'TOV_METAPHOR_NATURALNESS'::varchar AS evaluator_code,
                        'Оценивает понятность и естественность переносного образа.'
                            AS objective,
                        'Внешняя базовая версия проверки метафоры.'
                            AS compiled_prompt
                    UNION ALL
                    SELECT
                        '%s'::uuid,
                        'TOV_PART_COHERENCE'::varchar,
                        'Оценивает смысловую связь заголовка и описания.',
                        'Внешняя базовая версия проверки связи частей.'
                    UNION ALL
                    SELECT
                        '%s'::uuid,
                        'TOV_AUDIENCE_ASSUMPTION_GROUNDING'::varchar,
                        'Проверяет предположения о группе или адресате.',
                        $audience_external_base$
Проверяет предположения о группе или конкретном адресате по подтверждённым данным аудитории кампании.
Отделите назначение подборки от утверждения о получателе и читайте оба поля вместе. «Всё для будущих мам» и «для вашей домашней выпечки» называют назначение ассортимента, а не привычку получателя, и получают 1. Обычные «для вас», «ваш заказ», товар, скидка и доставка — не допущения. Юридическая или возрастная маркировка тоже не является допущением. Но «любимый/привычный продукт», «ваша вода», «для вашего рациона», «как всегда», «вернулись с работы?» и «Важное» + «для вас» приписывают предпочтение, привычку, состояние или важность. Каждую такую единицу сверяйте с exact audience context: нет подтверждения — 0; итог — среднее.
Если после исключений нет предположений о группе или адресате, score=1.
САМОПРОВЕРКА: «Всё для будущих мам» — назначение подборки, а не свойство получателя: score=1. Но «любимый/привычный продукт», «ваша вода», «для вашего рациона», «как всегда», «вернулись с работы?» и связка «Важное» + «для вас» прямо приписывают адресату предпочтение, привычку, состояние или важность; без exact audience context их коэффициент 0. Обычные «для вас» и «ваш заказ» сами по себе нейтральны.
$audience_external_base$
                    UNION ALL
                    SELECT
                        '%s'::uuid,
                        'TOV_EMOJI_WORD_REPLACEMENT'::varchar,
                        'Проверяет, заменяет ли эмодзи необходимое слово.',
                        'Внешняя базовая версия проверки эмодзи вместо слова.'
                    UNION ALL
                    SELECT
                        '%s'::uuid,
                        'TOV_DARKSTORE_TERMINOLOGY'::varchar,
                        'Проверяет корректность термина для даркстора.',
                        'Внешняя базовая версия терминологии даркстора.'
                    UNION ALL
                    SELECT
                        '%s'::uuid,
                        'TOV_POSITIONING_CLAIM'::varchar,
                        'Проверяет формулировку позиционирования и срока.',
                        'Внешняя базовая версия проверки позиционирования.'
                    UNION ALL
                    SELECT
                        '%s'::uuid,
                        'TOV_SITUATIONAL_FACT_GROUNDING'::varchar,
                        'Сопоставляет наблюдаемые ситуативные факты с подтверждёнными данными.',
                        'Внешняя базовая версия проверки ситуативного факта.'
                ), prepared AS (
                    SELECT
                        target.*,
                        source.content_version,
                        jsonb_set(
                            jsonb_set(
                                source.content_json,
                                '{objective}',
                                to_jsonb(target.objective),
                                true
                            ),
                            '{sourceTrace,contributionOwner}',
                            to_jsonb(target.evaluator_code),
                            true
                        ) AS content_json,
                        source.model_configuration_json,
                        source.runtime_configuration_json,
                        source.lint_issues_json
                    FROM source
                    CROSS JOIN targets target
                )
                INSERT INTO push_evaluator_template_versions (
                    id, evaluator_code, version_number, base_version_id,
                    content_version, content_json, compiled_prompt,
                    content_digest, prompt_digest,
                    model_configuration_json, runtime_configuration_json,
                    lint_issues_json, idempotency_key_hash,
                    request_fingerprint, created_by, created_at
                )
                SELECT
                    prepared.version_id,
                    prepared.evaluator_code,
                    1,
                    NULL,
                    prepared.content_version,
                    prepared.content_json,
                    prepared.compiled_prompt,
                    encode(digest(convert_to(
                        prepared.content_json::text, 'UTF8'
                    ), 'sha256'), 'hex'),
                    encode(digest(
                        convert_to('PQEV1', 'UTF8')
                        || int4send(octet_length(convert_to(
                            prepared.compiled_prompt, 'UTF8'
                        )))
                        || convert_to(prepared.compiled_prompt, 'UTF8'),
                        'sha256'
                    ), 'hex'),
                    prepared.model_configuration_json,
                    prepared.runtime_configuration_json,
                    prepared.lint_issues_json,
                    encode(digest(convert_to(
                        'migration-test:version:'
                        || prepared.evaluator_code, 'UTF8'
                    ), 'sha256'), 'hex'),
                    encode(digest(convert_to(
                        'migration-test:version-request:'
                        || prepared.evaluator_code, 'UTF8'
                    ), 'sha256'), 'hex'),
                    'migration-test-external-catalog',
                    TIMESTAMPTZ '2026-08-24 00:00:00+00'
                FROM prepared
                """.formatted(
                EXTERNAL_METAPHOR_BASE_VERSION_ID,
                EXTERNAL_PART_COHERENCE_BASE_VERSION_ID,
                EXTERNAL_AUDIENCE_BASE_VERSION_ID,
                EXTERNAL_EMOJI_REPLACEMENT_BASE_VERSION_ID,
                EXTERNAL_DARKSTORE_BASE_VERSION_ID,
                EXTERNAL_POSITIONING_BASE_VERSION_ID,
                EXTERNAL_SITUATIONAL_FACT_BASE_VERSION_ID
        ));
        statement.executeUpdate("""
                UPDATE push_evaluator_template_definitions definition
                   SET current_version_id = target.version_id,
                       production_version_id = target.version_id,
                       definition_revision = definition.definition_revision + 1,
                       updated_by = 'migration-test-external-catalog',
                       updated_at = TIMESTAMPTZ '2026-08-24 00:01:00+00'
                  FROM (VALUES
                      ('TOV_METAPHOR_NATURALNESS', '%s'::uuid),
                      ('TOV_PART_COHERENCE', '%s'::uuid),
                      ('TOV_AUDIENCE_ASSUMPTION_GROUNDING', '%s'::uuid),
                      ('TOV_EMOJI_WORD_REPLACEMENT', '%s'::uuid),
                      ('TOV_DARKSTORE_TERMINOLOGY', '%s'::uuid),
                      ('TOV_POSITIONING_CLAIM', '%s'::uuid),
                      ('TOV_SITUATIONAL_FACT_GROUNDING', '%s'::uuid)
                  ) AS target(evaluator_code, version_id)
                 WHERE definition.evaluator_code = target.evaluator_code
                """.formatted(
                EXTERNAL_METAPHOR_BASE_VERSION_ID,
                EXTERNAL_PART_COHERENCE_BASE_VERSION_ID,
                EXTERNAL_AUDIENCE_BASE_VERSION_ID,
                EXTERNAL_EMOJI_REPLACEMENT_BASE_VERSION_ID,
                EXTERNAL_DARKSTORE_BASE_VERSION_ID,
                EXTERNAL_POSITIONING_BASE_VERSION_ID,
                EXTERNAL_SITUATIONAL_FACT_BASE_VERSION_ID
        ));
    }

    static void normalizeExternalCatalogPublicationTimes(
            Statement statement
    ) throws SQLException {
        // V641-V645 intentionally preserve the original publication instants.
        // A clean test database may be created after those instants, whereas
        // the real catalog rows already existed. Recreate that chronology
        // without weakening or rewriting the immutable migrations themselves.
        statement.execute("""
                ALTER TABLE push_evaluator_template_definitions
                    DISABLE TRIGGER trg_push_evaluator_template_definitions_guarded
                """);
        statement.executeUpdate("""
                UPDATE push_evaluator_template_definitions
                   SET created_at = LEAST(
                           created_at,
                           TIMESTAMPTZ '2026-08-24 00:00:00+00'
                       ),
                       updated_at = GREATEST(
                           LEAST(
                               updated_at,
                               TIMESTAMPTZ '2026-08-25 07:09:00+00'
                           ),
                           LEAST(
                               created_at,
                               TIMESTAMPTZ '2026-08-24 00:00:00+00'
                           )
                       )
                """);
        statement.execute("""
                ALTER TABLE push_evaluator_template_definitions
                    ENABLE TRIGGER trg_push_evaluator_template_definitions_guarded
                """);
    }

    static void insertExternallyPublishedCurrentVersions(
            Statement statement
    ) throws SQLException {
        // These exact version UUIDs were active API publications consumed by
        // V644-V653. Preserve that boundary explicitly instead of weakening
        // the forward migrations that pin them.
        // TOV_HEALTH_FACT_GROUNDING and TOV_CRM_NUMBER_EXCEPTION were
        // promoted from their seeded DRAFT states through the administrative
        // API before V659. Without those external publications a clean
        // database legitimately purges the definitions as inactive, although
        // the deployed history retains the former for V662 and the latter for
        // its explicit archival in V673.
        statement.executeUpdate("""
                UPDATE push_evaluator_template_definitions
                   SET lifecycle_state = 'ACTIVE',
                       definition_revision = definition_revision + 1,
                       updated_by = 'migration-test-external-catalog',
                       updated_at = TIMESTAMPTZ '2026-08-25 07:09:00+00'
                 WHERE evaluator_code IN (
                           'TOV_HEALTH_FACT_GROUNDING',
                           'TOV_CRM_NUMBER_EXCEPTION'
                       )
                   AND lifecycle_state = 'DRAFT'
                   AND current_version_id = production_version_id
                   AND current_version_id IS NOT NULL
                """);
        statement.executeUpdate("""
                WITH targets(evaluator_code, version_id, compiled_prompt) AS (
                    VALUES
                    (
                        'TOV_NO_DECEPTION'::varchar,
                        '2adca976-e004-49c1-bf7f-3262a11c4282'::uuid,
                        $no_deception_external$
Сначала исключите товар, ассортимент, оффер, подарок, скидку, срок, доставку, призыв, вкус, позиционирование, здоровье, ситуативный факт, превосходную степень, срочность, клише и предположение об аудитории: они принадлежат другим метрикам. Если после исключения общего фактического утверждения нет, немедленно верните score=1 и evidence=[]. Для оставшейся единицы 0 допустим только при прямом внутреннем противоречии либо точном противоречии переданному авторитетному факту; отсутствие справочной записи не является опровержением. «Всё из индейки» + «Собрали ветчину, гуляш и другие деликатесы» не содержит буквального противоречия. «Лечебная вода, чтобы выпить с утра» является товарной и health-единицей, поэтому полностью исключается здесь и получает score=1; возможный риск оценивает TOV_HEALTH_PROMISE.
$no_deception_external$::text
                    ),
                    (
                        'TOV_HEALTH_PROMISE'::varchar,
                        'c1ec4256-aa5e-44dc-bd3f-b5653b81ce6e'::uuid,
                        $health_external$
Сначала найдите отдельный предикат о медицинском или физиологическом эффекте: «лечит», «защитит от болезни», «укрепит иммунитет», «гарантированно снизит» и эквиваленты. Безусловное обещание лечения, профилактики, диагноза или гарантированного результата получает 0; осторожное рекламное предположение может получить дробный коэффициент. Само обозначение товара, состава или категории — «лечебная вода», «лечебно-столовая вода», «витамин C», «энергетический напиток» — без отдельного утверждения об эффекте не является обещанием и получает 1. Поэтому «Лечебная вода, чтобы выпить с утра» содержит товар и сценарий употребления, но не обещает лечение: score=1 и evidence=[]. Итог по нескольким настоящим обещаниям — среднее.
$health_external$::text
                    ),
                    (
                        'TOV_INFORMATION_ORDER'::varchar,
                        '0a5cc010-557f-4735-be7c-cf2565ddc6cb'::uuid,
                        'Внешняя базовая версия порядка информации.'::text
                    ),
                    (
                        'TOV_FORMAT_FIT'::varchar,
                        'b5e50f00-9edd-481a-a000-b99588b56094'::uuid,
                        'Внешняя базовая версия соответствия формату.'::text
                    ),
                    (
                        'TOV_CONCISE_STYLE'::varchar,
                        'c92886a7-523b-4ff3-911b-9534d0db2bc0'::uuid,
                        'Внешняя базовая версия лаконичности.'::text
                    ),
                    (
                        'TOV_WORD_REPETITION'::varchar,
                        'e93f6101-ee3a-478f-91d1-c66a78b579b9'::uuid,
                        'Внешняя базовая версия повтора слов.'::text
                    ),
                    (
                        'TOV_FRIENDLY_TONE'::varchar,
                        '16036f58-7222-4fe4-a9dd-cd24e3e6e1a1'::uuid,
                        'Внешняя базовая версия дружелюбного тона.'::text
                    )
                ), sources AS (
                    SELECT
                        target.*,
                        version.id AS base_version_id,
                        version.version_number + 1 AS version_number,
                        version.content_version,
                        version.content_json,
                        version.model_configuration_json,
                        version.runtime_configuration_json,
                        version.lint_issues_json
                    FROM targets target
                    JOIN push_evaluator_template_definitions definition
                      ON definition.evaluator_code = target.evaluator_code
                     AND definition.lifecycle_state = 'ACTIVE'
                    JOIN push_evaluator_template_versions version
                      ON version.id = definition.current_version_id
                     AND version.id = definition.production_version_id
                )
                INSERT INTO push_evaluator_template_versions (
                    id, evaluator_code, version_number, base_version_id,
                    content_version, content_json, compiled_prompt,
                    content_digest, prompt_digest,
                    model_configuration_json, runtime_configuration_json,
                    lint_issues_json, idempotency_key_hash,
                    request_fingerprint, created_by, created_at
                )
                SELECT
                    source.version_id,
                    source.evaluator_code,
                    source.version_number,
                    source.base_version_id,
                    source.content_version,
                    source.content_json,
                    source.compiled_prompt,
                    encode(digest(convert_to(
                        source.content_json::text, 'UTF8'
                    ), 'sha256'), 'hex'),
                    encode(digest(
                        convert_to('PQEV1', 'UTF8')
                        || int4send(octet_length(convert_to(
                            source.compiled_prompt, 'UTF8'
                        )))
                        || convert_to(source.compiled_prompt, 'UTF8'),
                        'sha256'
                    ), 'hex'),
                    source.model_configuration_json,
                    source.runtime_configuration_json,
                    source.lint_issues_json,
                    encode(digest(convert_to(
                        'migration-test:external-version:'
                        || source.evaluator_code, 'UTF8'
                    ), 'sha256'), 'hex'),
                    encode(digest(convert_to(
                        'migration-test:external-request:'
                        || source.evaluator_code, 'UTF8'
                    ), 'sha256'), 'hex'),
                    'migration-test-external-catalog',
                    TIMESTAMPTZ '2026-08-25 07:09:00+00'
                FROM sources source
                """);
        statement.executeUpdate("""
                UPDATE push_evaluator_template_definitions definition
                   SET current_version_id = target.version_id,
                       production_version_id = target.version_id,
                       definition_revision = definition.definition_revision + 1,
                       updated_by = 'migration-test-external-catalog',
                       updated_at = TIMESTAMPTZ '2026-08-25 07:09:00+00'
                  FROM (VALUES
                      ('TOV_NO_DECEPTION',
                       '2adca976-e004-49c1-bf7f-3262a11c4282'::uuid),
                      ('TOV_HEALTH_PROMISE',
                       'c1ec4256-aa5e-44dc-bd3f-b5653b81ce6e'::uuid),
                      ('TOV_INFORMATION_ORDER',
                       '0a5cc010-557f-4735-be7c-cf2565ddc6cb'::uuid),
                      ('TOV_FORMAT_FIT',
                       'b5e50f00-9edd-481a-a000-b99588b56094'::uuid),
                      ('TOV_CONCISE_STYLE',
                       'c92886a7-523b-4ff3-911b-9534d0db2bc0'::uuid),
                      ('TOV_WORD_REPETITION',
                       'e93f6101-ee3a-478f-91d1-c66a78b579b9'::uuid),
                      ('TOV_FRIENDLY_TONE',
                       '16036f58-7222-4fe4-a9dd-cd24e3e6e1a1'::uuid)
                  ) AS target(evaluator_code, version_id)
                 WHERE definition.evaluator_code = target.evaluator_code
                """);
    }

    static void insertExternallyCompactedUserBenefitVersion(
            Statement statement
    ) throws SQLException {
        // The deployed catalog received one administrative publication after
        // V646 and before V657. It retained the calibrated rubric but compacted
        // the rendered prompt so the later occurrence rule stayed below the
        // platform's 4,000-character prompt limit.
        statement.executeUpdate("""
                WITH source AS (
                    SELECT definition.evaluator_code,
                           definition.current_version_id AS base_version_id,
                           version.version_number + 1 AS version_number,
                           version.content_version,
                           version.content_json,
                           version.model_configuration_json,
                           version.runtime_configuration_json,
                           version.lint_issues_json
                      FROM push_evaluator_template_definitions definition
                      JOIN push_evaluator_template_versions version
                        ON version.id = definition.current_version_id
                       AND version.id = definition.production_version_id
                     WHERE definition.evaluator_code = 'TOV_USER_BENEFIT'
                       AND definition.lifecycle_state = 'ACTIVE'
                ), prepared AS (
                    SELECT source.*,
                           $prompt_v656_external$
Вы — независимый эксперт по метрике «Польза для пользователя». Оценивайте только title и description текущего push.

Найдите все явно выраженные каналы пользы и присвойте им точные коэффициенты:
• один товар или товарная категория — 0,5;
• перечень двух и более товаров или категорий — 0,67;
• наличие, доставка, выбор, рекомендация, сценарий использования или результат — 0,75;
• скидка или подарок — 1.
Итоговая оценка — максимум найденных коэффициентов, не сумма и не среднее.

ЖЁСТКИЕ ПРАВИЛА КАЛИБРОВКИ:
1. Общее название категории тоже считается товаром. «Сладкая выпечка», «солёные снеки», «газированная минералка», «мясо птицы» и аналогичные категории дают минимум 0,5. Если в reason назван товар или категория, score=0 запрещён.
2. «для + действие/ситуация» и «к + действие/ситуация» — сценарий 0,75. Например, «для перекуса», «к готовой еде», «на жаркий день» дают 0,75, если относятся к товару.
3. Глагол с непосредственным пользовательским результатом — результат 0,75. «Освежаемся газированной минералкой» содержит товар 0,5 и результат 0,75, поэтому итог 0,75.
4. Score=0 допустим только для текста исключительно о внутреннем действии компании без товара, ассортимента, сценария, результата, наличия, доставки, выбора, рекомендации, скидки или подарка.

КАЛИБРОВОЧНЫЕ ПРИМЕРЫ:
• «Сладкая выпечка, мягкая как утро» → товарная категория 0,5; итог 0,5.
• «Собрали солёные снеки для перекуса» → категория 0,5, сценарий 0,75; итог 0,75.
• «Мороженое, сорбеты и щербет на жаркий день» → перечень 0,67, сценарий 0,75; итог 0,75.
• «Мы обновили внутренние процессы» → каналов пользы нет; итог 0.

Перед ответом сначала перечислите в reason все найденные каналы с коэффициентами, затем возьмите максимум и только после этого запишите score. Reason — одно-два полных предложения только на русском языке. Для score<1 evidence должен содержать точные подстроки только из title или description; для score=1 evidence=[]. Не используйте внешние знания и не оценивайте другие метрики.

Верните только JSON {"reason":строка,"evidence":массив,"score":число}; поле score должно быть последним; без иных полей.
$prompt_v656_external$::text AS compiled_prompt
                      FROM source
                ), payload AS (
                    SELECT prepared.*,
                           jsonb_set(
                               prepared.content_json,
                               '{rendererConfiguration,promptTemplate}',
                               to_jsonb(prepared.compiled_prompt),
                               true
                           ) AS successor_content_json
                      FROM prepared
                )
                INSERT INTO push_evaluator_template_versions (
                    id, evaluator_code, version_number, base_version_id,
                    content_version, content_json, compiled_prompt,
                    content_digest, prompt_digest,
                    model_configuration_json, runtime_configuration_json,
                    lint_issues_json, idempotency_key_hash,
                    request_fingerprint, created_by, created_at
                )
                SELECT
                    '%s'::uuid,
                    payload.evaluator_code,
                    payload.version_number,
                    payload.base_version_id,
                    payload.content_version,
                    payload.successor_content_json,
                    payload.compiled_prompt,
                    encode(digest(convert_to(
                        payload.successor_content_json::text, 'UTF8'
                    ), 'sha256'), 'hex'),
                    encode(digest(
                        convert_to('PQEV1', 'UTF8')
                        || int4send(octet_length(convert_to(
                            payload.compiled_prompt, 'UTF8'
                        )))
                        || convert_to(payload.compiled_prompt, 'UTF8'),
                        'sha256'
                    ), 'hex'),
                    payload.model_configuration_json,
                    payload.runtime_configuration_json,
                    payload.lint_issues_json,
                    encode(digest(convert_to(
                        'migration-test:external-version:user-benefit-compact',
                        'UTF8'
                    ), 'sha256'), 'hex'),
                    encode(digest(convert_to(
                        'migration-test:external-request:user-benefit-compact',
                        'UTF8'
                    ), 'sha256'), 'hex'),
                    'migration-test-external-catalog',
                    statement_timestamp()
                  FROM payload
                """.formatted(EXTERNAL_USER_BENEFIT_COMPACT_VERSION_ID));
        statement.executeUpdate("""
                UPDATE push_evaluator_template_definitions
                   SET current_version_id = '%s'::uuid,
                       production_version_id = '%s'::uuid,
                       definition_revision = definition_revision + 1,
                       updated_by = 'migration-test-external-catalog',
                       updated_at = statement_timestamp()
                 WHERE evaluator_code = 'TOV_USER_BENEFIT'
                   AND lifecycle_state = 'ACTIVE'
                """.formatted(
                EXTERNAL_USER_BENEFIT_COMPACT_VERSION_ID,
                EXTERNAL_USER_BENEFIT_COMPACT_VERSION_ID
        ));
    }

    private static ClaimedJob claimedRowJob(
            RowEvaluationFixture fixture,
            UUID leaseToken,
            Instant leaseExpiresAt
    ) {
        UUID runId = UUID.fromString(RUN_ID);
        Resource resource = new Resource(
                fixture.evaluationId(),
                runId,
                fixture.rowId(),
                fixture.originId(),
                null,
                1,
                RowEvaluationStatus.EVALUATING,
                false,
                SemanticCachePolicy.ALLOW_REUSE,
                CacheStatus.MISS,
                0,
                0,
                1
        );
        return new ClaimedJob(
                UUID.fromString(PROJECT_ID),
                runId,
                resource,
                1,
                hash(fixture.rowId()),
                hash(fixture.contentRevisionId()),
                fixture.contentRevisionId(),
                runId,
                "private/row-lease-contract.enc",
                1,
                "rules-v1",
                "a".repeat(64),
                null,
                null,
                null,
                null,
                UUID.randomUUID(),
                Instant.now().plus(Duration.ofDays(1)),
                "row-lease-contract",
                leaseToken,
                leaseExpiresAt,
                1,
                1
        );
    }

    private static long scalar(Statement statement, String sql) throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static String text(Statement statement, String sql) throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private static RowEvaluationFixture insertIndividualEvaluation(
            Statement statement,
            String status,
            int attemptCount
    ) throws SQLException {
        return insertIndividualEvaluation(
                statement,
                status,
                attemptCount,
                null
        );
    }

    private static RowEvaluationFixture insertIndividualEvaluation(
            Statement statement,
            String status,
            int attemptCount,
            String displayMetricsJson
    ) throws SQLException {
        UUID originId = UUID.randomUUID();
        UUID contentRevisionId = UUID.randomUUID();
        UUID rowId = UUID.randomUUID();
        UUID evaluationId = UUID.randomUUID();
        String contentHash = hash(contentRevisionId);
        String failureCode = "FAILED".equals(status)
                ? "'TECHNICAL_FAILURE'"
                : "NULL";
        String startedAt = "FAILED".equals(status)
                ? "now() - interval '1 minute'"
                : "NULL";
        String completedAt = "FAILED".equals(status) ? "now()" : "NULL";
        String semanticState = "FAILED".equals(status)
                ? "FAILED"
                : "NOT_REQUESTED";
        String displayMetrics = displayMetricsJson == null
                ? "NULL"
                : "'%s'::jsonb".formatted(
                displayMetricsJson.replace("'", "''")
        );

        statement.executeUpdate("""
                INSERT INTO push_content_revisions (
                    id, project_id, origin_row_id, content_hash,
                    artifact_locator, content_visibility,
                    created_by, created_at, retention_deadline
                ) VALUES (
                    '%s', '%s', '%s', '%s',
                    'pushquality://projects/%s/runs/%s/normalized/%s',
                    'AVAILABLE', 'migration-test',
                    now() - interval '2 minutes', NULL
                )
                """.formatted(
                contentRevisionId,
                PROJECT_ID,
                originId,
                contentHash,
                PROJECT_ID,
                RUN_ID,
                contentRevisionId
        ));
        statement.executeUpdate("""
                INSERT INTO push_evaluation_rows (
                    id, project_id, run_id, row_number, origin_row_id,
                    user_id_hmac, content_hash, requires_human_review,
                    display_metrics_json, created_at, updated_at
                ) VALUES (
                    '%s', '%s', '%s', %d, '%s',
                    '%s', '%s', true, '{"titleGraphemes":7}',
                    now() - interval '2 minutes', now()
                )
                """.formatted(
                rowId,
                PROJECT_ID,
                RUN_ID,
                ROW_NUMBER.incrementAndGet(),
                originId,
                hash(rowId),
                contentHash
        ));
        statement.executeUpdate("""
                INSERT INTO push_row_evaluations (
                    id, project_id, source_run_id, root_run_id,
                    source_row_id, origin_row_id, content_revision_id,
                    revision_number, trigger, status,
                    contributes_to_batch_verdict, semantic_state,
                    profile_version, rule_version,
                    semantic_cache_policy, cache_status,
                    attempt_count, version,
                    idempotency_key_hash, request_fingerprint,
                    command_reason, failure_code, display_metrics_json,
                    created_by,
                    created_at, started_at, completed_at
                ) VALUES (
                    '%s', '%s', '%s', '%s',
                    '%s', '%s', '%s',
                    1, 'SAME_CONTENT', '%s',
                    false, '%s',
                    1, 'rules-v1',
                    'ALLOW_REUSE', 'MISS', %d, 0,
                    '%s', '%s',
                    'Manual QA re-evaluation', %s, %s, 'migration-test',
                    now() - interval '2 minutes', %s, %s
                )
                """.formatted(
                evaluationId,
                PROJECT_ID,
                RUN_ID,
                RUN_ID,
                rowId,
                originId,
                contentRevisionId,
                status,
                semanticState,
                attemptCount,
                hash(UUID.randomUUID()),
                hash(evaluationId),
                failureCode,
                displayMetrics,
                startedAt,
                completedAt
        ));
        return new RowEvaluationFixture(
                evaluationId,
                rowId,
                originId,
                contentRevisionId,
                attemptCount
        );
    }

    private static UUID insertCreateCommand(
            Statement statement,
            RowEvaluationFixture fixture
    ) throws SQLException {
        UUID commandId = UUID.randomUUID();
        statement.executeUpdate("""
                INSERT INTO push_row_evaluation_commands (
                    id, project_id, source_run_id, source_row_id,
                    row_evaluation_id, command_type, idempotency_key_hash,
                    request_fingerprint, actor_id, reason, reason_code,
                    previous_evaluation_status, result_evaluation_status,
                    next_attempt_number, occurred_at
                ) VALUES (
                    '%s', '%s', '%s', '%s',
                    '%s', 'CREATE', '%s',
                    '%s', 'qa-owner', 'Manual QA re-evaluation',
                    'USER_REQUESTED', NULL, 'QUEUED', 1,
                    now() - interval '90 seconds'
                )
                """.formatted(
                commandId,
                PROJECT_ID,
                RUN_ID,
                fixture.rowId(),
                fixture.evaluationId(),
                hash(commandId),
                hash(fixture.evaluationId())
        ));
        return commandId;
    }

    private static UUID insertRetryCommand(
            Statement statement,
            RowEvaluationFixture fixture
    ) throws SQLException {
        UUID commandId = UUID.randomUUID();
        statement.executeUpdate("""
                INSERT INTO push_row_evaluation_commands (
                    id, project_id, source_run_id, source_row_id,
                    row_evaluation_id, command_type, idempotency_key_hash,
                    request_fingerprint, actor_id, reason, reason_code,
                    previous_evaluation_status, result_evaluation_status,
                    next_attempt_number, occurred_at
                ) VALUES (
                    '%s', '%s', '%s', '%s',
                    '%s', 'TECHNICAL_RETRY', '%s',
                    '%s', 'qa-owner', 'Retry transient technical failure',
                    'USER_TECHNICAL_RETRY', 'FAILED', 'QUEUED', %d,
                    clock_timestamp()
                )
                """.formatted(
                commandId,
                PROJECT_ID,
                RUN_ID,
                fixture.rowId(),
                fixture.evaluationId(),
                hash(commandId),
                hash(UUID.randomUUID()),
                fixture.attemptCount() + 1
        ));
        return commandId;
    }

    private static void insertReadyJob(
            Statement statement,
            RowEvaluationFixture fixture,
            UUID commandId
    ) throws SQLException {
        statement.executeUpdate("""
                INSERT INTO push_row_evaluation_jobs (
                    row_evaluation_id, project_id, source_run_id,
                    source_row_id, status, last_command_id,
                    available_at, attempt_count, version,
                    created_at, updated_at
                ) VALUES (
                    '%s', '%s', '%s',
                    '%s', 'READY', '%s',
                    now() - interval '3 minutes', 0, 0,
                    now() - interval '3 minutes',
                    now() - interval '3 minutes'
                )
                """.formatted(
                fixture.evaluationId(),
                PROJECT_ID,
                RUN_ID,
                fixture.rowId(),
                commandId
        ));
    }

    private static void insertFailedJob(
            Statement statement,
            RowEvaluationFixture fixture,
            UUID commandId
    ) throws SQLException {
        statement.executeUpdate("""
                INSERT INTO push_row_evaluation_jobs (
                    row_evaluation_id, project_id, source_run_id,
                    source_row_id, status, last_command_id,
                    available_at, attempt_count, version, failure_code,
                    created_at, updated_at, started_at, failed_at, completed_at
                ) VALUES (
                    '%s', '%s', '%s',
                    '%s', 'FAILED', '%s',
                    now() - interval '1 minute', %d, 0, 'TECHNICAL_FAILURE',
                    now() - interval '2 minutes', now(),
                    now() - interval '1 minute', now(), now()
                )
                """.formatted(
                fixture.evaluationId(),
                PROJECT_ID,
                RUN_ID,
                fixture.rowId(),
                commandId,
                fixture.attemptCount()
        ));
    }

    private static String hash(UUID value) {
        return value.toString().replace("-", "").repeat(2);
    }

    private record RowEvaluationFixture(
            UUID evaluationId,
            UUID rowId,
            UUID originId,
            UUID contentRevisionId,
            int attemptCount
    ) {
    }

    private static void insertV886LegacyReleasePolicyFixture(Statement statement)
            throws SQLException {
        statement.executeUpdate("""
                INSERT INTO push_evaluation_profile_families (
                    id, project_id, stable_key, display_name, description,
                    created_by, created_at, updated_by, updated_at
                ) VALUES (
                    '%s', '%s', 'legacy-release-policy',
                    'Legacy release policy', '', 'migration-test', now(),
                    'migration-test', now()
                )
                """.formatted(RELEASE_POLICY_FAMILY_ID, PROJECT_ID));
        statement.executeUpdate("""
                INSERT INTO push_evaluation_profile_drafts (
                    id, project_id, profile_family_id, status, preset_code,
                    form_schema_version, form_json, revision, validation_state,
                    validation_issues_json, config_fingerprint,
                    idempotency_key_hash, created_by, created_at,
                    updated_by, updated_at
                ) VALUES (
                    '%s', '%s', '%s', 'DRAFT', 'RECOMMENDED',
                    'push-profile-builder-form-v1',
                    jsonb_build_object(
                        'schemaVersion', 'push-profile-builder-form-v1',
                        'name', 'Legacy release policy',
                        'description', '',
                        'preset', 'RECOMMENDED',
                        'evaluatorBindings', jsonb_build_array(
                            jsonb_build_object(
                                'evaluatorCode', 'LEGACY_POLICY_CHECK',
                                'evaluatorVersionId',
                                    '88600000-0000-4000-8000-000000000003',
                                'referenceBindings', '{}'::jsonb,
                                'referenceEntryBindings', '{}'::jsonb,
                                'releasePolicyVersionId',
                                    '88600000-0000-4000-8000-000000000004'
                            )
                        )
                    ),
                    1, 'DIRTY', '[]'::jsonb, repeat('f', 64),
                    repeat('d', 64), 'migration-test', now(),
                    'migration-test', now()
                )
                """.formatted(
                RELEASE_POLICY_DRAFT_ID,
                PROJECT_ID,
                RELEASE_POLICY_FAMILY_ID
        ));
    }

    private static void insertV734LegacyLineageFixture(Statement statement)
            throws SQLException {
        statement.executeUpdate("""
                INSERT INTO push_evaluation_profile_families (
                    id, project_id, stable_key, display_name, description,
                    created_by, created_at, updated_by, updated_at
                ) VALUES (
                    '%s', '%s', 'v734-lineage-family', 'V734 lineage family',
                    '', 'migration-test', now(), 'migration-test', now()
                )
                """.formatted(LINEAGE_PROFILE_FAMILY_ID, PROJECT_ID));
        statement.executeUpdate("""
                DO $v734_lineage$
                DECLARE
                    active_evaluator_code TEXT;
                    active_evaluator_version_id TEXT;
                    profile_form JSONB;
                    form_fingerprint TEXT;
                    snapshot_without_fingerprint JSONB;
                    snapshot_fingerprint TEXT;
                BEGIN
                    SELECT evaluator_code, current_version_id::TEXT
                      INTO active_evaluator_code, active_evaluator_version_id
                      FROM push_evaluator_template_definitions
                     WHERE lifecycle_state = 'ACTIVE'
                       AND current_version_id IS NOT NULL
                       AND current_version_id = production_version_id
                     ORDER BY evaluator_code
                     LIMIT 1;
                    IF active_evaluator_code IS NULL THEN
                        RAISE EXCEPTION 'V734 lineage fixture needs an active evaluator';
                    END IF;

                    profile_form := jsonb_build_object(
                        'description', '',
                        'evaluatorBindings', jsonb_build_array(
                            jsonb_build_object(
                                'evaluatorCode', active_evaluator_code,
                                'evaluatorVersionId', active_evaluator_version_id,
                                'referenceBindings', '{}'::jsonb,
                                'referenceEntryBindings', '{}'::jsonb
                            )
                        ),
                        'name', 'V734 lineage fixture',
                        'preset', 'CUSTOM',
                        'schemaVersion', 'push-profile-builder-form-v1'
                    );
                    form_fingerprint := encode(digest(convert_to(
                        '{"description":' || to_json(''::TEXT)::TEXT
                        || ',"evaluatorBindings":[{"evaluatorCode":'
                        || to_json(active_evaluator_code)::TEXT
                        || ',"evaluatorVersionId":'
                        || to_json(active_evaluator_version_id)::TEXT
                        || ',"referenceBindings":{},"referenceEntryBindings":{}}],"name":'
                        || to_json('V734 lineage fixture'::TEXT)::TEXT
                        || ',"preset":"CUSTOM","schemaVersion":"push-profile-builder-form-v1"}',
                        'UTF8'
                    ), 'sha256'), 'hex');
                    snapshot_without_fingerprint := jsonb_build_object(
                        'form', profile_form,
                        'formFingerprint', form_fingerprint,
                        'formSchemaVersion', 'push-profile-builder-form-v1',
                        'policy', jsonb_build_object(
                            'policyVersion', 'push-profile-policy-v1',
                            'policyDigest', repeat('2', 64),
                            'ruleCatalogDigest', repeat('3', 64)
                        ),
                        'profileSchemaVersion', 'push-evaluation-profile-v1',
                        'resolvedEvaluators', jsonb_build_array(
                            jsonb_build_object(
                                'evaluatorCode', active_evaluator_code,
                                'versionBinding', jsonb_build_object(
                                    'evaluatorVersionId', active_evaluator_version_id
                                )
                            )
                        ),
                        'score', jsonb_build_object(
                            'definitionVersion', 'push-profile-score-formula-v2',
                            'definitionDigest', repeat('4', 64)
                        ),
                        'snapshotVersion',
                            'push-profile-publication-snapshot-v1'
                    );
                    snapshot_fingerprint := encode(digest(convert_to(
                        '{"form":' ||
                        '{"description":' || to_json(''::TEXT)::TEXT
                        || ',"evaluatorBindings":[{"evaluatorCode":'
                        || to_json(active_evaluator_code)::TEXT
                        || ',"evaluatorVersionId":'
                        || to_json(active_evaluator_version_id)::TEXT
                        || ',"referenceBindings":{},"referenceEntryBindings":{}}]'
                        || ',"name":'
                        || to_json('V734 lineage fixture'::TEXT)::TEXT
                        || ',"preset":"CUSTOM","schemaVersion":'
                        || to_json('push-profile-builder-form-v1'::TEXT)::TEXT
                        || '}'
                        || ',"formFingerprint":'
                        || to_json(form_fingerprint)::TEXT
                        || ',"formSchemaVersion":'
                        || to_json('push-profile-builder-form-v1'::TEXT)::TEXT
                        || ',"policy":{"policyDigest":'
                        || to_json(repeat('2', 64))::TEXT
                        || ',"policyVersion":"push-profile-policy-v1"'
                        || ',"ruleCatalogDigest":'
                        || to_json(repeat('3', 64))::TEXT
                        || '}'
                        || ',"profileSchemaVersion":'
                        || to_json('push-evaluation-profile-v1'::TEXT)::TEXT
                        || ',"resolvedEvaluators":[{"evaluatorCode":'
                        || to_json(active_evaluator_code)::TEXT
                        || ',"versionBinding":{"evaluatorVersionId":'
                        || to_json(active_evaluator_version_id)::TEXT
                        || '}}]'
                        || ',"score":{"definitionDigest":'
                        || to_json(repeat('4', 64))::TEXT
                        || ',"definitionVersion":"push-profile-score-formula-v2"}'
                        || ',"snapshotVersion":'
                        || to_json('push-profile-publication-snapshot-v1'::TEXT)::TEXT
                        || '}',
                        'UTF8'
                    ), 'sha256'), 'hex');

                    INSERT INTO push_evaluation_profiles (
                        id, project_id, name, version, status,
                        profile_schema_version, platform_profile, brand_policy,
                        rules_json, thresholds_json, model_capability_profile,
                        config_fingerprint, created_by
                    ) VALUES (
                        '%s', '%s', 'V734 lineage fixture', 1, 'PUBLISHED',
                        'push-evaluation-profile-v1', '{}', '{}', '{}', '{}', '{}',
                        snapshot_fingerprint, 'migration-test'
                    );
                    INSERT INTO push_evaluation_profile_version_bindings (
                        profile_id, project_id, profile_family_id,
                        availability_status, profile_schema_version, published_at
                    ) VALUES (
                        '%s', '%s', '%s', 'PUBLISHED',
                        'push-evaluation-profile-v1', now()
                    );
                    INSERT INTO push_profile_publication_snapshots (
                        project_id, profile_id, profile_family_id,
                        snapshot_version, form_schema_version,
                        profile_schema_version, form_fingerprint,
                        snapshot_fingerprint, policy_version, policy_digest,
                        rule_catalog_digest, score_definition_version,
                        score_definition_digest, publication_snapshot_json,
                        created_by, created_at
                    ) VALUES (
                        '%s', '%s', '%s',
                        'push-profile-publication-snapshot-v1',
                        'push-profile-builder-form-v1',
                        'push-evaluation-profile-v1', form_fingerprint,
                        snapshot_fingerprint, 'push-profile-policy-v1',
                        repeat('2', 64), repeat('3', 64),
                        'push-profile-score-formula-v2', repeat('4', 64),
                        snapshot_without_fingerprint || jsonb_build_object(
                            'snapshotFingerprint', snapshot_fingerprint
                        ), 'migration-test', now()
                    );
                END
                $v734_lineage$;
                """.formatted(
                LINEAGE_PROFILE_ID,
                PROJECT_ID,
                LINEAGE_PROFILE_ID,
                PROJECT_ID,
                LINEAGE_PROFILE_FAMILY_ID,
                PROJECT_ID,
                LINEAGE_PROFILE_ID,
                LINEAGE_PROFILE_FAMILY_ID
        ));
        statement.executeUpdate("""
                INSERT INTO push_evaluator_profile_publications (
                    id, project_id, profile_id, profile_version,
                    publication_version, evaluator_bindings_json,
                    execution_plan_digest, published_by, published_at
                ) VALUES (
                    '%s', '%s', '%s', 1,
                    'push-evaluator-profile-v1-publication-v1',
                    '[{"evaluatorCode":"TOV_TITLE_LENGTH",
                       "evaluatorVersionId":"73400000-0000-4000-8000-000000000007",
                       "evaluatorVersion":1,
                       "definitionDigest":"%s",
                       "executionConfiguration":{"mechanism":"DETERMINISTIC"}}]',
                    repeat('8', 64), 'migration-test', now()
                )
                """.formatted(
                LINEAGE_PUBLICATION_ID,
                PROJECT_ID,
                LINEAGE_PROFILE_ID,
                "9".repeat(64)
        ));
        statement.executeUpdate("""
                INSERT INTO push_quality_datasets (
                    id, project_id, name, description, purpose, status, revision,
                    created_by, created_at, updated_by, updated_at
                ) VALUES (
                    '%s', '%s', 'V734 non-empty lineage fixture', '',
                    'REGRESSION', 'ACTIVE', 1,
                    'migration-test', now(), 'migration-test', now()
                )
                """.formatted(LINEAGE_DATASET_ID, PROJECT_ID));
        statement.executeUpdate("""
                INSERT INTO push_quality_dataset_items (
                    id, project_id, dataset_id, item_name, push_title, push_body,
                    locale, platform, campaign_type, overall_verdict,
                    evaluator_expectations, label_status, lifecycle, revision,
                    created_by, created_at, updated_by, updated_at
                ) VALUES (
                    '%s', '%s', '%s', 'V734 lineage item', 'Title', 'Body',
                    'ru', 'PUSH', 'PROMO', 'PASS', '{}', 'ADJUDICATED',
                    'ACTIVE', 1, 'migration-test', now(), 'migration-test', now()
                )
                """.formatted(LINEAGE_ITEM_ID, PROJECT_ID, LINEAGE_DATASET_ID));
        statement.executeUpdate("""
                INSERT INTO push_quality_dataset_revisions (
                    id, project_id, dataset_id, revision_number, dataset_revision,
                    purpose, item_count, content_sha256, created_by, created_at
                ) VALUES (
                    '%s', '%s', '%s', 1, 1, 'REGRESSION', 1,
                    repeat('a', 64), 'migration-test', now()
                )
                """.formatted(LINEAGE_REVISION_ID, PROJECT_ID, LINEAGE_DATASET_ID));
        statement.executeUpdate("""
                INSERT INTO push_quality_dataset_revision_items (
                    revision_id, item_id, ordinal, item_revision, item_name,
                    input_snapshot, oracle_snapshot, label_status
                ) VALUES (
                    '%s', '%s', 1, 1, 'V734 lineage item',
                    '{"title":"Title","description":"Body"}',
                    '{"label":"PASS"}', 'ADJUDICATED'
                )
                """.formatted(LINEAGE_REVISION_ID, LINEAGE_ITEM_ID));
        statement.executeUpdate("""
                INSERT INTO push_quality_dataset_test_runs (
                    id, project_id, dataset_id, dataset_revision_id,
                    profile_publication_id, profile_id, profile_version,
                    execution_plan_digest, run_plan, purpose, status, revision,
                    attempt, item_count, completed_item_count, failed_item_count,
                    request_fingerprint, idempotency_key_hash,
                    created_by, created_at, updated_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', '%s', 1,
                    repeat('b', 64), '{}', 'REGRESSION', 'PREPARING', 1,
                    1, 1, 0, 0, repeat('c', 64), repeat('d', 64),
                    'migration-test', now(), now()
                )
                """.formatted(
                LINEAGE_RUN_ID,
                PROJECT_ID,
                LINEAGE_DATASET_ID,
                LINEAGE_REVISION_ID,
                LINEAGE_PUBLICATION_ID,
                LINEAGE_PROFILE_ID
        ));
        statement.executeUpdate("""
                INSERT INTO push_quality_dataset_test_run_items (
                    run_id, revision_item_id, ordinal, item_snapshot, status
                ) VALUES (
                    '%s', '%s', 1,
                    '{"title":"Title","description":"Body"}', 'QUEUED'
                )
                """.formatted(LINEAGE_RUN_ID, LINEAGE_ITEM_ID));
    }

    static void createAuditBaseline(Statement statement) throws SQLException {
        statement.execute("""
                CREATE TABLE audit_source_expectations (
                    producer_id VARCHAR(100) NOT NULL,
                    expected_event_type VARCHAR(160) NOT NULL,
                    expected_at TIMESTAMPTZ NOT NULL,
                    source_system VARCHAR(80) NOT NULL,
                    source_record_type VARCHAR(100) NOT NULL,
                    source_record_id VARCHAR(200) NOT NULL,
                    source_sequence BIGINT NOT NULL,
                    registered_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
                    PRIMARY KEY (
                        source_system, source_record_type, source_record_id, source_sequence
                    ),
                    CONSTRAINT ck_audit_source_expectation_producer CHECK (
                        producer_id = 'authentication-boundary'
                    ),
                    CONSTRAINT ck_audit_source_expectation_contract CHECK (
                        producer_id = 'authentication-boundary'
                        AND source_system = 'auth'
                        AND source_record_type = 'login_attempt'
                        AND source_sequence = 0
                        AND expected_event_type = 'auth.login.succeeded'
                    )
                )
                """);
        statement.execute("""
                CREATE TABLE audit_runtime_source_receipts (
                    producer_id VARCHAR(100) NOT NULL,
                    expected_event_type VARCHAR(160) NOT NULL,
                    occurred_at TIMESTAMPTZ NOT NULL,
                    source_system VARCHAR(80) NOT NULL,
                    source_record_type VARCHAR(100) NOT NULL,
                    source_record_id VARCHAR(200) NOT NULL,
                    source_sequence BIGINT NOT NULL,
                    registered_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
                    PRIMARY KEY (
                        source_system, source_record_type, source_record_id, source_sequence
                    ),
                    CONSTRAINT ck_audit_runtime_receipt_producer CHECK (
                        producer_id = 'authentication-boundary'
                    ),
                    CONSTRAINT ck_audit_runtime_receipt_sequence CHECK (source_sequence = 0),
                    CONSTRAINT ck_audit_runtime_receipt_contract CHECK (
                        producer_id = 'authentication-boundary'
                        AND source_system = 'auth'
                        AND source_record_type = 'login_attempt'
                        AND expected_event_type = 'auth.login.succeeded'
                    )
                )
                """);
        statement.execute("""
                CREATE TABLE audit_retention_policies (
                    retention_class VARCHAR(80) PRIMARY KEY,
                    retain_for INTERVAL NOT NULL,
                    enabled BOOLEAN NOT NULL DEFAULT FALSE,
                    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                    updated_by VARCHAR(200) NOT NULL,
                    policy_version BIGINT NOT NULL DEFAULT 1
                )
                """);
    }

    private static void insertValidPushQualityCoordinates(
            Statement statement,
            String table
    ) throws SQLException {
        String occurredColumn = table.equals("audit_source_expectations")
                ? "expected_at"
                : "occurred_at";
        String[][] coordinates = {
                {"pushquality.upload.completed", "push_evaluation_lifecycle_event",
                        "UPLOAD_COMPLETED"},
                {"pushquality.preflight.completed", "push_evaluation_lifecycle_event",
                        "PREFLIGHT_COMPLETED"},
                {"pushquality.preflight.failed", "push_evaluation_lifecycle_event",
                        "PREFLIGHT_FAILED"},
                {"pushquality.evaluation.started", "push_evaluation_lifecycle_event",
                        "EVALUATION_STARTED"},
                {"pushquality.corrected_run.admitted",
                        "push_corrected_run_input",
                        "CORRECTED_RUN_ADMITTED"},
                {"pushquality.row_evaluation.started", "push_row_evaluation_command",
                        "ROW_EVALUATION_STARTED"},
                {"pushquality.row_evaluation.retry_requested",
                        "push_row_evaluation_command",
                        "ROW_EVALUATION_RETRY_REQUESTED"},
                {"pushquality.row_evaluation.cancelled",
                        "push_row_evaluation_command",
                        "ROW_EVALUATION_CANCELLED"},
                {"pushquality.row_evaluation.completed", "push_row_evaluation_attempt",
                        "ROW_EVALUATION_COMPLETED"},
                {"pushquality.row_evaluation.failed", "push_row_evaluation_attempt",
                        "ROW_EVALUATION_FAILED"},
                {"pushquality.export.requested", "push_export_lifecycle_event",
                        "EXPORT_REQUESTED"},
                {"pushquality.export.completed", "push_export_lifecycle_event",
                        "EXPORT_COMPLETED"}
        };
        for (int index = 0; index < coordinates.length; index++) {
            String[] coordinate = coordinates[index];
            statement.executeUpdate("""
                    INSERT INTO %s (
                        producer_id, expected_event_type, %s, source_system,
                        source_record_type, source_record_id, source_sequence
                    ) VALUES (
                        'pushquality-boundary', '%s', now(), 'pushquality',
                        '%s', '40000000-0000-0000-0000-%012d:%s', 0
                    )
                    """.formatted(
                    table,
                    occurredColumn,
                    coordinate[0],
                    coordinate[1],
                    index + 1,
                    coordinate[2]
            ));
        }
    }
}
