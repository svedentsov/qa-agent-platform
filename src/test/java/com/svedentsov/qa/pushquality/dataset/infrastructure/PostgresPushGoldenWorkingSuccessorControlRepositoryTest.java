package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.dataset.application.PushGoldenWorkingSuccessorControlPort.Claimed;
import com.svedentsov.qa.pushquality.dataset.application.PushGoldenWorkingSuccessorControlPort.IsolationReceipt;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PostgresPushGoldenWorkingSuccessorControlRepositoryTest {
    private static final PostgreSQLContainer<?> PG =
        new PostgreSQLContainer<>("postgres:16-alpine");
    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static DatabaseClient database;
    private static R2dbcTransactionManager transactions;

    private UUID project;
    private UUID program;
    private UUID golden;
    private UUID plan;
    private UUID successor;
    private UUID candidateRevision;
    private UUID controlDataset;
    private UUID controlRevision;
    private UUID evaluatorVersion;
    private UUID publication;
    private UUID actor;

    @BeforeAll
    static void database() throws Exception {
        PG.start();
        try (var connection = PG.createConnection(""); var sql = connection.createStatement()) {
            sql.execute("""
                CREATE TABLE push_quality_golden_datasets(
                    id UUID PRIMARY KEY,project_id UUID,program_id UUID,
                    evaluator_plan_id UUID,evaluator_code TEXT,
                    status TEXT DEFAULT 'LABELING',contamination_status TEXT DEFAULT 'CLEAN',
                    published_dataset_id UUID,published_revision_id UUID,
                    published_release_hash CHAR(64),aggregate_revision BIGINT DEFAULT 1,
                    updated_by TEXT DEFAULT 'seed',updated_at TIMESTAMPTZ DEFAULT clock_timestamp(),
                    published_at TIMESTAMPTZ);
                CREATE TABLE push_quality_golden_programs(
                    id UUID PRIMARY KEY,project_id UUID,profile_publication_id UUID);
                CREATE TABLE push_quality_golden_evaluator_plans(
                    id UUID PRIMARY KEY,project_id UUID,program_id UUID,evaluator_code TEXT,
                    evaluator_version_id UUID,profile_binding_snapshot JSONB);
                CREATE TABLE push_quality_golden_dataset_participants(
                    golden_dataset_id UUID,project_id UUID,evaluator_code TEXT,
                    participant_user_id UUID,participant_role TEXT,revoked_at TIMESTAMPTZ);
                CREATE TABLE push_quality_dataset_revisions(
                    id UUID PRIMARY KEY,project_id UUID,dataset_id UUID,purpose TEXT,
                    contamination_status TEXT,content_sha256 CHAR(64),item_count INT);
                CREATE TABLE push_quality_dataset_test_runs(
                    id UUID PRIMARY KEY,status TEXT,project_id UUID,dataset_id UUID,
                    dataset_revision_id UUID,profile_publication_id UUID,item_count INT,
                    completed_item_count INT,failed_item_count INT,metrics JSONB);
                CREATE VIEW push_evaluator_quality_dataset_revision_evidence AS
                    SELECT * FROM push_quality_dataset_revisions;
                CREATE TABLE push_quality_datasets(id UUID PRIMARY KEY,project_id UUID,status TEXT);
                CREATE TABLE push_quality_dataset_test_run_bindings(
                    run_id UUID,project_id UUID,dataset_id UUID,dataset_revision_id UUID,
                    evaluator_code TEXT,evaluator_version_id UUID);
                CREATE TABLE push_quality_golden_control_isolation_receipts(
                    id UUID PRIMARY KEY,project_id UUID,golden_dataset_id UUID,
                    evaluator_code TEXT,anchor_evaluator_version_id UUID,
                    control_dataset_id UUID,control_revision_id UUID,
                    control_content_hash CHAR(64),item_count INT,
                    binding_canonical_json TEXT,audited_at TIMESTAMPTZ);
                CREATE TABLE push_quality_golden_working_revision_gates(
                    id UUID PRIMARY KEY,state TEXT);
                CREATE TABLE push_quality_golden_working_successors(
                    id UUID PRIMARY KEY,readiness_gate_id UUID,project_id UUID,program_id UUID,
                    golden_dataset_id UUID,dataset_revision_id UUID,evaluator_code TEXT,
                    evaluator_version_id UUID,profile_publication_id UUID,
                    candidate_hash CHAR(64),state TEXT,control_dataset_id UUID,
                    control_revision_id UUID,control_run_id UUID,
                    isolation_evidence_hash CHAR(64),decision TEXT,failure_code TEXT,
                    released_revision_id UUID,released_content_sha256 CHAR(64),release_hash CHAR(64),
                    owner_id TEXT,fence_generation BIGINT,lease_until TIMESTAMPTZ,
                    revision BIGINT,created_at TIMESTAMPTZ,updated_at TIMESTAMPTZ,
                    completed_at TIMESTAMPTZ,candidate_dataset_id UUID);
                CREATE TABLE push_quality_golden_working_control_isolation_receipts(
                    id UUID PRIMARY KEY,successor_id UUID UNIQUE,project_id UUID,
                    golden_dataset_id UUID,evaluator_code TEXT,evaluator_version_id UUID,
                    profile_publication_id UUID,control_dataset_id UUID,
                    control_revision_id UUID,control_content_sha256 CHAR(64),item_count INT,
                    binding_canonical_json TEXT,binding_hash CHAR(64),
                    evidence_canonical_json TEXT,evidence_hash CHAR(64),
                    reference_scope_hash CHAR(64),request_hash CHAR(64),
                    audited_by TEXT,audited_at TIMESTAMPTZ);
                CREATE TABLE push_quality_golden_working_release_receipts(
                    id UUID PRIMARY KEY,successor_id UUID UNIQUE,project_id UUID,
                    golden_dataset_id UUID,dataset_revision_id UUID,content_sha256 CHAR(64),
                    candidate_hash CHAR(64),evaluator_code TEXT,evaluator_version_id UUID,
                    profile_publication_id UUID,control_dataset_id UUID,control_revision_id UUID,
                    control_run_id UUID,isolation_evidence_hash CHAR(64),
                    release_canonical_json TEXT,release_hash CHAR(64),released_by TEXT,
                    fence_generation BIGINT,released_at TIMESTAMPTZ);
                """);
            // Install the actual production release validators, rather than
            // claiming publication coverage from an unconstrained stub table.
            String releaseMigration = resource("V857__Publish_golden_working_successors.sql");
            sql.execute(releaseMigration.substring(
                releaseMigration.indexOf("CREATE FUNCTION validate_push_quality_golden_working_release_v857()"),
                releaseMigration.indexOf("CREATE FUNCTION reject_push_quality_golden_working_release_mutation_v857()")));
            sql.execute(resource("V858__Fence_golden_successor_release_scope.sql"));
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
    void seed() {
        database.sql("""
            TRUNCATE push_quality_golden_working_release_receipts,
                push_quality_golden_working_control_isolation_receipts,
                push_quality_golden_working_successors,
                push_quality_golden_control_isolation_receipts,
                push_quality_dataset_test_runs,push_quality_dataset_revisions,
                push_quality_golden_dataset_participants,
                push_quality_golden_evaluator_plans,push_quality_golden_datasets
                ,push_quality_golden_programs,push_quality_golden_working_revision_gates
                ,push_quality_datasets,push_quality_dataset_test_run_bindings
            """).fetch().rowsUpdated().block(TIMEOUT);
        project = UUID.randomUUID(); program = UUID.randomUUID(); golden = UUID.randomUUID();
        plan = UUID.randomUUID(); successor = UUID.randomUUID(); candidateRevision = UUID.randomUUID();
        controlDataset = UUID.randomUUID(); controlRevision = UUID.randomUUID();
        evaluatorVersion = UUID.randomUUID(); publication = UUID.randomUUID(); actor = UUID.randomUUID();
        UUID readinessGate = UUID.randomUUID();
        database.sql("INSERT INTO push_quality_datasets VALUES(:golden,:project,'ACTIVE'),(:control,:project,'ACTIVE')")
            .bind("golden", golden).bind("control", controlDataset).bind("project", project)
            .fetch().rowsUpdated().block(TIMEOUT);
        database.sql("INSERT INTO push_quality_golden_programs VALUES(:program,:project,:publication)")
            .bind("program", program).bind("project", project).bind("publication", publication)
            .fetch().rowsUpdated().block(TIMEOUT);
        database.sql("INSERT INTO push_quality_golden_working_revision_gates VALUES(:gate,'READINESS_PASSED')")
            .bind("gate", readinessGate).fetch().rowsUpdated().block(TIMEOUT);
        database.sql("INSERT INTO push_quality_golden_datasets VALUES(:id,:project,:program,:plan,'TOV_LETTER_YO')")
            .bind("id", golden).bind("project", project).bind("program", program).bind("plan", plan)
            .fetch().rowsUpdated().block(TIMEOUT);
        database.sql("INSERT INTO push_quality_golden_evaluator_plans VALUES(:plan,:project,:program,'TOV_LETTER_YO',:version,'{\"evaluatorCode\":\"TOV_LETTER_YO\"}'::jsonb)")
            .bind("plan", plan).bind("project", project).bind("program", program).bind("version", evaluatorVersion)
            .fetch().rowsUpdated().block(TIMEOUT);
        database.sql("INSERT INTO push_quality_golden_dataset_participants VALUES(:golden,:project,'TOV_LETTER_YO',:actor,'QA_LEAD',NULL)")
            .bind("golden", golden).bind("project", project).bind("actor", actor)
            .fetch().rowsUpdated().block(TIMEOUT);
        database.sql("INSERT INTO push_quality_dataset_revisions VALUES(:revision,:project,:dataset,'HELD_OUT','CLEAN',:sha,120)")
            .bind("revision", controlRevision).bind("project", project).bind("dataset", controlDataset)
            .bind("sha", "b".repeat(64)).fetch().rowsUpdated().block(TIMEOUT);
        database.sql("INSERT INTO push_quality_dataset_revisions VALUES(:revision,:project,:dataset,'CALIBRATION','CLEAN',:sha,600)")
            .bind("revision", candidateRevision).bind("project", project).bind("dataset", golden)
            .bind("sha", "c".repeat(64)).fetch().rowsUpdated().block(TIMEOUT);
        database.sql("INSERT INTO push_quality_golden_control_isolation_receipts VALUES(gen_random_uuid(),:project,:golden,'TOV_LETTER_YO',:version,:dataset,:revision,:sha,120,'{\"evaluatorCode\":\"TOV_LETTER_YO\"}',clock_timestamp()-interval '1 day')")
            .bind("project", project).bind("golden", golden).bind("dataset", controlDataset)
            .bind("version", evaluatorVersion).bind("revision", controlRevision).bind("sha", "b".repeat(64))
            .fetch().rowsUpdated().block(TIMEOUT);
        database.sql("""
            INSERT INTO push_quality_golden_working_successors VALUES(
                :id,:gate,:project,:program,:golden,:candidate,'TOV_LETTER_YO',
                :version,:publication,:hash,'CONTROL_PENDING',NULL,NULL,NULL,NULL,NULL,NULL,
                NULL,NULL,NULL,NULL,0,NULL,1,clock_timestamp(),clock_timestamp(),NULL,:golden)
            """).bind("id", successor).bind("gate", readinessGate)
            .bind("project", project).bind("program", program)
            .bind("golden", golden).bind("candidate", candidateRevision)
            .bind("version", evaluatorVersion).bind("publication", publication)
            .bind("hash", "a".repeat(64)).fetch().rowsUpdated().block(TIMEOUT);
    }

    @Test
    void recoversCrashBeforeIsolationReceiptAndFencesFormerOwner() {
        var repository = repository();
        var first = repository.claimNext("worker-before-crash", Duration.ofSeconds(30))
            .block(TIMEOUT);
        assertThat(first).isNotNull();
        assertThat(count("push_quality_golden_working_control_isolation_receipts")).isZero();
        UUID newerRevision = UUID.randomUUID();
        database.sql("INSERT INTO push_quality_dataset_revisions VALUES(:revision,:project,:dataset,'HELD_OUT','CLEAN',:sha,120)")
            .bind("revision", newerRevision).bind("project", project).bind("dataset", controlDataset)
            .bind("sha", "9".repeat(64)).fetch().rowsUpdated().block(TIMEOUT);
        database.sql("""
            INSERT INTO push_quality_golden_control_isolation_receipts
            SELECT gen_random_uuid(), project_id, golden_dataset_id, evaluator_code,
                   anchor_evaluator_version_id, control_dataset_id, :revision,
                   :sha, item_count, binding_canonical_json, clock_timestamp()
              FROM push_quality_golden_control_isolation_receipts
             WHERE control_revision_id=:original
            """).bind("revision", newerRevision).bind("sha", "9".repeat(64))
            .bind("original", controlRevision).fetch().rowsUpdated().block(TIMEOUT);
        database.sql("UPDATE push_quality_golden_working_successors SET lease_until=clock_timestamp()-interval '1 second' WHERE id=:id")
            .bind("id", successor).fetch().rowsUpdated().block(TIMEOUT);

        var recovered = repository.claimNext("worker-after-crash", Duration.ofSeconds(30))
            .block(TIMEOUT);
        assertThat(recovered).isNotNull();
        assertThat(recovered.successorId()).isEqualTo(first.successorId());
        assertThat(recovered.controlRevisionId()).isEqualTo(first.controlRevisionId());
        assertThat(recovered.controlRevisionId()).isNotEqualTo(newerRevision);
        assertThat(recovered.controlContentSha256()).isEqualTo(first.controlContentSha256());
        assertThat(recovered.fenceGeneration()).isGreaterThan(first.fenceGeneration());
        var receipt = new IsolationReceipt(UUID.randomUUID(),
            "{}", "c".repeat(64), "{}", "d".repeat(64),
            "e".repeat(64), "f".repeat(64), Instant.now());
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
            repository.sealIsolation(first, "worker-before-crash", receipt).block(TIMEOUT))
            .isInstanceOf(com.svedentsov.qa.pushquality.application.PushQualityFailure.class);
        assertThat(count("push_quality_golden_working_control_isolation_receipts")).isZero();
        repository.sealIsolation(recovered, "worker-after-crash", receipt).block(TIMEOUT);
        assertThat(count("push_quality_golden_working_control_isolation_receipts")).isOne();
    }

    @Test
    void twoWorkersClaimOneReusableControlAndSealOneFreshReceipt() {
        var repository = repository();
        var claims = Mono.zip(
            repository.claimNext("worker-a", Duration.ofSeconds(30))
                .map(Optional::of).defaultIfEmpty(Optional.empty()),
            repository.claimNext("worker-b", Duration.ofSeconds(30))
                .map(Optional::of).defaultIfEmpty(Optional.empty())
        ).block(TIMEOUT);

        assertThat(claims).isNotNull();
        assertThat(claims.getT1().isPresent() ^ claims.getT2().isPresent()).isTrue();
        Claimed claimed = claims.getT1().orElseGet(() -> claims.getT2().orElseThrow());
        String owner = claims.getT1().isPresent() ? "worker-a" : "worker-b";
        assertThat(claimed.state()).isEqualTo("CONTROL_PREPARING");
        assertThat(claimed.controlRevisionId()).isEqualTo(controlRevision);
        assertThat(claimed.controlItemCount()).isEqualTo(120);

        repository.sealIsolation(claimed, owner, new IsolationReceipt(
            UUID.randomUUID(), "{\"evaluatorCode\":\"TOV_LETTER_YO\"}",
            "c".repeat(64), "{\"status\":\"PASSED\"}", "d".repeat(64),
            "e".repeat(64), "f".repeat(64), Instant.now()
        )).block(TIMEOUT);

        assertThat(count("push_quality_golden_working_control_isolation_receipts"))
            .isEqualTo(1);
        assertThat(database.sql("SELECT isolation_evidence_hash FROM push_quality_golden_working_successors WHERE id=:id")
            .bind("id", successor).map((row, ignored) -> row.get("isolation_evidence_hash", String.class))
            .one().block(TIMEOUT)).isEqualTo("d".repeat(64));
        var testRuns = new PostgresPushDatasetTestRunRepository(
            database, new ObjectMapper().findAndRegisterModules(), transactions
        );
        assertThat(testRuns.hasIndependentControlIsolation(
            project, controlDataset, controlRevision, "b".repeat(64),
            publication, "TOV_LETTER_YO", evaluatorVersion
        , 1, "0".repeat(64)).block(TIMEOUT)).isTrue();
    }

    @Test
    void successorWithoutReusableControlRemainsPending() {
        database.sql("TRUNCATE push_quality_golden_control_isolation_receipts")
            .fetch().rowsUpdated().block(TIMEOUT);

        assertThat(repository().claimNext("worker-a", Duration.ofSeconds(30)).block(TIMEOUT))
            .isNull();
        assertThat(database.sql("SELECT state FROM push_quality_golden_working_successors WHERE id=:id")
            .bind("id", successor).map((row, ignored) -> row.get("state", String.class))
            .one().block(TIMEOUT)).isEqualTo("CONTROL_PENDING");
    }

    @Test
    void passedControlPublishesExactRevisionAndOneReceiptAtomically() {
        Claimed claimed = preparePassedControl();
        repository().release(claimed, "worker-release", releaseReceipt(claimed)).block(TIMEOUT);

        assertThat(count("push_quality_golden_working_release_receipts")).isEqualTo(1);
        assertThat(database.sql("SELECT state FROM push_quality_golden_working_successors WHERE id=:id")
            .bind("id", successor).map((row, ignored) -> row.get("state", String.class))
            .one().block(TIMEOUT)).isEqualTo("RELEASED");
        assertThat(database.sql("SELECT published_revision_id FROM push_quality_golden_datasets WHERE id=:id")
            .bind("id", golden).map((row, ignored) -> row.get("published_revision_id", UUID.class))
            .one().block(TIMEOUT)).isEqualTo(candidateRevision);
    }

    @ParameterizedTest
    @ValueSource(strings = {"GOLDEN_CONTAMINATED", "CANDIDATE_CONTAMINATED", "CONTROL_CONTAMINATED",
        "CANDIDATE_ARCHIVED", "CONTROL_ARCHIVED", "WRONG_VERSION", "EXTRA_BINDING", "INCOMPLETE_CONTROL"})
    void publicationRejectsChangedScopeAndRollsBackReceipt(String mutation) {
        Claimed claimed = preparePassedControl();
        String sql = switch (mutation) {
            case "GOLDEN_CONTAMINATED" -> "UPDATE push_quality_golden_datasets SET contamination_status='CONTAMINATED'";
            case "CANDIDATE_CONTAMINATED" -> "UPDATE push_quality_dataset_revisions SET contamination_status='CONTAMINATED' WHERE purpose='CALIBRATION'";
            case "CONTROL_CONTAMINATED" -> "UPDATE push_quality_dataset_revisions SET contamination_status='CONTAMINATED' WHERE purpose='HELD_OUT'";
            case "CANDIDATE_ARCHIVED" -> "UPDATE push_quality_datasets SET status='ARCHIVED' WHERE id IN (SELECT dataset_id FROM push_quality_dataset_revisions WHERE purpose='CALIBRATION')";
            case "CONTROL_ARCHIVED" -> "UPDATE push_quality_datasets SET status='ARCHIVED' WHERE id IN (SELECT dataset_id FROM push_quality_dataset_revisions WHERE purpose='HELD_OUT')";
            case "WRONG_VERSION" -> "UPDATE push_quality_dataset_test_run_bindings SET evaluator_version_id=gen_random_uuid()";
            case "EXTRA_BINDING" -> "INSERT INTO push_quality_dataset_test_run_bindings SELECT * FROM push_quality_dataset_test_run_bindings";
            case "INCOMPLETE_CONTROL" -> "UPDATE push_quality_dataset_test_runs SET completed_item_count=119";
            default -> throw new IllegalArgumentException(mutation);
        };
        database.sql(sql).fetch().rowsUpdated().block(TIMEOUT);
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
            repository().release(claimed, "worker-release", releaseReceipt(claimed)).block(TIMEOUT))
            .hasStackTraceContaining(mutation.equals("INCOMPLETE_CONTROL")
                ? "GOLDEN_WORKING_RELEASE_EVIDENCE_INVALID"
                : mutation.equals("WRONG_VERSION") || mutation.equals("EXTRA_BINDING")
                    ? "GOLDEN_WORKING_RELEASE_BINDING_INVALID" : "GOLDEN_WORKING_RELEASE_SCOPE_INVALID");
        assertThat(count("push_quality_golden_working_release_receipts")).isZero();
        assertThat(database.sql("SELECT state FROM push_quality_golden_working_successors WHERE id=:id")
            .bind("id", successor).map((row, ignored) -> row.get("state", String.class))
            .one().block(TIMEOUT)).isEqualTo("CONTROL_PASSED");
        assertThat(database.sql("SELECT count(*) AS value FROM push_quality_golden_datasets WHERE published_revision_id IS NOT NULL")
            .map((row, ignored) -> row.get("value", Long.class)).one().block(TIMEOUT)).isZero();
    }

    private Claimed preparePassedControl() {
        UUID runId = UUID.randomUUID();
        database.sql("""
            INSERT INTO push_quality_golden_working_control_isolation_receipts VALUES(
                gen_random_uuid(),:successor,:project,:golden,'TOV_LETTER_YO',:version,
                :publication,:controlDataset,:controlRevision,:controlSha,120,
                '{}','d','{}',:evidence,'e','f','worker-a',clock_timestamp())
            """).bind("successor", successor).bind("project", project)
            .bind("golden", golden).bind("version", evaluatorVersion)
            .bind("publication", publication).bind("controlDataset", controlDataset)
            .bind("controlRevision", controlRevision).bind("controlSha", "b".repeat(64))
            .bind("evidence", "e".repeat(64)).fetch().rowsUpdated().block(TIMEOUT);
        database.sql("""
            INSERT INTO push_quality_dataset_test_runs VALUES(:run,'COMPLETED',:project,:dataset,
                :revision,:publication,120,120,0,
                '{"evaluators":{"TOV_LETTER_YO":{"evaluated":120,"exactDecisionMatches":120,"exactDecisionAccuracy":1.0}}}'::jsonb)
            """).bind("run", runId).bind("project", project).bind("dataset", controlDataset)
            .bind("revision", controlRevision).bind("publication", publication).fetch().rowsUpdated().block(TIMEOUT);
        database.sql("INSERT INTO push_quality_dataset_test_run_bindings VALUES(:run,:project,:dataset,:revision,'TOV_LETTER_YO',:version)")
            .bind("run", runId).bind("project", project).bind("dataset", controlDataset)
            .bind("revision", controlRevision).bind("version", evaluatorVersion).fetch().rowsUpdated().block(TIMEOUT);
        database.sql("""
            UPDATE push_quality_golden_working_successors
               SET state='CONTROL_PASSED',control_dataset_id=:controlDataset,
                   control_revision_id=:controlRevision,control_run_id=:run,
                   isolation_evidence_hash=:evidence,decision='APPROVED',
                   completed_at=clock_timestamp(),updated_at=clock_timestamp()
             WHERE id=:successor
            """).bind("controlDataset", controlDataset).bind("controlRevision", controlRevision)
            .bind("run", runId).bind("evidence", "e".repeat(64))
            .bind("successor", successor).fetch().rowsUpdated().block(TIMEOUT);

        Claimed claimed = repository().claimNext("worker-release", Duration.ofSeconds(30))
            .block(TIMEOUT);
        assertThat(claimed).isNotNull();
        assertThat(claimed.state()).isEqualTo("CONTROL_PASSED");
        return claimed;
    }

    private com.svedentsov.qa.pushquality.dataset.application.PushGoldenWorkingSuccessorControlPort.ReleaseReceipt releaseReceipt(Claimed claimed) {
        var facts = new java.util.LinkedHashMap<String, Object>();
        facts.put("schemaVersion", "golden-working-release-v1");
        facts.put("successorId", claimed.successorId());
        facts.put("projectId", claimed.projectId());
        facts.put("goldenDatasetId", claimed.goldenDatasetId());
        facts.put("datasetRevisionId", claimed.candidateRevisionId());
        facts.put("contentSha256", claimed.candidateContentSha256());
        facts.put("candidateHash", claimed.candidateHash());
        facts.put("evaluatorCode", claimed.evaluatorCode());
        facts.put("evaluatorVersionId", claimed.evaluatorVersionId());
        facts.put("profilePublicationId", claimed.profilePublicationId());
        facts.put("controlDatasetId", claimed.controlDatasetId());
        facts.put("controlRevisionId", claimed.controlRevisionId());
        facts.put("controlRunId", claimed.controlRunId());
        facts.put("isolationEvidenceHash", claimed.isolationEvidenceHash());
        var canonical = new com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityCanonicalizer(new ObjectMapper());
        return new com.svedentsov.qa.pushquality.dataset.application.PushGoldenWorkingSuccessorControlPort.ReleaseReceipt(
            UUID.randomUUID(), canonical.canonicalJson(facts), canonical.sha256(facts), Instant.now());
    }

    private static String resource(String name) throws java.io.IOException {
        try (var input = PostgresPushGoldenWorkingSuccessorControlRepositoryTest.class
            .getResourceAsStream("/db/migration/" + name)) {
            return new String(java.util.Objects.requireNonNull(input).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    private PostgresPushGoldenWorkingSuccessorControlRepository repository() {
        return new PostgresPushGoldenWorkingSuccessorControlRepository(
            database, new ObjectMapper().findAndRegisterModules(), transactions
        );
    }

    private long count(String table) {
        return database.sql("SELECT count(*) AS value FROM " + table)
            .map((row, ignored) -> row.get("value", Long.class)).one().block(TIMEOUT);
    }
}
