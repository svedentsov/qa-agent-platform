package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.dataset.application.PushGoldenWorkingRevisionGateProcessor;
import com.svedentsov.qa.pushquality.dataset.domain.PushGoldenWorkingRevisionGate.State;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenWorkerIdentity;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PostgresPushGoldenWorkingRevisionGateTest {
    private static final PostgreSQLContainer<?> PG =
        new PostgreSQLContainer<>("postgres:16-alpine");
    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static DatabaseClient database;
    private static R2dbcTransactionManager transactions;

    private UUID project;
    private UUID program;
    private UUID dataset;
    private UUID revision;
    private UUID run;
    private UUID evaluatorVersion;

    @BeforeAll
    static void database() throws Exception {
        PG.start();
        try (var connection = PG.createConnection(""); var sql = connection.createStatement()) {
            sql.execute("""
                CREATE EXTENSION IF NOT EXISTS pgcrypto;
                CREATE TABLE test_case_projects(id UUID PRIMARY KEY);
                CREATE TABLE push_quality_golden_programs(id UUID PRIMARY KEY,project_id UUID);
                CREATE TABLE push_quality_datasets(id UUID PRIMARY KEY,project_id UUID,purpose TEXT,status TEXT,revision BIGINT);
                CREATE TABLE push_quality_golden_datasets(id UUID PRIMARY KEY,program_id UUID,project_id UUID,
                    required_target INT,evaluator_code TEXT);
                CREATE TABLE push_quality_dataset_revisions(id UUID PRIMARY KEY,project_id UUID,dataset_id UUID,
                    dataset_revision BIGINT,content_sha256 CHAR(64));
                CREATE TABLE push_quality_dataset_revision_items(revision_id UUID,item_id UUID,ordinal INT,
                    input_snapshot JSONB,oracle_snapshot JSONB,label_status TEXT);
                CREATE TABLE push_quality_dataset_test_runs(id UUID PRIMARY KEY,project_id UUID,dataset_id UUID,
                    dataset_revision_id UUID,profile_publication_id UUID,run_plan JSONB,status TEXT,
                    item_count INT,completed_item_count INT,failed_item_count INT,metrics JSONB,
                    failure_code TEXT,created_at TIMESTAMPTZ);
                CREATE TABLE push_quality_dataset_test_run_bindings(run_id UUID,project_id UUID,dataset_id UUID,
                    dataset_revision_id UUID,evaluator_code TEXT,evaluator_version_id UUID,
                    PRIMARY KEY(run_id,evaluator_code));
                CREATE TABLE push_quality_golden_working_revision_gates (
                    id UUID PRIMARY KEY,project_id UUID,program_id UUID,golden_dataset_id UUID,
                    dataset_revision_id UUID,dataset_revision BIGINT,dataset_content_sha256 CHAR(64),
                    evaluator_code TEXT,evaluator_version_id UUID,profile_publication_id UUID,test_run_id UUID,
                    state TEXT,failure_code TEXT,readiness_summary JSONB,owner_id TEXT,
                    fence_generation BIGINT DEFAULT 0,lease_until TIMESTAMPTZ,revision BIGINT DEFAULT 1,
                    created_at TIMESTAMPTZ,updated_at TIMESTAMPTZ,completed_at TIMESTAMPTZ,
                    UNIQUE(project_id,golden_dataset_id,dataset_revision_id),UNIQUE(test_run_id));
                CREATE TABLE push_quality_golden_working_successors (
                    id UUID PRIMARY KEY,readiness_gate_id UUID NOT NULL UNIQUE,
                    project_id UUID,program_id UUID,golden_dataset_id UUID,dataset_revision_id UUID,
                    evaluator_code TEXT,evaluator_version_id UUID,profile_publication_id UUID,
                    candidate_hash CHAR(64),state TEXT DEFAULT 'CONTROL_PENDING',
                    control_dataset_id UUID,control_revision_id UUID,control_run_id UUID,
                    isolation_evidence_hash CHAR(64),decision TEXT,failure_code TEXT,
                    released_revision_id UUID,released_content_sha256 CHAR(64),release_hash CHAR(64),owner_id TEXT,
                    fence_generation BIGINT DEFAULT 0,lease_until TIMESTAMPTZ,
                    revision BIGINT DEFAULT 1,created_at TIMESTAMPTZ,
                    updated_at TIMESTAMPTZ,completed_at TIMESTAMPTZ,candidate_dataset_id UUID);
                """);
        }
        var factory = ConnectionFactories.get(
            "r2dbc:postgresql://" + PG.getUsername() + ":" + PG.getPassword()
                + "@" + PG.getHost() + ":" + PG.getMappedPort(5432)
                + "/" + PG.getDatabaseName()
        );
        database = DatabaseClient.create(factory);
        transactions = new R2dbcTransactionManager(factory);
    }

    @AfterAll
    static void close() {
        PG.stop();
    }

    @BeforeEach
    void clean() {
        database.sql("""
            TRUNCATE push_quality_golden_working_successors,
                push_quality_golden_working_revision_gates,
                push_quality_dataset_test_run_bindings,push_quality_dataset_test_runs,
                push_quality_dataset_revision_items,push_quality_dataset_revisions,
                push_quality_golden_datasets,push_quality_datasets,
                push_quality_golden_programs,test_case_projects
            """).fetch().rowsUpdated().block(TIMEOUT);
        project = UUID.randomUUID();
        program = UUID.randomUUID();
        dataset = UUID.randomUUID();
        revision = UUID.randomUUID();
        run = UUID.randomUUID();
        evaluatorVersion = UUID.randomUUID();
    }

    @Test
    void twoWorkersAdvanceOneExactGateOnceAndReplayIsIdle() {
        seed(600, 600, 7, "COMPLETED", null, 600, 600);
        var first = processor();
        var second = processor();

        var results = Mono.zip(first.processNext(), second.processNext())
            .block(TIMEOUT);

        assertThat(results).isNotNull();
        assertThat(results.getT1() || results.getT2()).isTrue();
        assertThat(results.getT1() && results.getT2()).isFalse();
        var gate = repository().find(project, dataset, revision).block(TIMEOUT);
        assertThat(gate).isNotNull();
        assertThat(gate.state()).isEqualTo(State.READINESS_PASSED);
        assertThat(gate.failureCode()).isNull();
        assertThat(gate.readiness().exactDecisionMatches()).isEqualTo(600);
        assertThat(gate.readiness().distinctInputs()).isEqualTo(600);
        assertThat(gate.successor()).isNotNull();
        assertThat(gate.successor().state().name()).isEqualTo("CONTROL_PENDING");
        assertThat(gate.successor().candidateHash()).matches("[0-9a-f]{64}");
        assertThat(rowCount()).isEqualTo(1);
        assertThat(successorCount()).isEqualTo(1);
        assertThat(first.processNext().block(TIMEOUT)).isFalse();
        assertThat(rowCount()).isEqualTo(1);
        assertThat(successorCount()).isEqualTo(1);
    }

    @Test
    void insufficientRevisionFailsWithoutStartingAnotherRun() {
        seed(600, 120, 7, "COMPLETED", null, 120, 120);

        assertThat(processor().processNext().block(TIMEOUT)).isTrue();

        var gate = repository().find(project, dataset, revision).block(TIMEOUT);
        assertThat(gate).isNotNull();
        assertThat(gate.state()).isEqualTo(State.READINESS_FAILED);
        assertThat(gate.failureCode())
            .isEqualTo("GOLDEN_WORKING_REQUIRED_TARGET_NOT_REACHED");
        assertThat(gate.readiness().immutableItems()).isEqualTo(120);
        assertThat(gate.successor()).isNull();
        assertThat(rowCount()).isEqualTo(1);
        assertThat(runCount()).isEqualTo(1);
    }

    @Test
    void changedWorkingHeadCannotCertifyTheOlderImmutableRevision() {
        seed(1, 1, 8, "COMPLETED", null, 1, 1);

        assertThat(processor().processNext().block(TIMEOUT)).isTrue();

        var gate = repository().find(project, dataset, revision).block(TIMEOUT);
        assertThat(gate).isNotNull();
        assertThat(gate.state()).isEqualTo(State.READINESS_FAILED);
        assertThat(gate.failureCode())
            .isEqualTo("GOLDEN_WORKING_REVISION_SUPERSEDED");
    }

    private PushGoldenWorkingRevisionGateProcessor processor() {
        return new PushGoldenWorkingRevisionGateProcessor(
            repository(), Clock.systemUTC(), new PushGoldenWorkerIdentity()
        );
    }

    private PostgresPushGoldenWorkingRevisionGateRepository repository() {
        return new PostgresPushGoldenWorkingRevisionGateRepository(
            database, new ObjectMapper().findAndRegisterModules(), transactions
        );
    }

    private void seed(
        int required,
        int items,
        long currentRevision,
        String status,
        String failure,
        int evaluated,
        int matches
    ) {
        UUID profile = UUID.randomUUID();
        database.sql("INSERT INTO test_case_projects VALUES(:project)")
            .bind("project", project).fetch().rowsUpdated().block(TIMEOUT);
        database.sql("INSERT INTO push_quality_golden_programs VALUES(:program,:project)")
            .bind("program", program).bind("project", project)
            .fetch().rowsUpdated().block(TIMEOUT);
        database.sql("INSERT INTO push_quality_datasets VALUES(:dataset,:project,'CALIBRATION','ACTIVE',:revision)")
            .bind("dataset", dataset).bind("project", project)
            .bind("revision", currentRevision).fetch().rowsUpdated().block(TIMEOUT);
        database.sql("INSERT INTO push_quality_golden_datasets VALUES(:dataset,:program,:project,:required,'TOV_LETTER_YO')")
            .bind("dataset", dataset).bind("program", program)
            .bind("project", project).bind("required", required)
            .fetch().rowsUpdated().block(TIMEOUT);
        database.sql("INSERT INTO push_quality_dataset_revisions VALUES(:revision,:project,:dataset,7,:sha)")
            .bind("revision", revision).bind("project", project).bind("dataset", dataset)
            .bind("sha", "a".repeat(64)).fetch().rowsUpdated().block(TIMEOUT);
        if (items > 0) {
            database.sql("""
                INSERT INTO push_quality_dataset_revision_items
                SELECT :revision, gen_random_uuid(), ordinal,
                       jsonb_build_object('title','title-' || ordinal,'body','body-' || ordinal),
                       jsonb_build_object('overallVerdict','PASS','evaluatorExpectations',
                           jsonb_build_object('TOV_LETTER_YO',jsonb_build_object('decision','PASS'))),
                       'ADJUDICATED'
                  FROM generate_series(1,:items) ordinal
                """).bind("revision", revision).bind("items", items)
                .fetch().rowsUpdated().block(TIMEOUT);
        }
        var runInsert = database.sql("""
            INSERT INTO push_quality_dataset_test_runs VALUES(
                :run,:project,:dataset,:revision,:profile,
                '{"launchPurpose":"GOLDEN_WORKING_EVALUATION"}'::jsonb,
                :status,:items,:completed,:failed,CAST(:metrics AS jsonb),:failure,clock_timestamp())
            """)
            .bind("run", run).bind("project", project).bind("dataset", dataset)
            .bind("revision", revision).bind("profile", profile).bind("status", status)
            .bind("items", items).bind("completed", evaluated)
            .bind("failed", "COMPLETED".equals(status) ? 0 : Math.max(1, items - evaluated))
            .bind("metrics", """
                {"completedItems":%d,"failedItems":0,"evaluators":{"TOV_LETTER_YO":{
                  "evaluated":%d,"exactDecisionMatches":%d,"exactDecisionAccuracy":%s}}}
                """.formatted(evaluated, evaluated, matches,
                    evaluated > 0 && evaluated == matches ? "1.0" : "0.0"));
        runInsert = failure == null
            ? runInsert.bindNull("failure", String.class)
            : runInsert.bind("failure", failure);
        runInsert.fetch().rowsUpdated().block(TIMEOUT);
        database.sql("INSERT INTO push_quality_dataset_test_run_bindings VALUES(:run,:project,:dataset,:revision,'TOV_LETTER_YO',:version)")
            .bind("run", run).bind("project", project).bind("dataset", dataset)
            .bind("revision", revision).bind("version", evaluatorVersion)
            .fetch().rowsUpdated().block(TIMEOUT);
    }

    private long rowCount() {
        return database.sql("SELECT count(*) AS value FROM push_quality_golden_working_revision_gates")
            .map((row, ignored) -> row.get("value", Long.class)).one().block(TIMEOUT);
    }

    private long runCount() {
        return database.sql("SELECT count(*) AS value FROM push_quality_dataset_test_runs")
            .map((row, ignored) -> row.get("value", Long.class)).one().block(TIMEOUT);
    }

    private long successorCount() {
        return database.sql("SELECT count(*) AS value FROM push_quality_golden_working_successors")
            .map((row, ignored) -> row.get("value", Long.class)).one().block(TIMEOUT);
    }
}
