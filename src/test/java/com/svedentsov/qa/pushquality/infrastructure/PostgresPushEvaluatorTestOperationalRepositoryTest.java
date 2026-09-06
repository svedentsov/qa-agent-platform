package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.svedentsov.qa.pushquality.application.*;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestRunPort.*;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestOperationalPort.*;
import com.svedentsov.qa.pushquality.application.SemanticBudgetLedgerPort.*;
import com.svedentsov.qa.pushquality.domain.PushEvaluationProfileSchemaCatalog;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.TransportConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorPromptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.*;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.*;
import static org.assertj.core.api.Assertions.*;

/** Actual V778/V779 and budget function upgrade chain over a bounded current operational baseline.
 * Not a full Flyway/ACL/private-batch-worker test; source tables intentionally contain no oracle. */
@Tag("push-quality-postgres")
class PostgresPushEvaluatorTestOperationalRepositoryTest {
    private static final UUID PROJECT=id(1), DATASET=id(2), REVISION=id(3), VERSION=id(4);
    // The shared budget uses DB time; an old calendar constant eventually
    // exhausts its wall-time limit even when this isolated test just started.
    private static final Instant NOW=Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
    private static final PostgreSQLContainer<?> POSTGRES=new PostgreSQLContainer<>("postgres:16-alpine");
    private static final JsonMapper MAPPER=JsonMapper.builder().findAndAddModules().build();
    private static final PushSemanticTaskContractRegistry CONTRACTS=new PushSemanticTaskContractRegistry(
        new PushSemanticRubricRegistry(),new PushSemanticOutputSchemaRegistry());
    private static ConnectionFactory factory;
    private static DatabaseClient database;
    private static PostgresPushEvaluatorTestRunRepository jobs;
    private static PostgresSemanticBudgetLedgerAdapter budget;

    @BeforeAll static void prepare() throws Exception {
        POSTGRES.start();
        try (var connection=connection(); var sql=connection.createStatement()) {
            sql.execute("CREATE ROLE qa_runtime NOLOGIN; CREATE ROLE qa_audit_query NOLOGIN");
            sql.execute("ALTER DEFAULT PRIVILEGES GRANT ALL ON TABLES TO qa_runtime,qa_audit_query");
            sql.execute("CREATE TABLE test_case_projects(id UUID PRIMARY KEY)");
            sql.execute(migration("V467__Create_push_quality_gate_schema.sql"));
            sql.execute(migration("V468__Create_push_semantic_execution_approvals.sql"));
            // Exact V482 metadata boundary, before unrelated individual-job infrastructure.
            String metadata=migration("V482__Create_push_individual_reevaluation_work.sql");
            sql.execute(metadata.substring(0,metadata.indexOf("-- Composite identities")));
            // Scoped current-schema prerequisites from V471/V478/V579/V589.
            sql.execute("""
                ALTER TABLE push_evaluation_runs DROP CONSTRAINT chk_push_evaluation_runs_preflight,
                    ADD CONSTRAINT chk_push_evaluation_runs_preflight CHECK(preflight_status IN ('READY','NEEDS_MAPPING')),
                    ADD COLUMN source_expires_at TIMESTAMPTZ,ADD COLUMN metadata_expires_at TIMESTAMPTZ,ADD COLUMN deleted_at TIMESTAMPTZ,
                    ADD UNIQUE(project_id,id);
                ALTER TABLE push_row_evaluations DROP CONSTRAINT chk_push_row_evaluations_calibration,
                    DROP CONSTRAINT chk_push_row_evaluations_semantic_state,
                    DROP COLUMN calibration_status,DROP COLUMN calibration_profile_version,
                    DROP COLUMN recommendation_policy_version,DROP COLUMN improvement_plan_json,
                    ADD UNIQUE(project_id,source_run_id,id);
                ALTER TABLE push_evaluation_rows ALTER COLUMN user_id_hmac DROP NOT NULL;
                ALTER TABLE push_semantic_stage_attempts ADD COLUMN project_id UUID,ADD COLUMN run_id UUID,
                    DROP COLUMN calibration_profile_version,DROP CONSTRAINT chk_push_semantic_stage_attempts_task,
                    ADD CONSTRAINT chk_push_semantic_stage_attempts_task CHECK(semantic_task_type IN ('CONFIGURABLE_EVALUATOR_EXECUTE','CLAIM_EXTRACT')),
                    ADD UNIQUE(project_id,run_id,semantic_batch_id,semantic_execution_id,semantic_task_type,id);
                CREATE TABLE push_quality_datasets(id UUID PRIMARY KEY,project_id UUID NOT NULL,status TEXT NOT NULL,purpose TEXT NOT NULL,UNIQUE(id,project_id));
                CREATE TABLE push_quality_dataset_revisions(id UUID PRIMARY KEY,project_id UUID NOT NULL,dataset_id UUID NOT NULL,purpose TEXT NOT NULL,UNIQUE(id,project_id,dataset_id));
                CREATE TABLE push_quality_dataset_revision_items(revision_id UUID,item_id UUID,project_id UUID,dataset_id UUID,
                    ordinal INTEGER,item_revision BIGINT,input_snapshot JSONB,PRIMARY KEY(revision_id,item_id),UNIQUE(revision_id,item_id,project_id,dataset_id));
                CREATE TABLE push_evaluator_template_versions(id UUID PRIMARY KEY,evaluator_code TEXT,version_number INTEGER,UNIQUE(id,evaluator_code));
                """);
            sql.execute(migration("V777__Persist_standalone_evaluator_test_selection.sql"));
            sql.execute(migration("V778__Anchor_standalone_evaluator_operational_runtime.sql"));
            sql.execute(migration("V510__Create_push_semantic_budget_ledger.sql"));
            // Run the production admission function and its exact upgrade bodies, not a ledger imitation.
            String v527=migration("V527__Create_schema_aware_tone_of_voice_budget.sql");
            sql.execute(v527.substring(0,v527.indexOf("-- Chain the owner-only global reconciler")));
            // Fixture has no global IAM/other bounded contexts. ACL reconciliation is not asserted here.
            sql.execute("CREATE FUNCTION reconcile_application_security_definer_privileges() RETURNS VOID LANGUAGE plpgsql AS $$ BEGIN RETURN; END; $$");
            sql.execute(migration("V570__Expand_configurable_evaluator_semantic_budget.sql"));
            sql.execute(migration("V571__Isolate_configurable_evaluator_semantic_calls.sql"));
            executeBlock(sql,"V576__Generalize_configurable_evaluator_semantic_task.sql","generalize_configurable_evaluator_budget");
            sql.execute(migration("V581__Align_semantic_budget_with_v1_configurable_profiles.sql"));
            executeBlock(sql,"V589__Retire_push_quality_improvement_and_remediation.sql","rewrite_semantic_budget_without_remediation");
            sql.execute("ALTER TABLE push_semantic_budget_reservations DROP CONSTRAINT chk_push_semantic_budget_task,"
                +"ADD CONSTRAINT chk_push_semantic_budget_task CHECK(semantic_task_type IN ('CONFIGURABLE_EVALUATOR_EXECUTE','CLAIM_EXTRACT'))");
            sql.execute(migration("V593__Bind_semantic_budget_to_frozen_run_plan.sql"));
            // Test the new migration preserves a pre-existing restricted execute ACL.
            sql.execute("CREATE ROLE diagnostic_budget_reader NOLOGIN; REVOKE ALL ON FUNCTION reserve_push_semantic_budget_attempt_schema_aware(UUID,UUID,UUID,UUID,UUID,UUID,VARCHAR,INTEGER,INTEGER) FROM PUBLIC;"
                +"GRANT EXECUTE ON FUNCTION reserve_push_semantic_budget_attempt_schema_aware(UUID,UUID,UUID,UUID,UUID,UUID,VARCHAR,INTEGER,INTEGER) TO diagnostic_budget_reader");
            sql.execute(migration("V779__Admit_standalone_evaluator_in_shared_semantic_budget.sql"));
            sql.execute(migration("V780__Fence_standalone_evaluator_work_ownership.sql"));
            sql.execute(migration("V781__Settle_cancelled_diagnostic_attempt_admission.sql"));
            sql.execute(migration("V782__Revoke_cancelled_diagnostic_execution_authority.sql"));
            // Empty metadata prerequisites for the actual pending-accounting view.
            // Real exchange/result/attribution cancellation is tested on the full schema.
            sql.execute("""
                ALTER TABLE push_semantic_stage_attempts ADD COLUMN evaluator_version_id UUID;
                CREATE TABLE push_semantic_llm_exchanges(project_id UUID,run_id UUID,semantic_batch_id UUID,attempt_id UUID,
                    semantic_task_type TEXT,provider_name TEXT,token_usage_confirmed BOOLEAN,input_tokens INTEGER,output_tokens INTEGER,model_name TEXT);
                CREATE TABLE push_evaluator_quality_attempt_attributions(project_id UUID,run_id UUID,attempt_id UUID,evaluator_version_id UUID,
                    rate_card_version_id UUID,currency CHAR(3),attribution_status TEXT);
                CREATE TABLE push_evaluator_quality_rate_card_versions(id UUID PRIMARY KEY,provider TEXT,model TEXT,currency CHAR(3),
                    input_token_rate NUMERIC,output_token_rate NUMERIC,effective_from TIMESTAMPTZ,effective_until TIMESTAMPTZ);
                CREATE TABLE push_quality_dataset_test_runs(id UUID PRIMARY KEY,project_id UUID,operational_run_id UUID);
                """);
            sql.execute(migration("V784__Reconcile_source_independent_diagnostic_cancellation.sql"));
            sql.execute(migration("V785__Enforce_project_semantic_call_and_token_budgets.sql"));
            sql.execute(migration("V915__Align_semantic_budget_with_current_profile_schema.sql"));
            // Metadata projection dependency only; the full V786 FK/trigger/ACL
            // admission is exercised in the fully migrated fixtures.
            sql.execute("ALTER TABLE push_evaluation_runs ADD COLUMN dataset_test_run_id UUID");
            String scope=migration("V786__Isolate_test_execution_from_production_metrics.sql");
            sql.execute(scope.substring(scope.indexOf("-- BEGIN EXECUTION SCOPE FUNCTION"),scope.indexOf("-- END EXECUTION SCOPE FUNCTION")));
            sql.execute("ALTER TABLE push_content_revisions RENAME COLUMN encrypted_artifact_locator TO artifact_locator");
            sql.execute("""
                DO $migration$
                DECLARE definition text;
                BEGIN
                    SELECT pg_get_functiondef('public.guard_push_content_revision_mutation()'::regprocedure)
                        INTO STRICT definition;
                    IF position('encrypted_artifact_locator' IN definition) = 0 THEN
                        RAISE EXCEPTION 'Expected legacy locator dependency missing';
                    END IF;
                    EXECUTE replace(definition, 'encrypted_artifact_locator', 'artifact_locator');
                END;
                $migration$
                """);
        }
        factory=ConnectionFactories.get("r2dbc:postgresql://"+POSTGRES.getUsername()+":"+POSTGRES.getPassword()+"@"
            +POSTGRES.getHost()+":"+POSTGRES.getMappedPort(5432)+"/"+POSTGRES.getDatabaseName());
        database=DatabaseClient.create(factory);
        jobs=new PostgresPushEvaluatorTestRunRepository(database,MAPPER,new R2dbcTransactionManager(factory));
        budget=new PostgresSemanticBudgetLedgerAdapter(database);
    }
    @AfterAll static void stop() { POSTGRES.stop(); }
    @BeforeEach void fixtures() throws Exception {
        try (var connection=connection();var sql=connection.createStatement()) {
            // Only this isolated Testcontainer is reset; no workstation database is contacted.
            sql.execute("TRUNCATE test_case_projects,push_quality_datasets,push_quality_dataset_revisions,push_quality_dataset_revision_items,push_evaluator_template_versions,"
                +"push_semantic_llm_exchanges,push_evaluator_quality_attempt_attributions,push_evaluator_quality_rate_card_versions,push_quality_dataset_test_runs CASCADE");
            sql.execute("INSERT INTO test_case_projects VALUES ('"+PROJECT+"')");
            sql.execute(policySql(1,1000,100000000,1000,100000000));
            sql.execute("INSERT INTO push_quality_datasets VALUES ('"+DATASET+"','"+PROJECT+"','ACTIVE','CALIBRATION')");
            sql.execute("INSERT INTO push_quality_dataset_revisions VALUES ('"+REVISION+"','"+PROJECT+"','"+DATASET+"','CALIBRATION')");
            sql.execute("INSERT INTO push_evaluator_template_versions VALUES ('"+VERSION+"','CHECK_CLARITY',7)");
            for(int ordinal:List.of(17,42,98)) sql.execute("INSERT INTO push_quality_dataset_revision_items VALUES ('"+REVISION+"','"+id(ordinal)+"','"+PROJECT+"','"+DATASET+"',"+ordinal+",1,'{\"title\":\"PRIVATE_INPUT_SENTINEL\"}')");
        }
    }

    @Test void restartRestoresExactMaterialAndActualAnchorsWithoutProfileIdentity() {
        var snapshot=create(); var command=bootstrap(snapshot);
        var stored=operational().bootstrap(command).block();
        assertThat(operational().find(PROJECT,snapshot.job().id()).block()).isEqualTo(stored);
        var later=PushEvaluatorTestRuntimeSnapshot.freeze(snapshot.job(),CONTRACTS,NOW.plusSeconds(30),NOW.plusSeconds(7200));
        assertThat(operational().bootstrap(new Bootstrap(later,command.inputs())).block()).isEqualTo(stored);
        assertThat(count("push_evaluation_runs")).isEqualTo(1);
        assertThat(count("push_evaluation_rows")).isEqualTo(3);
        assertThat(count("push_row_evaluations")).isEqualTo(3);
        assertThat(count("push_content_revisions")).isEqualTo(3);
        assertThat(count("push_semantic_execution_approvals")).isEqualTo(1);
        assertThat(count("push_evaluation_profiles")).isZero();
        assertThat(count("push_evaluation_jobs")).isZero();
        assertThat(database.sql("SELECT count(*) AS n FROM push_row_evaluations WHERE profile_version IS NOT NULL OR contributes_to_batch_verdict").map((r,m)->r.get("n",Long.class)).one().block()).isZero();
        var source=new PostgresPushProfileRunPromptRepository(database,MAPPER).findSource(PROJECT,stored.runId(),CONFIGURABLE_EVALUATOR_EXECUTE,stored.dependencies().fingerprint()).block();
        assertThat(source.publication()).isNull(); assertThat(source.diagnostic()).isEqualTo(stored);
        assertThat(MAPPER.valueToTree(stored).toString()).doesNotContain("PRIVATE_INPUT_SENTINEL","PRIVATE_ARTIFACT_SENTINEL");
        assertThat(operational().find(id(99),stored.runId()).block()).isNull();
    }

    @Test void concurrentBootstrapIsAtomicAndIdempotent() {
        var command=bootstrap(create());
        var results=Flux.merge(operational().bootstrap(command),operational().bootstrap(command)).collectList().block(Duration.ofSeconds(30));
        assertThat(results).hasSize(2); assertThat(results.getFirst()).isEqualTo(results.getLast());
        assertThat(count("push_semantic_execution_approvals")).isEqualTo(1); assertThat(count("push_evaluation_rows")).isEqualTo(3);
    }

    @Test void workerLeaseExcludesConcurrentOwnerAndPreservesRunningItemOnTakeover() throws Exception {
        var snapshot=create(); var work=work();
        var lease=work.claimNext("worker-a",Duration.ofMinutes(5)).block();
        assertThat(lease.runId()).isEqualTo(snapshot.job().id());
        assertThat(work.claimNext("worker-b",Duration.ofMinutes(5)).block()).isNull();
        var item=work.nextItem(lease).block();
        assertThat(work.nextItem(lease).block()).isEqualTo(item);
        execute("UPDATE push_evaluator_test_work SET lease_expires_at=clock_timestamp()");
        assertThat(work.renew(lease,Duration.ofMinutes(5)).block()).isFalse();
        var takeover=work().claimNext("worker-b",Duration.ofMinutes(5)).block();
        assertThat(takeover.token()).isNotEqualTo(lease.token());
        assertThat(work().nextItem(takeover).block()).isEqualTo(item);
        assertThatThrownBy(()->work.nextItem(lease).block()).isInstanceOf(FencedLeaseRunner.LeaseLostException.class);
        work.release(lease).block();
        assertThat(work.requireOwned(takeover).block().job().id()).isEqualTo(snapshot.job().id());
    }

    @Test void releasingLeaseNeverRequeuesAnItemOrReusesFencingToken() {
        create(); var work=work(); var lease=work.claimNext("worker-a",Duration.ofSeconds(30)).block();
        var item=work.nextItem(lease).block();
        assertThat(work.renew(lease,Duration.ofSeconds(30)).block()).isTrue();
        work.release(lease).block();
        assertThatThrownBy(()->work.requireOwned(lease).block()).isInstanceOf(FencedLeaseRunner.LeaseLostException.class);
        var reacquired=work.claimNext("worker-a",Duration.ofSeconds(30)).block();
        assertThat(reacquired.token()).isNotEqualTo(lease.token());
        assertThat(work.nextItem(reacquired).block()).isEqualTo(item);
    }

    @Test void concurrentClaimsYieldOneLeaseAndValidateBoundsEvenWithoutPendingJob() {
        create(); var work=work();
        var leases=Flux.merge(work.claimNext("worker-a",Duration.ofSeconds(30)),work.claimNext("worker-b",Duration.ofSeconds(30)))
            .collectList().block(Duration.ofSeconds(30));
        assertThat(leases).hasSize(1);
        assertThatThrownBy(()->work.claimNext("invalid owner",Duration.ofSeconds(30)).block()).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->work.claimNext("worker-a",Duration.ofSeconds(1)).block()).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void cancelRequestedRecoveryRetainsInFlightIdentityWithoutClaimingCancelledRows() {
        var snapshot=create(); var work=work(); var lease=work.claimNext("worker-a",Duration.ofSeconds(30)).block();
        var item=work.nextItem(lease).block();
        jobs.cancel(PROJECT,snapshot.job().id(),eventTime(2)).block();
        work.release(lease).block();
        var recovery=work.claimNext("worker-b",Duration.ofSeconds(30)).block();
        assertThat(work.nextItem(recovery).block()).isEqualTo(item);
        assertThat(work.requireOwned(recovery).block().items().stream().filter(value->value.status()==ItemStatus.CANCELLED)).hasSize(2);
    }

    @Test void changedPrivateInputOrSelectionCannotRebootstrap() {
        var command=bootstrap(create()); operational().bootstrap(command).block();
        var changed=new java.util.ArrayList<>(command.inputs());
        var first=changed.getFirst(); changed.set(0,new Input(first.executionItemId(),"9".repeat(64),first.recipientHmac(),first.artifactLocator()));
        assertThatThrownBy(()->operational().bootstrap(new Bootstrap(command.runtime(),changed)).block()).hasMessageContaining("TEST_OPERATIONAL_INPUT_CHANGED");
        assertThatThrownBy(()->operational().bootstrap(new Bootstrap(command.runtime(),command.inputs().reversed())).block()).hasMessageContaining("TEST_OPERATIONAL_SELECTION_CHANGED");
        assertThat(count("push_evaluation_runs")).isEqualTo(1);
    }

    @Test void optionalRecipientDoesNotCreateSyntheticIdentity() {
        var command=bootstrap(create());
        var optional=new Bootstrap(command.runtime(),command.inputs().stream()
            .map(input->new Input(input.executionItemId(),input.contentHash(),null,input.artifactLocator())).toList());
        operational().bootstrap(optional).block(); operational().bootstrap(optional).block();
        assertThat(database.sql("SELECT count(*) AS n FROM push_evaluation_rows WHERE user_id_hmac IS NOT NULL")
            .map((row,metadata)->row.get("n",Long.class)).one().block()).isZero();
    }

    @Test void completionIsFencedAtomicIdempotentAndNeverContributesToProduction() throws Exception {
        var snapshot=create(); operational().bootstrap(bootstrap(snapshot)).block(); var lease=work().claimNext("worker",Duration.ofMinutes(5)).block();
        var item=work().nextItem(lease).block();
        var completed=completion().complete(lease,item,null,"TEST_MODEL_UNAVAILABLE").block();
        assertThat(completed.items().getFirst().status()).isEqualTo(ItemStatus.FAILED);
        assertThat(completion().complete(lease,item,null,"TEST_MODEL_UNAVAILABLE").block()).isEqualTo(completed);
        assertThatThrownBy(()->completion().complete(lease,item,null,"TEST_OTHER_FAILURE").block()).hasMessageContaining("TEST_RESULT_PROJECTION_CONFLICT");
        assertThat(database.sql("SELECT count(*) AS n FROM push_row_evaluations WHERE status='FAILED' AND NOT contributes_to_batch_verdict AND profile_version IS NULL AND display_metrics_json->>'evidenceRole'='DIAGNOSTIC'")
            .map((row,metadata)->row.get("n",Long.class)).one().block()).isEqualTo(1);
        execute("UPDATE push_evaluator_test_work SET lease_expires_at=clock_timestamp()");
        assertThatThrownBy(()->completion().failRemaining(lease,"TEST_WORKER_FAILED").block()).isInstanceOf(FencedLeaseRunner.LeaseLostException.class);
        var next=work().claimNext("recovery",Duration.ofMinutes(5)).block();
        assertThat(completion().failRemaining(next,"TEST_WORKER_FAILED").block().job().status()).isEqualTo(Status.FAILED);
        assertThat(database.sql("SELECT status FROM push_evaluation_runs").map((row,metadata)->row.get("status",String.class)).one().block()).isEqualTo("FAILED");
        assertThat(database.sql("SELECT status FROM push_semantic_execution_approvals").map((row,metadata)->row.get("status",String.class)).one().block()).isEqualTo("REVOKED");
    }

    @Test void cancelledOperationalRunCanBeReconciledAfterWorkerHasReleasedIt() {
        var snapshot=create(); operational().bootstrap(bootstrap(snapshot)).block(); var lease=work().claimNext("worker",Duration.ofMinutes(5)).block();
        work().release(lease).block(); jobs.cancel(PROJECT,snapshot.job().id(),NOW.plusSeconds(1)).block();
        var recovery=work().claimNext("recovery",Duration.ofMinutes(5)).block();
        assertThat(recovery).isNotNull(); assertThat(work().nextItem(recovery).block()).isNull();
        assertThat(completion().reconcile(recovery).block().job().status()).isEqualTo(Status.CANCELLED);
        work().release(recovery).block(); assertThat(work().claimNext("next",Duration.ofMinutes(5)).block()).isNull();
        assertThat(database.sql("SELECT count(*) AS n FROM push_row_evaluations WHERE status='CANCELLED'").map((row,metadata)->row.get("n",Long.class)).one().block()).isEqualTo(3);
    }

    @Test void activeAttemptPreventsPrematureItemAndRunCompletion() throws Exception {
        var snapshot=create(); operational().bootstrap(bootstrap(snapshot)).block(); var lease=work().claimNext("worker",Duration.ofMinutes(5)).block();
        var item=work().nextItem(lease).block(); persistAttempt(snapshot.job().id(),PushEvaluatorTestRuntimeSnapshot.evaluationId(item.executionItemId()),1,1,1);
        assertThatThrownBy(()->completion().complete(lease,item,null,"TEST_FAILURE").block()).hasMessageContaining("TEST_ATTEMPTS_NOT_SETTLED");
        assertThat(jobs.find(PROJECT,snapshot.job().id()).block().items().getFirst().status()).isEqualTo(ItemStatus.RUNNING);
        assertThat(database.sql("SELECT count(*) AS n FROM push_row_evaluations WHERE status='FAILED'").map((row,metadata)->row.get("n",Long.class)).one().block()).isZero();
    }

    @Test void cancellationBeforeBootstrapCannotCreateApprovalOrOperationalRows() {
        var snapshot=create(); jobs.cancel(PROJECT,snapshot.job().id(),NOW.plusSeconds(1)).block();
        assertThatThrownBy(()->operational().bootstrap(bootstrap(snapshot)).block()).hasMessageContaining("TEST_OPERATIONAL_START_CANCELLED");
        assertThat(count("push_evaluation_runs")).isZero(); assertThat(count("push_semantic_execution_approvals")).isZero();
    }

    @Test void lateContentConflictRollsBackRunApprovalAndEarlierRowsTogether() throws Exception {
        var command=bootstrap(create()); var last=command.inputs().getLast();
        execute("INSERT INTO push_content_revisions(id,project_id,origin_row_id,content_hash,artifact_locator,content_visibility,created_by,created_at,retention_deadline) "
            +"VALUES('"+PushEvaluatorTestRuntimeSnapshot.contentRevisionId(last.executionItemId())+"','"+PROJECT+"','"+last.executionItemId()+"',repeat('9',64),'encrypted:conflict','AVAILABLE','actor',now(),now()+interval '1 day')");
        assertThatThrownBy(()->operational().bootstrap(command).block()).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(count("push_evaluation_runs")).isZero(); assertThat(count("push_semantic_execution_approvals")).isZero();
        assertThat(count("push_evaluation_rows")).isZero(); assertThat(count("push_row_evaluations")).isZero();
        assertThat(count("push_content_revisions")).isEqualTo(1);
    }

    @Test void databaseRejectsFakeProfileAuthorityLegacyQueueAndSnapshotRewrite() {
        var runtime=operational().bootstrap(bootstrap(create())).block();
        assertThatThrownBy(()->execute("UPDATE push_row_evaluations SET contributes_to_batch_verdict=true")).hasMessageContaining("cannot claim profile");
        assertThatThrownBy(()->execute("UPDATE push_row_evaluations SET profile_version=1")).hasMessageContaining("cannot claim profile");
        assertThatThrownBy(()->execute("UPDATE push_evaluation_runs SET input_snapshot_json=jsonb_set(input_snapshot_json,'{evaluatorTestRuntime,taskVersions,promptDigest}',to_jsonb(repeat('9',64)))")).hasMessageContaining("invalid or changed");
        assertThatThrownBy(()->execute("INSERT INTO push_evaluation_jobs(run_id,project_id,status) VALUES ('"+runtime.runId()+"','"+PROJECT+"','QUEUED')")).hasMessageContaining("own durable selection queue");
    }

    @Test void budgetUsesActualRowsWithTwoAttemptsEachAndAtomicReplay() throws Exception {
        var snapshot=create(); operational().bootstrap(bootstrap(snapshot)).block();
        var first=attempt(snapshot,0,1,12288,12288);
        var results=Flux.merge(budget.reserve(first),budget.reserve(first)).collectList().block(Duration.ofSeconds(30));
        assertThat(results).allMatch(ReservationDecision::accepted).extracting(ReservationDecision::replay).containsExactlyInAnyOrder(false,true);
        assertThat(budget.reserve(attempt(snapshot,0,2,12288,12288)).block().accepted()).isTrue();
        assertThat(budget.reserve(attempt(snapshot,0,3,1,1)).block().rejection()).isEqualTo(BudgetRejection.ROW_CALL_BUDGET_EXHAUSTED);
        for(int row:List.of(1,2)) for(int number:List.of(1,2)) assertThat(budget.reserve(attempt(snapshot,row,number,12288,12288)).block().accepted()).isTrue();
        assertThat(budget.reserve(attempt(snapshot,2,3,1,1)).block().rejection()).isEqualTo(BudgetRejection.RUN_CALL_BUDGET_EXHAUSTED);
        assertThat(count("push_semantic_budget_reservations")).isEqualTo(6);
    }

    @Test void tokenCeilingAndTaskScopeCannotSpendOutsideDiagnosticPlan() throws Exception {
        var snapshot=create(); operational().bootstrap(bootstrap(snapshot)).block();
        assertThat(budget.reserve(attempt(snapshot,0,1,49152,1)).block().rejection()).isEqualTo(BudgetRejection.ROW_TOKEN_BUDGET_EXHAUSTED);
        var exact=attempt(snapshot,0,2,1,1);
        var wrong=new ReservationCommand(exact.projectId(),exact.runId(),exact.rowEvaluationId(),exact.semanticBatchId(),exact.semanticExecutionId(),exact.attemptId(),CLAIM_EXTRACT,1,1);
        assertThatThrownBy(()->budget.reserve(wrong).block()).hasMessageContaining("diagnostic budget scope is invalid");
        var foreign=new ReservationCommand(id(99),exact.runId(),exact.rowEvaluationId(),exact.semanticBatchId(),exact.semanticExecutionId(),exact.attemptId(),CONFIGURABLE_EVALUATOR_EXECUTE,1,1);
        assertThatThrownBy(()->budget.reserve(foreign).block()).hasMessageContaining("schema is unsupported");
        assertThat(count("push_semantic_budget_reservations")).isZero();
    }

    @Test void settledSpendSurvivesCancellationAndCannotBeChangedOrRefunded() throws Exception {
        var snapshot=create(); operational().bootstrap(bootstrap(snapshot)).block();
        var attempt=attempt(snapshot,0,1,200,100); budget.reserve(attempt).block();
        execute("UPDATE push_semantic_stage_attempts SET status='RUNNING' WHERE id='"+attempt.attemptId()+"'");
        var usage=new UsageTelemetry(attempt.attemptId(),170,70);
        assertThat(budget.recordUsage(usage).block().replay()).isFalse();
        var newAttempt=attempt(snapshot,0,2,200,100);
        jobs.cancel(PROJECT,snapshot.job().id(),NOW.plusSeconds(2)).block();
        var restarted=new PostgresSemanticBudgetLedgerAdapter(database);
        assertThat(restarted.reserve(attempt).block().replay()).isTrue();
        var cancelled=restarted.reserve(newAttempt).block();
        assertThat(cancelled.accepted()).isFalse(); assertThat(cancelled.replay()).isFalse();
        assertThat(cancelled.rejection()).isEqualTo(BudgetRejection.EXECUTION_CANCELLED);
        assertThat(restarted.recordUsage(usage).block().replay()).isTrue();
        var restored=restarted.snapshot(PROJECT,snapshot.job().id(),attempt.rowEvaluationId()).block();
        assertThat(restored.runReservedCalls()).isEqualTo(1); assertThat(restored.runActualInputTokens()).isEqualTo(170);
        assertThat(restored.runActualOutputTokens()).isEqualTo(70);
        assertThatThrownBy(()->restarted.recordUsage(new UsageTelemetry(attempt.attemptId(),0,0)).block()).hasMessageContaining("idempotency mismatch");
        assertThatThrownBy(()->execute("DELETE FROM push_semantic_budget_reservations")).hasMessageContaining("cannot be deleted");
    }

    @Test void existingProfileRunRetainsItsOwnLargerFrozenPlanCeiling() throws Exception {
        var snapshot=create(); operational().bootstrap(bootstrap(snapshot)).block();
        var profile=createProfileRuntime(snapshot);
        for(int number=1;number<=6;number++) assertThat(budget.reserve(persistAttempt(profile.run(),profile.evaluation(),number,100,100)).block().accepted()).isTrue();
        assertThat(budget.reserve(persistAttempt(profile.run(),profile.evaluation(),7,1,1)).block().rejection()).isEqualTo(BudgetRejection.RUN_CALL_BUDGET_EXHAUSTED);
    }

    @ParameterizedTest @ValueSource(booleans={true,false})
    void configuredProjectQuotaIsSharedAcrossProductionAndDiagnosticRuns(boolean profileFirst) throws Exception {
        execute(policySql(2,1,1000,1,1000));
        var snapshot=create(); operational().bootstrap(bootstrap(snapshot)).block();
        var profile=createProfileRuntime(snapshot);
        var production=persistAttempt(profile.run(),profile.evaluation(),1,100,100);
        var diagnostic=attempt(snapshot,0,1,100,100);
        assertThat(budget.reserve(profileFirst?production:diagnostic).block().accepted()).isTrue();
        assertThat(budget.reserve(profileFirst?diagnostic:production).block().rejection()).isEqualTo(BudgetRejection.PROJECT_CALL_BUDGET_EXHAUSTED);
        var report=new PostgresPushProjectSemanticBudgetRepository(database,MAPPER,new R2dbcTransactionManager(factory)).read(PROJECT).block();
        assertThat(report.total().reservedCalls()).isOne();
        assertThat(report.total().heldTokens()).isEqualTo(200);
        assertThat(report.diagnostic().reservedCalls()).isEqualTo(profileFirst?0:1);
        assertThat(report.spend()).extracting(PushProjectSemanticBudgetPort.Spend::scope).containsExactlyInAnyOrder(
            PushProjectSemanticBudgetPort.SpendScope.TOTAL,profileFirst?PushProjectSemanticBudgetPort.SpendScope.PRODUCTION:PushProjectSemanticBudgetPort.SpendScope.DIAGNOSTIC);
    }

    @Test void currentProfileReservationReplayDoesNotDoubleCharge() throws Exception {
        var snapshot=create(); operational().bootstrap(bootstrap(snapshot)).block();
        var profile=createProfileRuntime(snapshot);
        var command=persistAttempt(profile.run(),profile.evaluation(),1,100,100);
        var decisions=Flux.merge(budget.reserve(command),budget.reserve(command)).collectList().block(Duration.ofSeconds(30));
        assertThat(decisions).allMatch(ReservationDecision::accepted)
            .extracting(ReservationDecision::replay).containsExactlyInAnyOrder(false,true);
        assertThat(count("push_semantic_budget_reservations")).isOne();
    }

    @ParameterizedTest @ValueSource(strings={"push-evaluation-profile-v1","push-evaluation-profile-v3","unknown-profile"})
    void unsupportedProfileSchemaCannotReserveAnyCalls(String schema) throws Exception {
        var snapshot=create(); operational().bootstrap(bootstrap(snapshot)).block();
        var profile=createProfileRuntime(snapshot,schema);
        var command=persistAttempt(profile.run(),profile.evaluation(),1,100,100);
        assertThatThrownBy(()->budget.reserve(command).block()).hasMessageContaining("schema is unsupported");
        assertThat(count("push_semantic_budget_reservations")).isZero();
        var attempts=new PostgresPushSemanticStageAttemptAdapter(database);
        var queued=attempts.find(command.attemptId()).block();
        var breaker=new PushSemanticCircuitBreaker();
        var coordinator=new PushSemanticStageRuntimeCoordinator(attempts,budget,
            new PushSemanticRetryPolicy(),breaker,PushQualityPortTestDoubles.metrics());
        assertThatThrownBy(()->coordinator.queueAndStart(queued,command,
            new PushSemanticCircuitBreaker.CircuitKey("d".repeat(64),"a".repeat(64)),Instant.now()).block())
            .hasMessageContaining("schema is unsupported");
        var terminal=attempts.find(command.attemptId()).block();
        assertThat(terminal.status()).isEqualTo(PushSemanticStageAttempt.AttemptStatus.FAILED);
        assertThat(terminal.failureReason()).isEqualTo(PushSemanticStageAttempt.FailureReason.UNKNOWN_RUNTIME_FAILURE);
        assertThat(terminal.inputTokens()).isZero();
        assertThat(terminal.outputTokens()).isZero();
        assertThat(count("push_semantic_budget_reservations")).isZero();
        assertThat(breaker.activePermitCount()).isZero();
    }

    @Test void profileWithoutPolicyStillRunsButRetrofitLimitsIncludeItsExistingUsage() throws Exception {
        execute("TRUNCATE push_project_semantic_budget_policies");
        var snapshot=create(); operational().bootstrap(bootstrap(snapshot)).block();
        var profile=createProfileRuntime(snapshot);
        var production=persistAttempt(profile.run(),profile.evaluation(),1,100,100);
        assertThat(budget.reserve(production).block().accepted()).isTrue();
        assertThat(budget.reserve(attempt(snapshot,0,1,1,1)).block().rejection()).isEqualTo(BudgetRejection.PROJECT_BUDGET_NOT_CONFIGURED);
        var projects=new PostgresPushProjectSemanticBudgetRepository(database,MAPPER,new R2dbcTransactionManager(factory));
        assertThat(projects.read(PROJECT).block().policy()).isNull();
        var updated=projects.appendPolicy(PROJECT,0,new PushProjectSemanticBudgetPort.Limits(0,0,0,0),"quota-fixture").block();
        assertThat(updated.total().reservedCalls()).isOne();
        assertThat(updated.total().heldTokens()).isEqualTo(200);
        assertThat(budget.recordUsage(new UsageTelemetry(production.attemptId(),150,100)).block().replay()).isFalse();
        assertThat(budget.reserve(persistAttempt(profile.run(),profile.evaluation(),2,1,1)).block().rejection()).isEqualTo(BudgetRejection.PROJECT_CALL_BUDGET_EXHAUSTED);
        assertThat(projects.read(PROJECT).block().total().chargedTokens()).isEqualTo(250);
    }

    @Test void projectBudgetMonthUsesUtcReservationTimeNotSessionTimeZone() throws Exception {
        execute(policySql(2,1,1000,1,1000));
        var snapshot=create(); operational().bootstrap(bootstrap(snapshot)).block();
        assertThat(budget.reserve(attempt(snapshot,0,1,1,1)).block().accepted()).isTrue();
        // Owner-only helper receives the exact DB admission timestamp, never a
        // client field. Probe its month boundaries without editing any ledger row.
        try(var connection=connection(); var sql=connection.createStatement()) {
            for(String zone:List.of("Pacific/Kiritimati","America/Los_Angeles","UTC")) {
                sql.execute("SET TIME ZONE '"+zone+"'");
                try(var result=sql.executeQuery("""
                    WITH reserved AS(SELECT reserved_at FROM push_semantic_budget_reservations LIMIT 1),
                    boundary AS(SELECT date_trunc('month',reserved_at AT TIME ZONE 'UTC') AT TIME ZONE 'UTC' AS start_at FROM reserved)
                    SELECT public.check_push_project_semantic_budget('%s','%s',2,start_at) AS same_month,
                        public.check_push_project_semantic_budget('%s','%s',2,start_at-interval '1 microsecond') AS previous_month
                    FROM boundary
                    """.formatted(PROJECT,snapshot.job().id(),PROJECT,snapshot.job().id()))) {
                    assertThat(result.next()).isTrue();
                    assertThat(result.getString("same_month")).isEqualTo("PROJECT_CALL_BUDGET_EXHAUSTED");
                    assertThat(result.getString("previous_month")).isEqualTo("ACCEPTED");
                }
            }
        }
    }

    private record ProfileRuntime(UUID run,UUID evaluation) { }
    private ProfileRuntime createProfileRuntime(Snapshot snapshot) throws Exception {
        return createProfileRuntime(snapshot,PushEvaluationProfileSchemaCatalog.CURRENT);
    }
    private ProfileRuntime createProfileRuntime(Snapshot snapshot,String schema) throws Exception {
        UUID profile=id(101),run=id(102),row=id(103),evaluation=id(104);
        execute("""
            INSERT INTO push_evaluation_profiles(id,project_id,name,version,status,profile_schema_version,platform_profile,brand_policy,
                rules_json,thresholds_json,model_capability_profile,calibration_policy,config_fingerprint,created_by)
            VALUES('%s','%s','Current profile fixture',1,'PUBLISHED','%s','{}','{}','{}','{}','{}','{}',repeat('a',64),'actor');
            INSERT INTO push_evaluation_runs(id,project_id,owner_id,root_run_id,run_type,status,preflight_status,profile_id,profile_version,
                column_mapping_json,input_snapshot_hash,config_fingerprint,total_rows,created_at,uploaded_at,started_at,updated_at,input_snapshot_json)
            VALUES('%s','%s','actor','%s','INITIAL','EVALUATING','READY','%s',1,'{}',repeat('a',64),repeat('a',64),1,now(),now(),now(),now(),
                '{"profileRuntime":{"evaluatorPublication":{"bindings":[{},{},{}]}}}');
            INSERT INTO push_evaluation_rows(id,project_id,run_id,row_number,origin_row_id,user_id_hmac,content_hash,created_at,updated_at)
            SELECT '%s',project_id,'%s',1,origin_row_id,user_id_hmac,content_hash,created_at,updated_at FROM push_evaluation_rows WHERE run_id='%s' ORDER BY row_number LIMIT 1;
            INSERT INTO push_row_evaluations(id,project_id,source_run_id,root_run_id,source_row_id,origin_row_id,content_revision_id,revision_number,
                trigger,status,contributes_to_batch_verdict,profile_version,rule_version,idempotency_key_hash,created_by,created_at,started_at)
            SELECT '%s',project_id,'%s','%s','%s',origin_row_id,content_revision_id,1,'BATCH_INITIAL','EVALUATING',true,1,rule_version,repeat('9',64),'actor',created_at,started_at
                FROM push_row_evaluations WHERE source_run_id='%s' ORDER BY source_row_id LIMIT 1;
            """.formatted(profile,PROJECT,schema,run,PROJECT,run,profile,row,run,snapshot.job().id(),evaluation,run,run,row,snapshot.job().id()));
        return new ProfileRuntime(run,evaluation);
    }

    @Test void aReservedButNeverStartedAttemptCannotInvokeAfterCancellation() throws Exception {
        var snapshot=create(); operational().bootstrap(bootstrap(snapshot)).block();
        var queued=attempt(snapshot,0,1,200,100); assertThat(budget.reserve(queued).block().accepted()).isTrue();
        jobs.cancel(PROJECT,snapshot.job().id(),NOW.plusSeconds(2)).block();
        var recovered=budget.reserve(queued).block();
        assertThat(recovered.accepted()).isFalse(); assertThat(recovered.rejection()).isEqualTo(BudgetRejection.EXECUTION_CANCELLED);
        assertThat(count("push_semantic_budget_reservations")).isEqualTo(1);
        assertThat(recovered.snapshot().runReservedTokens()).isEqualTo(300);
        assertThat(database.sql("SELECT status FROM push_semantic_execution_approvals WHERE project_id=:project AND run_id=:run")
            .bind("project",PROJECT).bind("run",snapshot.job().id()).map((row,metadata)->row.get("status",String.class)).one().block()).isEqualTo("REVOKED");
    }

    @Test void forwardMigrationPreservesOwnerSecurityModeAndExistingExecuteAcl() {
        var flags=database.sql("""
            SELECT p.prosecdef AND p.proconfig @> ARRAY['search_path=pg_catalog, pg_temp']::text[]
                AND pg_get_userbyid(p.proowner)=current_user
                AND has_function_privilege('diagnostic_budget_reader',p.oid,'EXECUTE')
                AND NOT EXISTS (SELECT 1 FROM aclexplode(COALESCE(p.proacl,acldefault('f',p.proowner))) acl
                    WHERE acl.grantee=0 AND acl.privilege_type='EXECUTE') AS valid
            FROM pg_proc p WHERE p.oid='public.reserve_push_semantic_budget_attempt_schema_aware(uuid,uuid,uuid,uuid,uuid,uuid,character varying,integer,integer)'::regprocedure
            """).map((r,m)->r.get("valid",Boolean.class)).one().block();
        assertThat(flags).isTrue();
        assertThat(database.sql("""
            SELECT has_table_privilege('qa_runtime','push_evaluator_test_runs','SELECT,INSERT')
                AND has_column_privilege('qa_runtime','push_evaluator_test_runs','status','UPDATE')
                AND NOT has_column_privilege('qa_runtime','push_evaluator_test_runs','dependency_snapshot','UPDATE')
                AND NOT has_table_privilege('qa_runtime','push_evaluator_test_runs','DELETE,TRUNCATE')
                AND NOT has_table_privilege('qa_audit_query','push_evaluator_test_runs','SELECT')
                AND has_column_privilege('qa_runtime','push_evaluator_test_run_items','status','UPDATE')
                AND NOT has_column_privilege('qa_runtime','push_evaluator_test_run_items','execution_item_id','UPDATE') AS valid
            """).map((r,m)->r.get("valid",Boolean.class)).one().block()).isTrue();
    }

    @Test void diagnosticProviderAdmissionRequiresAnExplicitProjectBudget() throws Exception {
        execute("TRUNCATE push_project_semantic_budget_policies"); // This isolated Testcontainer only.
        var snapshot=create(); operational().bootstrap(bootstrap(snapshot)).block();
        var command=attempt(snapshot,0,1,100,100);
        assertThat(budget.reserve(command).block().rejection()).isEqualTo(BudgetRejection.PROJECT_BUDGET_NOT_CONFIGURED);
        assertThat(count("push_semantic_budget_reservations")).isZero();
    }

    @Test void twoDifferentRunsCannotRacePastOneProjectCallSlot() throws Exception {
        execute(policySql(2,1,1000,1,1000));
        var first=create(); var second=create("2".repeat(64));
        operational().bootstrap(bootstrap(first)).block(); operational().bootstrap(bootstrap(second)).block();
        var one=attempt(first,0,1,100,100); var two=attempt(second,0,1,100,100);
        var results=Flux.merge(budget.reserve(one),budget.reserve(two)).collectList().block(Duration.ofSeconds(30));
        assertThat(results).filteredOn(ReservationDecision::accepted).hasSize(1);
        assertThat(results).filteredOn(value->!value.accepted()).extracting(ReservationDecision::rejection)
            .containsExactly(BudgetRejection.PROJECT_CALL_BUDGET_EXHAUSTED);
        assertThat(count("push_semantic_budget_reservations")).isEqualTo(1);
        var accepted=budget.snapshot(PROJECT,one.runId(),one.rowEvaluationId()).block().runReservedCalls()==1?one:two;
        assertThat(budget.reserve(accepted).block().replay()).isTrue();
    }

    @Test void projectTokenLimitCountsUnknownReservationsAndSettlesConfirmedUsageOnce() throws Exception {
        execute(policySql(2,100,500,100,500));
        var snapshot=create(); operational().bootstrap(bootstrap(snapshot)).block();
        var first=attempt(snapshot,0,1,200,100); assertThat(budget.reserve(first).block().accepted()).isTrue();
        var next=attempt(snapshot,1,1,200,100);
        assertThat(budget.reserve(next).block().rejection()).isEqualTo(BudgetRejection.PROJECT_TOKEN_BUDGET_EXHAUSTED);
        budget.recordUsage(new UsageTelemetry(first.attemptId(),100,50)).block();
        assertThat(budget.reserve(next).block().accepted()).isTrue();
        assertThat(budget.recordUsage(new UsageTelemetry(first.attemptId(),100,50)).block().replay()).isTrue();
        assertThat(count("push_semantic_budget_reservations")).isEqualTo(2);
    }

    @Test void diagnosticSubtotalHasSeparateCallAndTokenCeilings() throws Exception {
        execute(policySql(2,100,10000,0,10000));
        var snapshot=create(); operational().bootstrap(bootstrap(snapshot)).block();
        var first=attempt(snapshot,0,1,100,100);
        assertThat(budget.reserve(first).block().rejection()).isEqualTo(BudgetRejection.DIAGNOSTIC_CALL_BUDGET_EXHAUSTED);
        execute(policySql(3,100,10000,100,100));
        assertThat(budget.reserve(first).block().rejection()).isEqualTo(BudgetRejection.DIAGNOSTIC_TOKEN_BUDGET_EXHAUSTED);
        assertThat(count("push_semantic_budget_reservations")).isZero();
    }

    @Test void lateUsageAboveReservationIsRecordedAndBlocksNewSpend() throws Exception {
        execute(policySql(2,100,400,100,400));
        var snapshot=create(); operational().bootstrap(bootstrap(snapshot)).block();
        var first=attempt(snapshot,0,1,100,100); budget.reserve(first).block();
        budget.recordUsage(new UsageTelemetry(first.attemptId(),500,100)).block();
        assertThat(budget.snapshot(PROJECT,first.runId(),first.rowEvaluationId()).block().runActualInputTokens()).isEqualTo(500);
        assertThat(budget.reserve(attempt(snapshot,1,1,1,1)).block().rejection()).isEqualTo(BudgetRejection.PROJECT_TOKEN_BUDGET_EXHAUSTED);
        assertThat(count("push_semantic_budget_reservations")).isEqualTo(1);
    }

    @Test void budgetPolicyHistoryAndRuntimeGrantsCannotRewriteOrRemoveEarlierLimits() throws Exception {
        execute(policySql(2,100,10000,10,1000));
        assertThatThrownBy(()->execute(policySql(2,9999,999999,9999,999999))).hasMessageContaining("PROJECT_BUDGET_REVISION_CONFLICT");
        assertThatThrownBy(()->execute("UPDATE push_project_semantic_budget_policies SET monthly_call_limit=9999"))
            .hasMessageContaining("history is immutable");
        assertThatThrownBy(()->execute("DELETE FROM push_project_semantic_budget_policies")).hasMessageContaining("history is immutable");
        assertThat(database.sql("""
            SELECT has_table_privilege('qa_runtime','push_project_semantic_budget_policies','SELECT,INSERT')
                AND NOT has_table_privilege('qa_runtime','push_project_semantic_budget_policies','UPDATE,DELETE,TRUNCATE')
                AND NOT has_table_privilege('qa_audit_query','push_project_semantic_budget_policies','SELECT')
                AND NOT has_function_privilege('qa_runtime','check_push_project_semantic_budget(uuid,uuid,bigint,timestamp with time zone)','EXECUTE') AS valid
            """).map((row,metadata)->row.get("valid",Boolean.class)).one().block()).isTrue();
    }

    @Test void sharedMemberAttributionsCannotMultiplyPhysicalSpend() throws Exception {
        var snapshot=create(); operational().bootstrap(bootstrap(snapshot)).block();
        var attempt=attempt(snapshot,0,1,100,100); budget.reserve(attempt).block();
        budget.recordUsage(new UsageTelemetry(attempt.attemptId(),10,20)).block();
        UUID rate=UUID.randomUUID();
        execute("""
            INSERT INTO push_evaluator_quality_rate_card_versions VALUES('%s','fixture','model','USD',1,2,now()-interval '1 day',NULL);
            INSERT INTO push_semantic_llm_exchanges VALUES('%s','%s','%s','%s','CONFIGURABLE_EVALUATOR_EXECUTE','fixture',true,10,20,'model');
            INSERT INTO push_evaluator_quality_attempt_attributions VALUES('%s','%s','%s','%s','%s','USD','ALLOCATED'),('%s','%s','%s','%s','%s','USD','ALLOCATED');
            """.formatted(rate,PROJECT,attempt.runId(),attempt.semanticBatchId(),attempt.attemptId(),PROJECT,attempt.runId(),attempt.attemptId(),VERSION,rate,
                PROJECT,attempt.runId(),attempt.attemptId(),id(177),rate));
        var projection=new PostgresPushProjectSemanticBudgetRepository(database,MAPPER,new R2dbcTransactionManager(factory)).read(PROJECT).block();
        assertThat(projection.total().reservedCalls()).isEqualTo(1);
        assertThat(projection.spend()).hasSize(2);
        for(var spend:projection.spend()) {
            assertThat(spend.physicalAttempts()).isEqualTo(1);
            assertThat(spend.confirmedCost()).isEqualByComparingTo("0.00005");
            assertThat(spend.unpricedAttempts()).isZero();
        }
    }

    @Test void missingPriceAndMissingTelemetryAreExplicitlyUnknownNotFree() throws Exception {
        var snapshot=create(); operational().bootstrap(bootstrap(snapshot)).block();
        var attempt=attempt(snapshot,0,1,100,100); budget.reserve(attempt).block();
        var projection=new PostgresPushProjectSemanticBudgetRepository(database,MAPPER,new R2dbcTransactionManager(factory)).read(PROJECT).block();
        assertThat(projection.total().heldTokens()).isEqualTo(200);
        assertThat(projection.total().pendingTelemetryCalls()).isEqualTo(1);
        assertThat(projection.spend()).hasSize(2).allSatisfy(spend->{
            assertThat(spend.unpricedAttempts()).isEqualTo(1); assertThat(spend.confirmedCost()).isNull(); assertThat(spend.currency()).isNull();
        });
    }

    private static String policySql(int revision,long calls,long tokens,long testCalls,long testTokens) {
        return "INSERT INTO push_project_semantic_budget_policies(project_id,revision,monthly_call_limit,monthly_token_limit,diagnostic_call_limit,diagnostic_token_limit,created_by) "
            +"VALUES('"+PROJECT+"',"+revision+","+calls+","+tokens+","+testCalls+","+testTokens+",'budget-fixture')";
    }

    @Test void diagnosticResultReadUsesRealSavedRowsWithoutAProfileOrOriginalDatasetInput() throws Exception {
        var snapshot=create(); operational().bootstrap(bootstrap(snapshot)).block();
        var lease=work().claimNext("saved-result",Duration.ofMinutes(5)).block();
        var item=work().nextItem(lease).block();
        var envelope=new com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultEnvelope(
            "CHECK_CLARITY",VERSION,7,"a".repeat(64),"STYLE",CONFIGURABLE_EVALUATOR_EXECUTE,
            com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultStatus.COMPLETED,
            true,"push-evaluator-result-envelope-v1","VIOLATION","TEST_SAVED_RESULT",java.math.BigDecimal.ZERO,null,null,"ADVISORY",
            null,null,java.util.List.of(),null,
            com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorApplicability.APPLICABLE,
            com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorExecutionStatus.COMPLETED,
            null,null,null,null);
        completion().complete(lease,item,envelope,null).block();
        execute("UPDATE push_evaluation_rows SET source_state='EXPIRED'; UPDATE push_quality_dataset_revision_items SET input_snapshot=NULL");
        var history=new PostgresPushEvaluatorExecutionHistoryRepository(database,MAPPER);
        var view=resultReader(history).read(PROJECT,"CHECK_CLARITY",VERSION,snapshot.job().id()).block();
        assertThat(view.items()).hasSize(3);
        assertThat(view.items().getFirst().availability()).isEqualTo(PushEvaluatorTestResultService.Availability.SAVED);
        assertThat(view.items().getFirst().sourceState()).isEqualTo("EXPIRED");
        assertThat(view.items().getFirst().executionItemId()).isEqualTo(item.executionItemId());
        assertThat(view.items().getFirst().result().path("score").decimalValue()).isEqualByComparingTo("0");
        assertThat(view.items().getFirst().result().path("outcomeCode").asText()).isEqualTo("VIOLATION");
        assertThat(view.items().subList(1,3)).allSatisfy(value->{
            assertThat(value.availability()).isEqualTo(PushEvaluatorTestResultService.Availability.NOT_PRODUCED);
            assertThat(value.result()).isNull();
        });
        assertThat(database.sql("SELECT profile_id IS NULL AS unbound FROM push_evaluation_runs WHERE id=:run")
            .bind("run",snapshot.job().id()).map((row,metadata)->row.get("unbound",Boolean.class)).one().block()).isTrue();
        assertThat(count("push_semantic_stage_attempts")).isZero();
    }

    @Test void resultProjectionHoldsTheManifestLockUntilAllSavedRowsAreRead() throws Exception {
        var snapshot=create(); operational().bootstrap(bootstrap(snapshot)).block();
        var real=new PostgresPushEvaluatorExecutionHistoryRepository(database,MAPPER);
        var entered=reactor.core.publisher.Sinks.<Void>one();
        var release=reactor.core.publisher.Sinks.<Void>one();
        var delayed=org.mockito.Mockito.mock(PushEvaluatorExecutionHistoryPort.class);
        org.mockito.Mockito.when(delayed.findRows(PROJECT,"CHECK_CLARITY",snapshot.job().id())).thenReturn(
            reactor.core.publisher.Flux.defer(()->{ entered.tryEmitEmpty(); return release.asMono().thenMany(real.findRows(PROJECT,"CHECK_CLARITY",snapshot.job().id())); }));
        var reading=resultReader(delayed).read(PROJECT,"CHECK_CLARITY",VERSION,snapshot.job().id()).toFuture();
        try {
            entered.asMono().block(Duration.ofSeconds(5));
            var cancelling=jobs.cancel(PROJECT,snapshot.job().id(),NOW.plusSeconds(1)).toFuture();
            try {
                var locked=Mono.defer(()->database.sql("""
                    SELECT EXISTS(SELECT 1 FROM pg_stat_activity WHERE wait_event_type='Lock'
                        AND query LIKE '%push_evaluator_test_runs%') AS waiting
                    """).map((row,metadata)->row.get("waiting",Boolean.class)).one())
                    .repeatWhen(completed->completed.delayElements(Duration.ofMillis(20)))
                    .filter(Boolean.TRUE::equals).next().block(Duration.ofSeconds(5));
                assertThat(locked).isTrue(); assertThat(cancelling).isNotDone();
                release.tryEmitEmpty();
                assertThat(reading.get(5,java.util.concurrent.TimeUnit.SECONDS).snapshot().job().status()).isEqualTo(Status.PREPARING);
                assertThat(cancelling.get(5,java.util.concurrent.TimeUnit.SECONDS).job().status()).isEqualTo(Status.CANCELLED);
            } finally { release.tryEmitEmpty(); }
        } finally { release.tryEmitEmpty(); reading.cancel(true); }
    }

    @Test void attemptProjectionHoldsTheDiagnosticManifestLockThroughItsRead() throws Exception {
        var snapshot=create();
        var entered=reactor.core.publisher.Sinks.<Void>one();
        var release=reactor.core.publisher.Sinks.<Void>one();
        var delayed=org.mockito.Mockito.mock(PushEvaluatorExecutionHistoryPort.class);
        org.mockito.Mockito.when(delayed.findAttemptLineage(PROJECT,snapshot.job().id(),VERSION)).thenReturn(
            reactor.core.publisher.Flux.defer(()->{ entered.tryEmitEmpty(); return release.asMono().thenMany(reactor.core.publisher.Flux.empty()); }));
        var reading=resultReader(delayed).readAttempts(PROJECT,"CHECK_CLARITY",VERSION,snapshot.job().id()).toFuture();
        try {
            entered.asMono().block(Duration.ofSeconds(5));
            var cancelling=jobs.cancel(PROJECT,snapshot.job().id(),NOW.plusSeconds(1)).toFuture();
            try {
                var locked=Mono.defer(()->database.sql("""
                    SELECT EXISTS(SELECT 1 FROM pg_stat_activity WHERE wait_event_type='Lock'
                        AND query LIKE '%push_evaluator_test_runs%') AS waiting
                    """).map((row,metadata)->row.get("waiting",Boolean.class)).one())
                    .repeatWhen(completed->completed.delayElements(Duration.ofMillis(20)))
                    .filter(Boolean.TRUE::equals).next().block(Duration.ofSeconds(5));
                assertThat(locked).isTrue(); assertThat(cancelling).isNotDone();
                release.tryEmitEmpty();
                var read=reading.get(5,java.util.concurrent.TimeUnit.SECONDS);
                assertThat(read.snapshot().job().status()).isEqualTo(Status.PREPARING);
                assertThat(read.attempts()).isEmpty();
                assertThat(cancelling.get(5,java.util.concurrent.TimeUnit.SECONDS).job().status()).isEqualTo(Status.CANCELLED);
            } finally { release.tryEmitEmpty(); }
        } finally { release.tryEmitEmpty(); reading.cancel(true); }
    }

    private PushEvaluatorTestResultService resultReader(PushEvaluatorExecutionHistoryPort history) {
        // Authorization is exercised by DiagnosticHttpTest. This seam delegates to
        // the real locked manifest repository inside the service's outer transaction.
        var authorized=org.mockito.Mockito.mock(PushEvaluatorTestRunService.class);
        org.mockito.Mockito.when(authorized.read(org.mockito.ArgumentMatchers.eq(PROJECT),org.mockito.ArgumentMatchers.eq("CHECK_CLARITY"),
            org.mockito.ArgumentMatchers.eq(VERSION),org.mockito.ArgumentMatchers.any())).thenAnswer(invocation->jobs.find(PROJECT,invocation.getArgument(3)));
        return new PushEvaluatorTestResultService(authorized,history,new R2dbcTransactionManager(factory));
    }

    @Test void diagnosticHistoryReadsRealManifestBeforeAnchorAndAfterSourceExpiry() throws Exception {
        var snapshot = create();
        var reader = new PostgresPushEvaluatorDiagnosticHistoryRepository(database);
        var query = new PushEvaluatorDiagnosticHistoryPort.Query(PROJECT,"CHECK_CLARITY",7,VERSION,null,null,null,null,null,null,25);
        var preparing = reader.list(query).single().block();
        assertThat(preparing.runId()).isEqualTo(snapshot.job().id());
        assertThat(preparing.status()).isEqualTo("PREPARING"); assertThat(preparing.queuedRows()).isEqualTo(3);
        assertThat(preparing.sourceState()).isEqualTo("UNKNOWN"); assertThat(preparing.startedAt()).isNull();
        assertThat(count("push_evaluation_runs")).isZero();
        operational().bootstrap(bootstrap(snapshot)).block();
        execute("UPDATE push_evaluation_runs SET source_state='EXPIRED'; UPDATE push_quality_dataset_revision_items SET input_snapshot=NULL");
        var anchored = reader.list(query).single().block();
        assertThat(anchored.runId()).isEqualTo(preparing.runId());
        assertThat(anchored.createdAt()).isEqualTo(preparing.createdAt());
        assertThat(anchored.sourceState()).isEqualTo("EXPIRED");
        assertThat(MAPPER.writeValueAsString(anchored)).doesNotContain("PRIVATE_INPUT_SENTINEL", "PRIVATE_ARTIFACT_SENTINEL", "executionMaterial", "oracle");
        jobs.cancel(PROJECT,snapshot.job().id(),NOW.plusSeconds(2)).block();
        var cancelled = reader.list(query).single().block();
        assertThat(cancelled.status()).isEqualTo("CANCELLED"); assertThat(cancelled.cancelledRows()).isEqualTo(3);
    }

    private Snapshot create() { return create("1".repeat(64)); }
    private Snapshot create(String idempotencyKey) {
        var binding=new EvaluatorBinding("CHECK_CLARITY","STYLE",CONFIGURABLE_EVALUATOR_EXECUTE,VERSION,7,"a".repeat(64),
            "global-evaluator-version:"+VERSION+":7","b".repeat(64),RuntimeConfiguration.DEFAULT_LLM);
        var material=new PushEvaluatorExecutionMaterial(PushEvaluatorExecutionMaterial.VERSION,PROJECT,List.of(binding),EvaluatorPromptLineage.materialized(List.of(binding),"b".repeat(64)));
        var task=CONTRACTS.require(CONFIGURABLE_EVALUATOR_EXECUTE,binding.executionConfiguration().output().schemaVersion());
        var dependencies=new PushEvaluatorTestDependencies(PushEvaluatorTestDependencies.VERSION,PROJECT,VERSION,
            PushEvaluatorTestDependencies.materialFingerprint(material),ExecutionMechanism.LLM,
            PushSemanticResolvedInferenceManifest.resolve(CONFIGURABLE_EVALUATOR_EXECUTE,ModelConfiguration.DEFAULT),
            new TransportConfiguration("push-semantic-http-transport-v1",180000,10000,262144),
            new PushEvaluatorTestDependencies.Capability("test-capability-v1","d".repeat(64)),List.of(),
            Map.of("rubricVersion",task.rubric().rubricVersion(),"rubricDigest",task.rubric().rubricDigest(),"baseOutputSchemaDigest",task.outputSchema().schemaDigest(),
                "outputContractVersion",task.outputSchema().outputContractVersion(),"batchSanitizerVersion",PushSemanticBatchSanitizer.VERSION),null);
        return jobs.create(new Create(UUID.randomUUID(),PROJECT,DATASET,REVISION,material,dependencies,List.of(id(17),id(42),id(98)),idempotencyKey,"actor",NOW)).block();
    }
    private Bootstrap bootstrap(Snapshot snapshot) {
        return new Bootstrap(PushEvaluatorTestRuntimeSnapshot.freeze(snapshot.job(),CONTRACTS,NOW,NOW.plusSeconds(3600)),
            snapshot.items().stream().map(item->new Input(item.executionItemId(),"5".repeat(64),"6".repeat(64),"encrypted:PRIVATE_ARTIFACT_SENTINEL:"+item.executionItemId())).toList());
    }
    private ReservationCommand attempt(Snapshot snapshot,int row,int number,int input,int output) throws Exception {
        if (number==1) jobs.claimNext(PROJECT,snapshot.job().id(),NOW.plusSeconds(1)).block();
        UUID evaluation=PushEvaluatorTestRuntimeSnapshot.evaluationId(snapshot.items().get(row).executionItemId());
        return persistAttempt(snapshot.job().id(),evaluation,number,input,output);
    }
    private ReservationCommand persistAttempt(UUID run,UUID evaluation,int number,int input,int output) throws Exception {
        UUID batch=UUID.randomUUID(),execution=UUID.randomUUID(),attempt=UUID.randomUUID();
        execute("""
            INSERT INTO push_semantic_stage_attempts(id,project_id,run_id,row_evaluation_id,semantic_batch_id,semantic_execution_id,
                semantic_task_type,attempt_number,status,model_fingerprint,prompt_version,rubric_version,output_schema_version,input_fingerprint,started_at)
            VALUES('%s','%s','%s','%s','%s','%s','CONFIGURABLE_EVALUATOR_EXECUTE',%s,'QUEUED',repeat('d',64),'test-prompt','test-rubric','test-schema',repeat('a',64),now())
            """.formatted(attempt,PROJECT,run,evaluation,batch,execution,number));
        return new ReservationCommand(PROJECT,run,evaluation,batch,execution,attempt,CONFIGURABLE_EVALUATOR_EXECUTE,input,output);
    }
    private static PostgresPushEvaluatorTestOperationalRepository operational() { return new PostgresPushEvaluatorTestOperationalRepository(database,jobs,MAPPER,new R2dbcTransactionManager(factory)); }
    private static PostgresPushEvaluatorTestWorkRepository work() { return new PostgresPushEvaluatorTestWorkRepository(database,jobs,new R2dbcTransactionManager(factory)); }
    private static PostgresPushEvaluatorTestCompletionRepository completion() { return new PostgresPushEvaluatorTestCompletionRepository(database,jobs,work(),MAPPER,new R2dbcTransactionManager(factory)); }
    private static void executeBlock(Statement sql,String file,String label) throws Exception {
        String source=migration(file),end="$"+label+"$;"; int start=source.indexOf("DO $"+label+"$");
        assertThat(start).isNotNegative(); sql.execute(source.substring(start,source.indexOf(end,start)+end.length()));
    }
    private static String migration(String file) throws Exception { return Files.readString(Path.of("src/main/resources/db/migration",file)); }
    private static void execute(String command) throws Exception { try(var connection=connection();var sql=connection.createStatement()) { sql.execute(command); } }
    private static Connection connection() throws Exception { return DriverManager.getConnection(POSTGRES.getJdbcUrl(),POSTGRES.getUsername(),POSTGRES.getPassword()); }
    private static long count(String table) { return database.sql("SELECT count(*) AS n FROM "+table).map((r,m)->r.get("n",Long.class)).one().block(); }
    private static UUID id(int suffix) { return UUID.fromString("72000000-0000-4000-8000-%012d".formatted(suffix)); }
    private static Instant eventTime(int seconds) { var now=Instant.now(); return now.isAfter(NOW.plusSeconds(seconds))?now:NOW.plusSeconds(seconds); }
}
