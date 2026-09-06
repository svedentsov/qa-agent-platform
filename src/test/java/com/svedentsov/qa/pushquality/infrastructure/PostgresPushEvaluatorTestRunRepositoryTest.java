package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorExecutionMaterial;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestDependencies;
import com.svedentsov.qa.pushquality.application.PushSemanticResolvedInferenceManifest;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.TransportConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestRunPort.*;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorPromptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Flux;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;
import static org.assertj.core.api.Assertions.*;

/** Real V777 over scoped baseline tables, deliberately without any oracle or profile table. */
@Tag("push-quality-postgres")
class PostgresPushEvaluatorTestRunRepositoryTest {
    private static final UUID PROJECT = id(1), DATASET = id(2), REVISION = id(3), VERSION = id(4);
    private static final String CODE = "CHECK_CLARITY";
    private static final Instant NOW = Instant.parse("2026-09-07T00:00:00Z");
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
    private static ConnectionFactory factory;
    private static PostgresPushEvaluatorTestRunRepository repository;

    @BeforeAll static void prepare() throws Exception {
        POSTGRES.start();
        try (var connection = connection(); var sql = connection.createStatement()) {
            sql.execute("""
                CREATE TABLE push_quality_datasets(id UUID PRIMARY KEY, project_id UUID NOT NULL,
                    status TEXT NOT NULL, purpose TEXT NOT NULL, UNIQUE(id,project_id));
                CREATE TABLE push_quality_dataset_revisions(id UUID PRIMARY KEY, project_id UUID NOT NULL,
                    dataset_id UUID NOT NULL, purpose TEXT NOT NULL, UNIQUE(id,project_id,dataset_id));
                CREATE TABLE push_quality_dataset_revision_items(revision_id UUID NOT NULL,item_id UUID NOT NULL,
                    project_id UUID NOT NULL,dataset_id UUID NOT NULL,ordinal INTEGER NOT NULL,
                    item_revision BIGINT NOT NULL,input_snapshot JSONB NOT NULL,PRIMARY KEY(revision_id,item_id),
                    UNIQUE(revision_id,item_id,project_id,dataset_id));
                CREATE TABLE push_evaluator_template_versions(id UUID PRIMARY KEY,evaluator_code TEXT NOT NULL,version_number INTEGER NOT NULL,
                    UNIQUE(id,evaluator_code));
                CREATE FUNCTION reject_pushquality_append_only_mutation() RETURNS TRIGGER LANGUAGE plpgsql AS $$
                    BEGIN RAISE EXCEPTION 'append only' USING ERRCODE='23514'; END; $$;
                """);
            // Exercise pg_get_functiondef upgrades after Windows CRLF installation;
            // the modular full-schema fixture independently covers normal LF input.
            sql.execute(Files.readString(Path.of("src/main/resources/db/migration/V777__Persist_standalone_evaluator_test_selection.sql"))
                .replace("\r\n","\n").replace("\n","\r\n"));
            sql.execute("""
                CREATE TABLE push_row_evaluations(id UUID,project_id UUID,source_run_id UUID,source_row_id UUID);
                CREATE TABLE push_semantic_stage_attempts(row_evaluation_id UUID,status TEXT);
                """);
            String cancellation=Files.readString(Path.of("src/main/resources/db/migration/V784__Reconcile_source_independent_diagnostic_cancellation.sql"));
            sql.execute(cancellation.substring(0,cancellation.indexOf("-- New attempts")));
        }
        factory = ConnectionFactories.get("r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
            + POSTGRES.getPassword() + "@" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432)
            + "/" + POSTGRES.getDatabaseName());
        repository = freshRepository();
    }

    @AfterAll static void stop() { POSTGRES.stop(); }

    @BeforeEach void fixtures() throws Exception {
        try (var connection = connection(); var sql = connection.createStatement()) {
            sql.execute("TRUNCATE push_evaluator_test_run_items,push_evaluator_test_runs,push_quality_dataset_revision_items,"
                + "push_quality_dataset_revisions,push_quality_datasets,push_evaluator_template_versions");
            sql.execute("INSERT INTO push_quality_datasets VALUES ('" + DATASET + "','" + PROJECT + "','ACTIVE','CALIBRATION')");
            sql.execute("INSERT INTO push_quality_dataset_revisions VALUES ('" + REVISION + "','" + PROJECT + "','" + DATASET + "','CALIBRATION')");
            sql.execute("INSERT INTO push_evaluator_template_versions VALUES ('" + VERSION + "','" + CODE + "',7)");
            try (var insert = connection.prepareStatement("INSERT INTO push_quality_dataset_revision_items VALUES (?,?,?,?,?,?,?::jsonb)")) {
                for (int ordinal = 1; ordinal <= 100; ordinal++) {
                    insert.setObject(1, REVISION); insert.setObject(2, itemId(ordinal)); insert.setObject(3, PROJECT);
                    insert.setObject(4, DATASET); insert.setInt(5, ordinal); insert.setLong(6, ordinal + 10L);
                    insert.setString(7, "{\"title\":\"row-" + ordinal + "\",\"body\":\"frozen input\"}"); insert.addBatch();
                }
                insert.executeBatch();
            }
        }
    }

    @Test void threeOfOneHundredPersistExactOrdinalsAcrossRepositoryRestartWithoutProfileOrOracle() {
        var created = repository.create(command("1".repeat(64), List.of(itemId(17), itemId(42), itemId(98)))).block();
        var restarted = freshRepository();
        var restored = restarted.find(PROJECT, created.job().id()).block();
        assertThat(restored).isEqualTo(created);
        assertThat(restored.items()).extracting(SelectedItem::executionOrdinal).containsExactly(1, 2, 3);
        assertThat(restored.items()).extracting(SelectedItem::frozenOrdinal).containsExactly(17, 42, 98);
        assertThat(restored.items()).extracting(SelectedItem::frozenItemRevision).containsExactly(27L, 52L, 108L);
        assertThat(restored.job().executionScope()).isEqualTo("EVALUATOR_VERSION");
        assertThat(restored.job().executionKind()).isEqualTo("EVALUATOR_TEST");
        assertThat(restored.job().evidenceRole()).isEqualTo("DIAGNOSTIC");
        assertThat(restored.job().dependencies()).isEqualTo(created.job().dependencies());
        assertThat(restored.job().dependencies().transport().responseTimeoutMillis()).isEqualTo(180000);
        assertThat(restored.job().dependencies().capability().runtimeFingerprint()).isEqualTo("d".repeat(64));
        var inputs = restarted.loadInputs(PROJECT, created.job().id()).collectList().block();
        assertThat(inputs).hasSize(3).extracting(input -> input.selection().frozenOrdinal()).containsExactly(17, 42, 98);
        assertThat(inputs.get(1).inputJson()).contains("row-42").doesNotContain("row-41");
        assertThat(inputs.get(1).toString()).doesNotContain("frozen input", "row-42");
    }

    @Test void duplicateConcurrentCreateCommitsOneJobAndOneSelection() {
        var ids = List.of(itemId(17), itemId(42), itemId(98));
        var results = Flux.merge(repository.create(command("2".repeat(64), ids)),
            repository.create(command("2".repeat(64), ids))).collectList().block(Duration.ofSeconds(30));
        assertThat(results).hasSize(2);
        assertThat(results.get(0)).isEqualTo(results.get(1));
        assertThat(count("push_evaluator_test_runs")).isEqualTo(1);
        assertThat(count("push_evaluator_test_run_items")).isEqualTo(3);
    }

    @Test void runningItemCancellationRequiresPriorRequestAndKeepsOriginalStart() {
        var created=repository.create(command("c".repeat(64),List.of(itemId(17),itemId(42)))).block();
        var running=repository.claimNext(PROJECT,created.job().id(),NOW.plusSeconds(1)).block();
        assertThatThrownBy(()->repository.finish(PROJECT,created.job().id(),running.itemId(),running.stateRevision(),
            ItemStatus.CANCELLED,null,NOW.plusSeconds(2)).block()).hasMessageContaining("TEST_ITEM_STATE_CONFLICT");
        repository.cancel(PROJECT,created.job().id(),NOW.plusSeconds(2)).block();
        var cancelled=repository.finish(PROJECT,created.job().id(),running.itemId(),running.stateRevision(),
            ItemStatus.CANCELLED,null,NOW.plusSeconds(3)).block();
        assertThat(cancelled.job().status()).isEqualTo(Status.CANCELLED);
        assertThat(cancelled.items().getFirst().startedAt()).isEqualTo(running.startedAt());
        assertThat(cancelled.items().getFirst().failureCode()).isNull();
        assertThat(cancelled.items().get(1).startedAt()).isNull();
        assertThat(repository.finish(PROJECT,created.job().id(),running.itemId(),running.stateRevision(),
            ItemStatus.CANCELLED,null,NOW.plusSeconds(4)).block()).isEqualTo(cancelled);
    }

    @Test void databaseRefusesCancellingARunningItemWithUnsettledAttempts() throws Exception {
        var created=repository.create(command("d".repeat(64),List.of(itemId(17)))).block();
        var running=repository.claimNext(PROJECT,created.job().id(),NOW.plusSeconds(1)).block();
        var requested=repository.cancel(PROJECT,created.job().id(),NOW.plusSeconds(2)).block();
        UUID evaluation=UUID.randomUUID();
        try(var connection=connection();var sql=connection.createStatement()) {
            sql.execute("INSERT INTO push_row_evaluations VALUES('%s','%s','%s','%s')".formatted(evaluation,PROJECT,created.job().id(),running.executionItemId()));
            sql.execute("INSERT INTO push_semantic_stage_attempts VALUES('%s','RUNNING')".formatted(evaluation));
        }
        assertThatThrownBy(()->repository.finish(PROJECT,created.job().id(),running.itemId(),running.stateRevision(),
            ItemStatus.CANCELLED,null,NOW.plusSeconds(3)).block()).hasMessageContaining("Diagnostic cancellation requires settled attempts");
        assertThat(repository.find(PROJECT,created.job().id()).block()).isEqualTo(requested);
    }

    @Test void idempotencySurvivesMaterialDeserializationAndUnorderedOutcomeSets() {
        var command = command("2".repeat(64), List.of(itemId(17)));
        var created = repository.create(command).block();
        var roundTrip = freshRepository().find(PROJECT, created.job().id()).block().job();
        var replay = new Create(UUID.randomUUID(), PROJECT, DATASET, REVISION, roundTrip.material(),
            roundTrip.dependencies(), command.itemIds(), command.idempotencyKeyHash(), "actor", NOW.plusSeconds(1));
        assertThat(repository.create(replay).block()).isEqualTo(created);
    }

    @Test void sameKeyWithDifferentSelectionOrOrderConflicts() {
        repository.create(command("3".repeat(64), List.of(itemId(17), itemId(42)))).block();
        assertThatThrownBy(() -> repository.create(command("3".repeat(64), List.of(itemId(42), itemId(17)))).block())
            .hasMessageContaining("TEST_IDEMPOTENCY_CONFLICT");
        assertThatThrownBy(() -> repository.create(command("3".repeat(64), List.of(itemId(17)))).block())
            .hasMessageContaining("TEST_IDEMPOTENCY_CONFLICT");
        assertThat(count("push_evaluator_test_runs")).isEqualTo(1);
    }

    @Test void unknownSelectedItemRollsBackTheEntireManifest() {
        assertThatThrownBy(() -> repository.create(command("4".repeat(64), List.of(itemId(17), itemId(101)))).block())
            .hasMessageContaining("TEST_SELECTED_INPUT_UNAVAILABLE");
        assertThat(count("push_evaluator_test_runs")).isZero();
        assertThat(count("push_evaluator_test_run_items")).isZero();
    }

    @Test void emptyDuplicateAndOversizedSelectionsNeverCreateAJob() {
        assertThatThrownBy(() -> command("4".repeat(64), List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> command("4".repeat(64), List.of(itemId(17), itemId(17))))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> command("4".repeat(64), java.util.stream.IntStream.rangeClosed(1,21)
            .mapToObj(PostgresPushEvaluatorTestRunRepositoryTest::itemId).toList()))
            .isInstanceOf(IllegalArgumentException.class);
        assertThat(count("push_evaluator_test_runs")).isZero();
    }

    @Test void directDatabaseInsertCannotCommitAnIncompleteSelection() {
        repository.create(command("1".repeat(64), List.of(itemId(17)))).block();
        assertThatThrownBy(() -> execute("""
            INSERT INTO push_evaluator_test_runs(id,project_id,dataset_id,dataset_revision_id,evaluator_code,
                evaluator_version_id,execution_material,dependency_snapshot,dependency_fingerprint,request_fingerprint,idempotency_key_hash,
                dataset_purpose,selection_mode,attempt,item_count,created_by,created_at,updated_at)
            SELECT gen_random_uuid(),project_id,dataset_id,dataset_revision_id,evaluator_code,evaluator_version_id,
                execution_material,dependency_snapshot,dependency_fingerprint,request_fingerprint,repeat('2',64),dataset_purpose,
                selection_mode,attempt,item_count,created_by,created_at,updated_at FROM push_evaluator_test_runs
            """)).hasMessageContaining("Diagnostic selection must be persisted atomically");
        assertThat(count("push_evaluator_test_runs")).isEqualTo(1);
    }

    @Test void foreignRevisionAndProjectCannotBeReadClaimedCancelledOrRetried() {
        var command = command("5".repeat(64), List.of(itemId(17)));
        var job = repository.create(command).block().job();
        assertThat(repository.find(id(99), job.id()).block()).isNull();
        assertThatThrownBy(() -> repository.claimNext(id(99), job.id(), NOW).block()).hasMessageContaining("TEST_RUN_NOT_FOUND");
        assertThatThrownBy(() -> repository.cancel(id(99), job.id(), NOW).block()).hasMessageContaining("TEST_RUN_NOT_FOUND");
        assertThatThrownBy(() -> repository.retryFailed(id(99), job.id(), "6".repeat(64), "actor", NOW).block())
            .hasMessageContaining("TEST_RUN_NOT_FOUND");
        assertThatThrownBy(() -> repository.loadInputs(id(99), job.id()).collectList().block())
            .hasMessageContaining("TEST_RUN_NOT_FOUND");
        assertThatThrownBy(() -> repository.create(new Create(UUID.randomUUID(), PROJECT, DATASET, id(99),
            command.material(), command.dependencies(), command.itemIds(), "6".repeat(64), "actor", NOW)).block())
            .hasMessageContaining("TEST_SELECTED_INPUT_UNAVAILABLE");
    }

    @ParameterizedTest @ValueSource(strings = {"HELD_OUT","SCREENING","PRODUCTION_MONITORING"})
    void protectedDatasetPurposesNeverBecomeDiagnosticJobs(String purpose) throws Exception {
        execute("UPDATE push_quality_datasets SET purpose='" + purpose + "'");
        execute("UPDATE push_quality_dataset_revisions SET purpose='" + purpose + "'");
        assertThatThrownBy(() -> repository.create(command("7".repeat(64), List.of(itemId(17)))).block())
            .hasMessageContaining("TEST_SELECTED_INPUT_UNAVAILABLE");
        assertThat(count("push_evaluator_test_runs")).isZero();
    }

    @Test void purposeDriftOrEncryptedSourceFailsWholeInputProjection() throws Exception {
        var job = repository.create(command("8".repeat(64), List.of(itemId(17), itemId(42)))).block().job();
        execute("UPDATE push_quality_datasets SET purpose='HELD_OUT'");
        assertThatThrownBy(() -> repository.loadInputs(PROJECT, job.id()).collectList().block())
            .hasMessageContaining("TEST_SELECTED_INPUT_UNAVAILABLE");
        execute("UPDATE push_quality_datasets SET purpose='CALIBRATION'");
        execute("UPDATE push_quality_dataset_revision_items SET input_snapshot=input_snapshot || '{\"artifactLocator\":\"private-pointer\"}'::jsonb WHERE ordinal=42");
        assertThatThrownBy(() -> repository.loadInputs(PROJECT, job.id()).collectList().block())
            .hasMessageContaining("TEST_SELECTED_INPUT_UNAVAILABLE").hasMessageNotContaining("private-pointer");
        assertThat(repository.find(PROJECT, job.id()).block().items()).hasSize(2);
    }

    @Test void concurrentClaimsAreUniqueAndRecoverAsRunningWithStableExecutionIds() {
        var job = repository.create(command("9".repeat(64), List.of(itemId(17), itemId(42), itemId(98)))).block().job();
        var claimed = Flux.merge(repository.claimNext(PROJECT, job.id(), NOW.plusSeconds(1)),
            repository.claimNext(PROJECT, job.id(), NOW.plusSeconds(1)), repository.claimNext(PROJECT, job.id(), NOW.plusSeconds(1)),
            repository.claimNext(PROJECT, job.id(), NOW.plusSeconds(1))).collectList().block(Duration.ofSeconds(30));
        assertThat(claimed).hasSize(3).extracting(SelectedItem::executionItemId).doesNotHaveDuplicates();
        var restored = freshRepository().find(PROJECT, job.id()).block();
        assertThat(restored.items()).allSatisfy(item -> assertThat(item.status()).isEqualTo(ItemStatus.RUNNING));
        assertThat(restored.items()).extracting(SelectedItem::executionItemId)
            .containsExactlyInAnyOrderElementsOf(claimed.stream().map(SelectedItem::executionItemId).toList());
    }

    @Test void failedOnlyRetryCreatesOneChildRowAndNeverRequeuesSuccessfulRows() {
        var parent = finishThreeRows();
        assertThat(parent.job().status()).isEqualTo(Status.PARTIAL);
        var child = repository.retryFailed(PROJECT, parent.job().id(), "b".repeat(64), "actor", NOW.plusSeconds(4)).block();
        assertThat(child.job().parentRunId()).isEqualTo(parent.job().id());
        assertThat(child.job().selectionMode()).isEqualTo(SelectionMode.FAILED_ONLY);
        assertThat(child.job().attempt()).isEqualTo(2);
        assertThat(child.job().material()).isEqualTo(parent.job().material());
        assertThat(child.job().dependencyFingerprint()).isEqualTo(parent.job().dependencyFingerprint());
        assertThat(child.job().dependencies()).isEqualTo(parent.job().dependencies());
        assertThat(child.items()).singleElement().satisfies(item -> {
            assertThat(item.itemId()).isEqualTo(itemId(42)); assertThat(item.frozenOrdinal()).isEqualTo(42);
            assertThat(item.executionOrdinal()).isEqualTo(1); assertThat(item.status()).isEqualTo(ItemStatus.QUEUED);
        });
        assertThat(repository.retryFailed(PROJECT, parent.job().id(), "b".repeat(64), "actor", NOW.plusSeconds(5)).block())
            .isEqualTo(child);
        assertThat(repository.find(PROJECT, parent.job().id()).block()).isEqualTo(parent);
    }

    @Test void retryRejectsActiveParentOrParentWithoutFailedRows() {
        var job = repository.create(command("c".repeat(64), List.of(itemId(17)))).block().job();
        assertThatThrownBy(() -> repository.retryFailed(PROJECT, job.id(), "d".repeat(64), "actor", NOW).block())
            .hasMessageContaining("TEST_PARENT_NOT_TERMINAL");
        var item = repository.claimNext(PROJECT, job.id(), NOW.plusSeconds(1)).block();
        repository.finish(PROJECT, job.id(), item.itemId(), item.stateRevision(), ItemStatus.COMPLETED, null, NOW.plusSeconds(2)).block();
        assertThatThrownBy(() -> repository.retryFailed(PROJECT, job.id(), "d".repeat(64), "actor", NOW.plusSeconds(3)).block())
            .hasMessageContaining("TEST_NO_FAILED_ITEMS");
    }

    @Test void cancelBeforeClaimIsIdempotentAndBlocksAllNewClaims() {
        var job = repository.create(command("d".repeat(64), List.of(itemId(17), itemId(42)))).block().job();
        var cancelled = repository.cancel(PROJECT, job.id(), NOW.plusSeconds(1)).block();
        assertThat(cancelled.job().status()).isEqualTo(Status.CANCELLED);
        assertThat(cancelled.items()).allSatisfy(item -> assertThat(item.status()).isEqualTo(ItemStatus.CANCELLED));
        assertThat(repository.cancel(PROJECT, job.id(), NOW.plusSeconds(2)).block()).isEqualTo(cancelled);
        assertThat(repository.claimNext(PROJECT, job.id(), NOW.plusSeconds(2)).block()).isNull();
    }

    @Test void cancelKeepsCompletedAndInFlightRowsUntilInFlightCompletion() {
        var job = repository.create(command("e".repeat(64), List.of(itemId(17), itemId(42), itemId(98)))).block().job();
        var first = repository.claimNext(PROJECT, job.id(), NOW.plusSeconds(1)).block();
        var second = repository.claimNext(PROJECT, job.id(), NOW.plusSeconds(1)).block();
        var finished = repository.finish(PROJECT, job.id(), first.itemId(), first.stateRevision(), ItemStatus.COMPLETED, null, NOW.plusSeconds(2)).block();
        var cancelling = repository.cancel(PROJECT, job.id(), NOW.plusSeconds(3)).block();
        assertThat(cancelling.job().status()).isEqualTo(Status.CANCEL_REQUESTED);
        assertThat(cancelling.items().getFirst()).isEqualTo(finished.items().getFirst());
        assertThat(cancelling.items().get(1).status()).isEqualTo(ItemStatus.RUNNING);
        assertThat(cancelling.items().get(2).status()).isEqualTo(ItemStatus.CANCELLED);
        assertThat(repository.claimNext(PROJECT, job.id(), NOW.plusSeconds(3)).block()).isNull();
        var cancelled = repository.finish(PROJECT, job.id(), second.itemId(), second.stateRevision(), ItemStatus.FAILED,
            "PROVIDER_TIMEOUT", NOW.plusSeconds(4)).block();
        assertThat(cancelled.job().status()).isEqualTo(Status.CANCELLED);
        assertThat(cancelled.items().get(1).failureCode()).isEqualTo("PROVIDER_TIMEOUT");
        assertThat(repository.finish(PROJECT, job.id(), second.itemId(), second.stateRevision(), ItemStatus.FAILED,
            "PROVIDER_TIMEOUT", NOW.plusSeconds(5)).block()).isEqualTo(cancelled);
    }

    @Test void staleOrConflictingCompletionCannotOverwriteResults() {
        var job = repository.create(command("f".repeat(64), List.of(itemId(17)))).block().job();
        var item = repository.claimNext(PROJECT, job.id(), NOW.plusSeconds(1)).block();
        assertThatThrownBy(() -> repository.finish(PROJECT, job.id(), item.itemId(), 1, ItemStatus.COMPLETED, null, NOW.plusSeconds(2)).block())
            .hasMessageContaining("TEST_ITEM_STATE_CONFLICT");
        repository.finish(PROJECT, job.id(), item.itemId(), item.stateRevision(), ItemStatus.COMPLETED, null, NOW.plusSeconds(2)).block();
        assertThatThrownBy(() -> repository.finish(PROJECT, job.id(), item.itemId(), item.stateRevision(), ItemStatus.FAILED,
            "PROVIDER_TIMEOUT", NOW.plusSeconds(3)).block()).hasMessageContaining("TEST_ITEM_STATE_CONFLICT");
    }

    @Test void databaseGuardsImmutableSelectionAndTerminalHistory() {
        var snapshot = finishThreeRows();
        assertThatThrownBy(() -> execute("UPDATE push_evaluator_test_runs SET dependency_fingerprint=repeat('b',64),revision=revision+1"))
            .hasMessageContaining("immutable");
        assertThatThrownBy(() -> execute("UPDATE push_evaluator_test_run_items SET frozen_ordinal=99,state_revision=state_revision+1"))
            .hasMessageContaining("Invalid diagnostic item transition");
        assertThatThrownBy(() -> execute("DELETE FROM push_evaluator_test_run_items"))
            .hasMessageContaining("append only");
        assertThat(repository.find(PROJECT, snapshot.job().id()).block()).isEqualTo(snapshot);
    }

    @Test void dependencySnapshotCannotBeRewrittenEvenWhilePreparing() {
        var snapshot = repository.create(command("1".repeat(64), List.of(itemId(17)))).block();
        assertThatThrownBy(() -> execute("UPDATE push_evaluator_test_runs SET dependency_snapshot="
            + "jsonb_set(dependency_snapshot,'{transport,responseTimeoutMillis}','240000'),revision=revision+1"))
            .hasMessageContaining("immutable");
        assertThat(freshRepository().find(PROJECT, snapshot.job().id()).block()).isEqualTo(snapshot);
    }

    @Test void databaseCannotDeclareUnfinishedRowsCompleted() {
        repository.create(command("1".repeat(64), List.of(itemId(17)))).block();
        assertThatThrownBy(() -> execute("UPDATE push_evaluator_test_runs SET status='COMPLETED',"
            + "completed_at=updated_at,revision=revision+1"))
            .hasMessageContaining("Diagnostic job status must match selected item states");
    }

    @Test void exactSavedVersionOrdinalIsCheckedByTheDatabase() throws Exception {
        execute("UPDATE push_evaluator_template_versions SET version_number=8");
        assertThatThrownBy(() -> repository.create(command("1".repeat(64), List.of(itemId(17)))).block())
            .hasMessageContaining("Diagnostic source or exact version is unavailable");
        assertThat(count("push_evaluator_test_runs")).isZero();
    }

    @Test void workerRecoveryScanIsBoundedAndExcludesTerminalJobs() {
        var first = repository.create(command("1".repeat(64), List.of(itemId(17)))).block().job();
        var second = repository.create(command("2".repeat(64), List.of(itemId(42)))).block().job();
        assertThat(freshRepository().findRecoverable(1).collectList().block()).hasSize(1);
        repository.cancel(PROJECT, first.id(), NOW.plusSeconds(1)).block();
        assertThat(freshRepository().findRecoverable(100).collectList().block())
            .extracting(Job::id).containsExactly(second.id());
        assertThatThrownBy(() -> repository.findRecoverable(101).collectList().block()).isInstanceOf(IllegalArgumentException.class);
    }

    private Snapshot finishThreeRows() {
        var job = repository.create(command("a".repeat(64), List.of(itemId(17), itemId(42), itemId(98)))).block().job();
        Snapshot snapshot = null;
        for (int ordinal : List.of(17,42,98)) {
            var item = repository.claimNext(PROJECT, job.id(), NOW.plusSeconds(1)).block();
            snapshot = repository.finish(PROJECT, job.id(), item.itemId(), item.stateRevision(),
                ordinal == 42 ? ItemStatus.FAILED : ItemStatus.COMPLETED,
                ordinal == 42 ? "PROVIDER_TIMEOUT" : null, NOW.plusSeconds(1)).block();
        }
        return snapshot;
    }

    private static Create command(String key, List<UUID> items) {
        var binding = new EvaluatorBinding(CODE, "STYLE", CONFIGURABLE_EVALUATOR_EXECUTE, VERSION, 7,
            "a".repeat(64), "global-evaluator-version:" + VERSION + ":7", "b".repeat(64), RuntimeConfiguration.DEFAULT_LLM);
        var material = new PushEvaluatorExecutionMaterial(PushEvaluatorExecutionMaterial.VERSION, PROJECT, List.of(binding),
            EvaluatorPromptLineage.materialized(List.of(binding), "b".repeat(64)));
        var dependencies = new PushEvaluatorTestDependencies(PushEvaluatorTestDependencies.VERSION, PROJECT, VERSION,
            PushEvaluatorTestDependencies.materialFingerprint(material), binding.executionConfiguration().mechanism(),
            PushSemanticResolvedInferenceManifest.resolve(CONFIGURABLE_EVALUATOR_EXECUTE, ModelConfiguration.DEFAULT),
            new TransportConfiguration("push-semantic-http-transport-v1", 180000, 10000, 262144),
            new PushEvaluatorTestDependencies.Capability("test-capability-v1", "d".repeat(64)), List.of(),
            Map.of("inputResolutionVersion", "test-input-v1"), null);
        return new Create(UUID.randomUUID(), PROJECT, DATASET, REVISION, material, dependencies, items, key, "actor", NOW);
    }
    private static PostgresPushEvaluatorTestRunRepository freshRepository() {
        return new PostgresPushEvaluatorTestRunRepository(DatabaseClient.create(factory), JsonMapper.builder().findAndAddModules().build(),
            new R2dbcTransactionManager(factory));
    }
    private static Connection connection() throws Exception {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }
    private static void execute(String statement) throws Exception {
        try (var connection = connection(); var sql = connection.createStatement()) { sql.execute(statement); }
    }
    private static long count(String table) {
        return DatabaseClient.create(factory).sql("SELECT count(*) AS count FROM " + table)
            .map((row, metadata) -> row.get("count", Long.class)).one().block();
    }
    private static UUID itemId(int ordinal) { return id(1000 + ordinal); }
    private static UUID id(int suffix) { return UUID.fromString("70000000-0000-4000-8000-%012d".formatted(suffix)); }
}
