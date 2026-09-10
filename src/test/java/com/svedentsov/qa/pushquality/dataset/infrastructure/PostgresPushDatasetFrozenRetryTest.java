package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.*;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationStartService;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationUploadService;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunService;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.Decision;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.Oracle;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.PushInput;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.EvaluatorVersionSelection;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.LaunchRunRequest;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.RunTarget;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.TestRun;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileScorePolicy;
import com.svedentsov.qa.pushquality.domain.PushEvaluationProfileSchemaCatalog;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.stream.IntStream;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATOR_APPROVE;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.*;
import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Production service + PostgreSQL repository. External execution stops before upload.
 * All synthetic values are generated in memory and persisted only in isolated PostgreSQL.
 */
@Tag("push-quality-postgres")
class PostgresPushDatasetFrozenRetryTest {
    private static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:16-alpine");
    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();
    private static DatabaseClient database;
    private static R2dbcTransactionManager transactions;
    private PostgresPushDatasetTestRunRepository runs;
    private UUID project;
    private final PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
    private final PermissionDecisionService permissions = mock(PermissionDecisionService.class);
    private final PushEvaluatorProfilePublicationPort publications = mock(PushEvaluatorProfilePublicationPort.class);
    private final PushGlobalEvaluatorPort evaluators = mock(PushGlobalEvaluatorPort.class);
    private final PushEvaluatorPromptLineageCompiler lineages = mock(PushEvaluatorPromptLineageCompiler.class);
    private final PushEvaluationUploadService operationalUploads = mock(PushEvaluationUploadService.class);
    private final PushEvaluationStartService operationalStarts = mock(PushEvaluationStartService.class);
    private static final IllegalStateException BEFORE_EXECUTION = new IllegalStateException("TEST_BEFORE_EXTERNAL_EXECUTION");

    private record Seed(TestRun run, EvaluatorBinding exact) {
    }

    @BeforeAll
    static void database() throws Exception {
        PG.start();
        try (var connection = PG.createConnection(""); var sql = connection.createStatement()) {
            sql.execute("""
                CREATE TABLE push_quality_dataset_revisions(id UUID PRIMARY KEY,project_id UUID,dataset_id UUID,
                    revision_number BIGINT DEFAULT 1,dataset_revision BIGINT DEFAULT 1,purpose TEXT,item_count INT,
                    content_sha256 TEXT,contamination_status TEXT DEFAULT 'UNKNOWN',contamination_reason_code TEXT,
                    created_by TEXT,created_at TIMESTAMPTZ DEFAULT now());
                CREATE VIEW push_evaluator_quality_dataset_revision_evidence AS SELECT * FROM push_quality_dataset_revisions;
                CREATE TABLE push_quality_dataset_revision_items(revision_id UUID,item_id UUID,ordinal INT,
                    item_revision BIGINT,item_name TEXT,input_snapshot JSONB,oracle_snapshot JSONB,label_status TEXT);
                CREATE TABLE push_quality_dataset_test_runs(id UUID PRIMARY KEY,project_id UUID,dataset_id UUID,
                    dataset_revision_id UUID,suite_id UUID,parent_run_id UUID,operational_run_id UUID,
                    profile_publication_id UUID,profile_id UUID,profile_version BIGINT,execution_plan_digest TEXT,
                    run_plan JSONB,purpose TEXT,status TEXT,revision BIGINT,attempt INT,item_count INT,
                    completed_item_count INT DEFAULT 0,failed_item_count INT DEFAULT 0,request_fingerprint TEXT,
                    idempotency_key_hash TEXT,metrics JSONB,failure_code TEXT,created_by TEXT,
                    created_at TIMESTAMPTZ,started_at TIMESTAMPTZ,updated_at TIMESTAMPTZ,completed_at TIMESTAMPTZ,
                    UNIQUE(project_id,created_by,idempotency_key_hash));
                CREATE TABLE push_quality_dataset_test_run_items(run_id UUID,revision_item_id UUID,project_id UUID,
                    dataset_id UUID,dataset_revision_id UUID,ordinal INT,item_snapshot JSONB,status TEXT,
                    PRIMARY KEY(run_id,revision_item_id));
                CREATE TABLE push_quality_dataset_test_run_bindings(run_id UUID,project_id UUID,dataset_id UUID,
                    dataset_revision_id UUID,evaluator_code TEXT,evaluator_version_id UUID,evaluator_version_number INT,
                    artifact_digest TEXT,output_schema_digest TEXT,binding_fingerprint TEXT,created_at TIMESTAMPTZ,
                    PRIMARY KEY(run_id,evaluator_code));
                CREATE SEQUENCE push_quality_dataset_provisioning_epoch;
                CREATE TABLE push_quality_dataset_run_provisioning(run_id UUID PRIMARY KEY,project_id UUID,
                    operational_run_id UUID UNIQUE,source_hash TEXT,start_key TEXT,phase TEXT DEFAULT 'RESERVED',
                    owner_epoch BIGINT DEFAULT 0,owner_transaction BIGINT,start_command JSONB,
                    updated_at TIMESTAMPTZ DEFAULT now());
                """);
        }
        var factory = ConnectionFactories.get("r2dbc:postgresql://" + PG.getUsername() + ":" + PG.getPassword()
            + "@" + PG.getHost() + ":" + PG.getMappedPort(5432) + "/" + PG.getDatabaseName());
        database = DatabaseClient.create(factory);
        transactions = new R2dbcTransactionManager(factory);
    }

    @AfterAll
    static void close() {
        PG.stop();
    }

    @BeforeEach
    void scope() {
        project = UUID.randomUUID();
        runs = new PostgresPushDatasetTestRunRepository(database, MAPPER, transactions);
        when(projects.requireProjectAccess(project)).thenReturn(
            Mono.just(new PushActor("owner", Optional.of("owner"), PushActor.TrustLevel.AUTHENTICATED))
        );
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        when(operationalUploads.uploadExactForTrustedWorker(any(), any(), any(byte[].class), anyString()))
            .thenReturn(Mono.error(BEFORE_EXECUTION));
    }

    private PushDatasetTestRunService service() {
        return new PushDatasetTestRunService(projects, permissions, mock(PushDatasetPort.class),
            new PostgresPushDatasetTestRunRepository(database, MAPPER, transactions), publications, evaluators,
            lineages, operationalUploads, operationalStarts, mock(PushArtifactStorePort.class), Clock.systemUTC(), MAPPER,
            mock(PushEvaluatorControlDependencyCapture.class));
    }

    private Seed seed(boolean exact, boolean control) throws Exception {
        UUID dataset = UUID.randomUUID(), revision = UUID.randomUUID(), profile = UUID.randomUUID();
        var bindings = IntStream.range(0, exact ? 1 : 2).mapToObj(index -> {
            UUID version = UUID.randomUUID();
            return new EvaluatorBinding("TEST_" + index, "TEST_FAMILY", CONFIGURABLE_EVALUATOR_EXECUTE,
                version, 1, "a".repeat(64), Map.of(), "global-evaluator-version:" + version + ":1", "b".repeat(64));
        }).toList();
        var runtime = new RuntimeConfiguration(RUNTIME_CONFIGURATION_VERSION, UUID.randomUUID(),
            PushEvaluationProfileSchemaCatalog.CURRENT, "f".repeat(64), "DECISION",
            new ProfileScorePolicy(Map.of(bindings.getFirst().evaluatorCode(), 1), 50, 50, "SHOW", null, null),
            EvaluatorPromptLineage.materialized(bindings, "c".repeat(64)));
        Instant frozenTime = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS).plusNanos(123456789);
        var publication = new Publication(PUBLICATION_VERSION, project, profile, 1657467433L, bindings,
            PushEvaluatorExecutionPlan.compileBindings(bindings).digest(), frozenTime, runtime);
        var stored = new PushEvaluatorProfilePublicationPort.StoredPublication(UUID.randomUUID(), publication, "owner", frozenTime);
        var purpose = control ? DatasetPurpose.HELD_OUT : DatasetPurpose.REGRESSION;
        var input = new PushInput(UUID.randomUUID().toString(), UUID.randomUUID().toString(), "ru", "PUSH", "TEST",
            UUID.randomUUID().toString(), null, null, null, null, null);
        var oracle = new Oracle(Decision.PASS, Map.of());
        database.sql("INSERT INTO push_quality_dataset_revisions(id,project_id,dataset_id,purpose,item_count,content_sha256,created_by)"
                + " VALUES(:id,:project,:dataset,:purpose,1,:sha,'owner')")
            .bind("id", revision).bind("project", project).bind("dataset", dataset).bind("purpose", purpose.name())
            .bind("sha", "d".repeat(64)).fetch().rowsUpdated().block(TIMEOUT);
        database.sql("INSERT INTO push_quality_dataset_revision_items VALUES(:revision,:item,1,1,:name,:input,:oracle,'ADJUDICATED')")
            .bind("revision", revision).bind("item", UUID.randomUUID()).bind("name", UUID.randomUUID().toString())
            .bind("input", Json.of(MAPPER.writeValueAsString(input))).bind("oracle", Json.of(MAPPER.writeValueAsString(oracle)))
            .fetch().rowsUpdated().block(TIMEOUT);
        Map<String, Object> plan = new LinkedHashMap<>();
        plan.put("schemaVersion", "push-dataset-test-run-plan-v1");
        plan.put("provisioningVersion", "push-dataset-provisioning-v1");
        plan.put("storedPublication", stored);
        // The original requested publication differs from the selected derived one.
        plan.put("request", new LaunchRunRequest(revision, UUID.randomUUID(), exact
            ? List.of(new EvaluatorVersionSelection(bindings.getFirst().evaluatorCode(), bindings.getFirst().evaluatorVersionId())) : List.of()));
        plan.put("publicationId", stored.id());
        plan.put("publication", publication);
        plan.put("executionPlanDigest", publication.executionPlanDigest());
        plan.put("target", (exact
            ? RunTarget.EVALUATOR_VERSION
            : RunTarget.PROFILE).name());
        plan.put("frozenOpaqueText", UUID.randomUUID() + "\u0065\u0301");
        if (exact) {
            plan.put("launchProvenanceVersion", "push-dataset-exact-launch-provenance-v1");
            plan.put("launchPurpose", control ? "INDEPENDENT_CONTROL" : "QUALITY_EVALUATION");
        }
        var created = runs.createRun(new PushDatasetTestRunPort.CreateRunCommand(UUID.randomUUID(), project,
            dataset, revision, null, null, stored.id(), profile, publication.profileVersion(), publication.executionPlanDigest(),
            plan, UUID.randomUUID().toString(), UUID.randomUUID().toString(), 1, "owner", Instant.now())).block(TIMEOUT);
        // The historical parent has already passed provisioning. Never force-fail
        // a PREPARING production run: the real repository explicitly forbids it.
        database.sql("UPDATE push_quality_dataset_test_runs SET status='RUNNING',operational_run_id=:operational WHERE id=:id")
            .bind("operational", UUID.randomUUID()).bind("id", created.id()).fetch().rowsUpdated().block(TIMEOUT);
        var failed = runs.failRun(project, created.id(), created.revision(), "TEST_BEFORE_EXECUTION", Instant.now()).block(TIMEOUT);
        assertThat(failed != null).isTrue();
        assertThat(failed.target()).isEqualTo(exact
            ? RunTarget.EVALUATOR_VERSION
            : RunTarget.PROFILE);
        return new Seed(failed, bindings.getFirst());
    }

    private long childCount(UUID parent) {
        return database.sql("SELECT count(*) AS n FROM push_quality_dataset_test_runs WHERE parent_run_id=:parent")
            .bind("parent", parent).map((row, ignored) -> row.get("n", Long.class)).one().block(TIMEOUT);
    }

    private TestRun child(Seed seed) {
        return runs.listRuns(project, seed.run().datasetId()).filter(run -> seed.run().id().equals(run.parentRunId()))
            .single().block(TIMEOUT);
    }

    private boolean sameStoredPlan(UUID first, UUID second) {
        return database.sql("SELECT a.run_plan=b.run_plan AS same FROM push_quality_dataset_test_runs a,"
                + "push_quality_dataset_test_runs b WHERE a.id=:a AND b.id=:b")
            .bind("a", first).bind("b", second).map((row, ignored) -> row.get("same", Boolean.class)).one().block(TIMEOUT);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void concurrentRetriesKeepOneFrozenPlanAndReplayAfterRestart(boolean exact) throws Exception {
        var seed = seed(exact, false);
        var observed = Flux.range(0, 12).flatMap(index -> service().retry(project, seed.run().id(), "one-shared-retry")
                .map(ignored -> "UNEXPECTED_EXECUTION").onErrorResume(error -> Mono.just(safeFailure(error))), 12)
            .collectList().block(TIMEOUT);
        assertThat(observed).hasSize(12).containsOnly("EXPECTED_EXECUTION_BOUNDARY");
        assertThat(childCount(seed.run().id())).isEqualTo(1);
        var child = child(seed);
        assertThat(sameStoredPlan(seed.run().id(), child.id())).isTrue();
        assertThat(child.profilePublicationId()).isEqualTo(seed.run().profilePublicationId());
        assertThat(child.executionPlanDigest()).isEqualTo(seed.run().executionPlanDigest());
        assertThat(child.evaluatorVersions().equals(seed.run().evaluatorVersions())).isTrue();
        assertThat(child.target()).isEqualTo(seed.run().target());
        assertThat(child.attempt()).isEqualTo(2);
        var binding = runs.findExactBinding(project, child.id()).block(TIMEOUT);
        assertThat(binding != null).isEqualTo(exact);
        if (exact) assertThat(binding.evaluatorVersionId()).isEqualTo(seed.exact().evaluatorVersionId());
        // Simulate an already attached worker result in this isolated DB, never on 8080.
        database.sql("UPDATE push_quality_dataset_test_runs SET status='RUNNING',operational_run_id=:operational WHERE id=:id")
            .bind("operational", UUID.randomUUID()).bind("id", child.id()).fetch().rowsUpdated().block(TIMEOUT);
        clearInvocations(operationalUploads, operationalStarts);
        var replay = service().retry(project, seed.run().id(), "one-shared-retry").block(TIMEOUT);
        assertThat(replay.id()).isEqualTo(child.id());
        assertThat(childCount(seed.run().id())).isEqualTo(1);
        for (Object port : List.of(publications, evaluators, lineages, operationalUploads, operationalStarts))
            assertThat(mockingDetails(port).getInvocations().isEmpty()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"schemaVersion", "storedPublication", "launchProvenanceVersion"})
    void incompleteFrozenPlanFailsBeforeAnyChildOrPublicationLookup(String field) throws Exception {
        var seed = seed(true, false);
        database.sql("UPDATE push_quality_dataset_test_runs SET run_plan=run_plan-:field WHERE id=:id")
            .bind("field", field).bind("id", seed.run().id()).fetch().rowsUpdated().block(TIMEOUT);
        Boolean refused = service().retry(project, seed.run().id(), "reject-incomplete")
            .map(ignored -> false).onErrorResume(error -> Mono.just(error instanceof PushQualityFailure)).block(TIMEOUT);
        assertThat(refused).isTrue();
        assertThat(childCount(seed.run().id())).isZero();
        assertThat(mockingDetails(publications).getInvocations().isEmpty()).isTrue();
    }

    @Test
    void independentControlRetryStillNeedsApprovalPermission() throws Exception {
        var seed = seed(true, true);
        var denied = new SecurityException("TEST_PERMISSION_REVOKED");
        when(permissions.require(PUSH_QUALITY_EVALUATOR_APPROVE)).thenReturn(Mono.error(denied));
        Boolean refused = service().retry(project, seed.run().id(), "control-retry")
            .map(ignored -> false).onErrorResume(error -> Mono.just(error == denied)).block(TIMEOUT);
        assertThat(refused).isTrue();
        assertThat(childCount(seed.run().id())).isZero();
    }

    private static String safeFailure(Throwable error) {
        if (error == BEFORE_EXECUTION) return "EXPECTED_EXECUTION_BOUNDARY";
        if (error instanceof PushQualityFailure failure) return failure.code();
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        if (root instanceof io.r2dbc.spi.R2dbcException sql) return "SQLSTATE_" + sql.getSqlState();
        return root.getClass().getSimpleName();
    }
}
