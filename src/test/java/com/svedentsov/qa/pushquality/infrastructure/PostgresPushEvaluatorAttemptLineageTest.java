package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptLineagePort.Reservation;
import com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptLineagePort.Subject;
import com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptExchangeBindingPort.Selection;
import com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptExchangeBindingPort.Visibility;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorAttemptResultContracts.AttemptResultValues;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

/** Actual V788 over bounded metadata prerequisites. Full schema/runtime is covered separately. */
@Tag("push-quality-postgres")
class PostgresPushEvaluatorAttemptLineageTest {
    private static final PostgreSQLContainer<?> POSTGRES=new PostgreSQLContainer<>("postgres:16-alpine");
    private static final JsonMapper MAPPER=JsonMapper.builder().findAndAddModules().build();
    private static DatabaseClient db;
    private static PostgresPushEvaluatorAttemptLineageAdapter adapter;

    @BeforeAll static void prepare() throws Exception {
        POSTGRES.start();
        try(var connection=DriverManager.getConnection(POSTGRES.getJdbcUrl(),POSTGRES.getUsername(),POSTGRES.getPassword());
            var sql=connection.createStatement()) {
            sql.execute("""
                CREATE ROLE qa_runtime NOLOGIN;
                CREATE TABLE push_evaluation_runs(id UUID PRIMARY KEY,project_id UUID,deleted_at TIMESTAMPTZ,source_expires_at TIMESTAMPTZ);
                CREATE TABLE push_evaluation_rows(id UUID PRIMARY KEY,project_id UUID,run_id UUID,row_number INTEGER,
                    source_state TEXT NOT NULL DEFAULT 'AVAILABLE');
                CREATE TABLE push_row_evaluations(id UUID PRIMARY KEY,project_id UUID,source_run_id UUID,source_row_id UUID);
                CREATE TABLE push_semantic_batches(id UUID PRIMARY KEY,project_id UUID,run_id UUID,semantic_task_type TEXT,
                    evaluation_subject_type TEXT,evaluation_subject_id UUID,status TEXT NOT NULL DEFAULT 'READY',
                    retention_deadline TIMESTAMPTZ NOT NULL DEFAULT now()+interval '1 hour');
                CREATE TABLE push_semantic_stage_attempts(id UUID PRIMARY KEY,project_id UUID,run_id UUID,semantic_batch_id UUID,
                    semantic_task_type TEXT,status TEXT,started_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                    completed_at TIMESTAMPTZ,semantic_execution_id UUID,UNIQUE(project_id,run_id,id));
                CREATE TABLE push_evaluator_template_versions(id UUID PRIMARY KEY,evaluator_code TEXT);
                CREATE TABLE push_evaluator_quality_attempt_members(project_id UUID,run_id UUID,attempt_id UUID,evaluator_version_id UUID,
                    allocation_fraction NUMERIC,PRIMARY KEY(project_id,run_id,attempt_id,evaluator_version_id));
                CREATE TABLE push_semantic_llm_exchanges(attempt_id UUID PRIMARY KEY,input_tokens INTEGER,output_tokens INTEGER);
                CREATE TABLE push_semantic_stage_results(id UUID PRIMARY KEY,project_id UUID,run_id UUID,semantic_batch_id UUID,
                    stage_attempt_id UUID,semantic_task_type TEXT,output_fingerprint TEXT,result_count INTEGER,
                    output_schema_version TEXT NOT NULL DEFAULT 'configurable-evaluator-score-v2');
                CREATE FUNCTION reject_pushquality_append_only_mutation() RETURNS trigger LANGUAGE plpgsql AS $$
                    BEGIN RAISE EXCEPTION 'append only' USING ERRCODE='23514'; END; $$;
                GRANT SELECT,INSERT,UPDATE ON ALL TABLES IN SCHEMA public TO qa_runtime;
                """);
            sql.execute(Files.readString(Path.of("src/main/resources/db/migration/V788__Persist_exact_evaluator_attempt_subjects_and_results.sql")));
            sql.execute(Files.readString(Path.of("src/main/resources/db/migration/V789__Persist_safe_evaluator_attempt_result_values.sql")));
        }
        db=DatabaseClient.create(ConnectionFactories.get("r2dbc:postgresql://"+POSTGRES.getUsername()+":"+POSTGRES.getPassword()
            +"@"+POSTGRES.getHost()+":"+POSTGRES.getMappedPort(5432)+"/"+POSTGRES.getDatabaseName()));
        adapter=new PostgresPushEvaluatorAttemptLineageAdapter(db,MAPPER,new org.springframework.r2dbc.connection.R2dbcTransactionManager(db.getConnectionFactory()));
    }
    @AfterAll static void stop(){ POSTGRES.stop(); }

    @Test void exchangeBindingRequiresAllNineCoordinatesAndUsesOnePhysicalCallAcrossSharedSubjects() {
        var f=fixture(true);
        UUID second=addRow(f,17);
        adapter.reserve(reservation(f,List.of(subject(f,"CHECK_A","a1",f.evaluation()),subject(f,"CHECK_B","b1",f.evaluation()),
            subject(f,"CHECK_A","a2",second),subject(f,"CHECK_B","b2",second)))).block();
        var reader=new PostgresPushEvaluatorAttemptExchangeBindingRepository(db);
        var selected=exchangeSelection(f,"CHECK_A",f.versionA(),"a2");
        var binding=reader.find(selected).block();
        assertThat(binding.selection()).isEqualTo(selected);
        assertThat(binding.selection().rowNumber()).isEqualTo(17);
        assertThat(binding.physicalExchangeId()).isEqualTo(f.attempt());
        assertThat(binding.semanticBatchId()).isEqualTo(f.batch());
        assertThat(binding.subjectCount()).isEqualTo(4);
        assertThat(binding.visibility()).isEqualTo(Visibility.AVAILABLE);
        var other=reader.find(exchangeSelection(f,"CHECK_B",f.versionB(),"b1")).block();
        assertThat(other.physicalExchangeId()).isEqualTo(binding.physicalExchangeId());
        assertThat(other.subjectCount()).isEqualTo(binding.subjectCount());
        for(String field:List.of("project","code","version","run","attempt","member","evaluation","row","ordinal")) {
            var wrong=new Selection(field.equals("project")?UUID.randomUUID():selected.projectId(),
                field.equals("code")?"CHECK_B":selected.evaluatorCode(),field.equals("version")?f.versionB():selected.evaluatorVersionId(),
                field.equals("run")?UUID.randomUUID():selected.runId(),field.equals("attempt")?UUID.randomUUID():selected.attemptId(),
                field.equals("member")?"b2":selected.memberId(),field.equals("evaluation")?f.evaluation():selected.rowEvaluationId(),
                field.equals("row")?f.row():selected.rowId(),field.equals("ordinal")?7:selected.rowNumber());
            assertThat(reader.find(wrong).block()).as(field).isNull();
        }
        // The new reader does not treat a logical execution ID as a neighboring retry's physical call.
        db.sql("UPDATE push_semantic_stage_attempts SET semantic_execution_id=:other WHERE id=:id")
            .bind("other",UUID.randomUUID()).bind("id",f.attempt()).fetch().rowsUpdated().block();
        assertThat(reader.find(selected).block()).isNull();
    }

    @ParameterizedTest @ValueSource(strings={"EXPIRED","DELETED","UNKNOWN","missing","batch-status","batch-deadline","run-deadline"})
    void exchangeVisibilityCoversEverySharedRowAndBothAuthoritativeDeadlines(String blocked) {
        var f=fixture(true);
        UUID second=addRow(f,17);
        adapter.reserve(reservation(f,List.of(subject(f,"CHECK_A","a",f.evaluation()),subject(f,"CHECK_B","b",second)))).block();
        var selected=exchangeSelection(f,"CHECK_A",f.versionA(),"a");
        var other=exchangeSelection(f,"CHECK_B",f.versionB(),"b");
        var reader=new PostgresPushEvaluatorAttemptExchangeBindingRepository(db);
        assertThat(reader.find(selected).block().visibility()).isEqualTo(Visibility.AVAILABLE);
        switch(blocked) {
            case "missing" -> db.sql("DELETE FROM push_evaluation_rows WHERE id=:id").bind("id",other.rowId()).fetch().rowsUpdated().block();
            case "batch-status" -> db.sql("UPDATE push_semantic_batches SET status='EXPIRED' WHERE id=:id").bind("id",f.batch()).fetch().rowsUpdated().block();
            case "batch-deadline" -> db.sql("UPDATE push_semantic_batches SET retention_deadline=clock_timestamp()-interval '1 second' WHERE id=:id")
                .bind("id",f.batch()).fetch().rowsUpdated().block();
            case "run-deadline" -> db.sql("UPDATE push_evaluation_runs SET source_expires_at=clock_timestamp()-interval '1 second' WHERE id=:id")
                .bind("id",f.run()).fetch().rowsUpdated().block();
            default -> db.sql("UPDATE push_evaluation_rows SET source_state=:state WHERE id=:id")
                .bind("state",blocked).bind("id",other.rowId()).fetch().rowsUpdated().block();
        }
        Visibility expected=List.of("DELETED","missing").contains(blocked)?Visibility.DELETED:
            blocked.equals("UNKNOWN")?Visibility.UNAVAILABLE:Visibility.EXPIRED;
        assertThat(reader.find(selected).block().visibility()).isEqualTo(expected);
        assertThat(db.sql("SELECT source_state FROM push_evaluation_rows WHERE id=:id").bind("id",selected.rowId())
            .map((row,ignored)->row.get("source_state",String.class)).one().block()).isEqualTo("AVAILABLE");
    }

    @Test void exchangeBindingHasNoFallbackForMissingManifestDeletedRunOrWrongBatch() {
        var f=fixture(false);
        var selected=new Selection(f.project(),"CHECK_A",f.versionA(),f.run(),f.attempt(),"a",f.evaluation(),f.row(),7);
        var reader=new PostgresPushEvaluatorAttemptExchangeBindingRepository(db);
        assertThat(reader.find(selected).block()).isNull();
        adapter.reserve(reservation(f,List.of(subject(f,"CHECK_A","a",f.evaluation()),subject(f,"CHECK_B","b",f.evaluation())))).block();
        assertThat(reader.find(selected).block()).isNotNull();
        db.sql("UPDATE push_semantic_batches SET run_id=:other WHERE id=:id").bind("other",UUID.randomUUID())
            .bind("id",f.batch()).fetch().rowsUpdated().block();
        assertThat(reader.find(selected).block()).isNull();
        db.sql("UPDATE push_semantic_batches SET run_id=:run WHERE id=:id").bind("run",f.run()).bind("id",f.batch()).fetch().rowsUpdated().block();
        db.sql("UPDATE push_evaluation_runs SET deleted_at=now() WHERE id=:id").bind("id",f.run()).fetch().rowsUpdated().block();
        assertThat(reader.find(selected).block()).isNull();
    }

    @Test void exchangeReadTransactionHoldsRunBatchAndAllSharedSourceLocksUntilPayloadProjectionEnds() throws Exception {
        var f=fixture(true);
        UUID second=addRow(f,17);
        adapter.reserve(reservation(f,List.of(subject(f,"CHECK_A","a",f.evaluation()),subject(f,"CHECK_B","b",second)))).block();
        var selected=exchangeSelection(f,"CHECK_A",f.versionA(),"a");
        var other=exchangeSelection(f,"CHECK_B",f.versionB(),"b");
        var entered=new java.util.concurrent.CountDownLatch(1);
        var release=reactor.core.publisher.Sinks.<Void>one();
        var transaction=org.springframework.transaction.reactive.TransactionalOperator.create(
            new org.springframework.r2dbc.connection.R2dbcTransactionManager(db.getConnectionFactory()));
        var reading=new PostgresPushEvaluatorAttemptExchangeBindingRepository(db).find(selected).flatMap(value->{
            entered.countDown(); return release.asMono().thenReturn(value);
        }).as(transaction::transactional).toFuture();
        try {
            assertThat(entered.await(5,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            try(var connection=DriverManager.getConnection(POSTGRES.getJdbcUrl(),POSTGRES.getUsername(),POSTGRES.getPassword());
                var statement=connection.createStatement()) {
                statement.execute("SET lock_timeout='150ms'");
                for(var update:List.of(
                    "UPDATE push_evaluation_runs SET deleted_at=now() WHERE id='"+f.run()+"'",
                    "UPDATE push_semantic_batches SET status='EXPIRED' WHERE id='"+f.batch()+"'",
                    "UPDATE push_evaluation_rows SET source_state='EXPIRED' WHERE id='"+selected.rowId()+"'",
                    "UPDATE push_evaluation_rows SET source_state='EXPIRED' WHERE id='"+other.rowId()+"'")) {
                    assertThatThrownBy(()->statement.executeUpdate(update)).isInstanceOf(java.sql.SQLException.class)
                        .satisfies(error->assertThat(((java.sql.SQLException)error).getSQLState()).isEqualTo("55P03"));
                }
            }
        } finally { release.tryEmitEmpty(); }
        assertThat(reading.get(5,java.util.concurrent.TimeUnit.SECONDS).visibility()).isEqualTo(Visibility.AVAILABLE);
        assertThat(db.sql("UPDATE push_evaluation_rows SET source_state='EXPIRED' WHERE id=:id")
            .bind("id",other.rowId()).fetch().rowsUpdated().block()).isEqualTo(1);
    }

    private static Selection exchangeSelection(Fixture f,String code,UUID version,String member) {
        var result=new PostgresPushEvaluatorExecutionHistoryRepository(db,MAPPER).findAttemptResult(f.project(),code,f.run(),version,f.attempt(),member).block();
        var subject=result.subject();
        return new Selection(f.project(),code,version,f.run(),f.attempt(),member,subject.rowEvaluationId(),subject.rowId(),subject.rowNumber());
    }

    @Test void readProjectionKeepsExactBatchMembersResultsAndRetentionWithoutPayload() {
        var f=fixture(true);
        UUID second=addRow(f,8);
        var values=List.of(subject(f,"CHECK_A","a1",f.evaluation()),subject(f,"CHECK_B","b1",f.evaluation()),
            subject(f,"CHECK_A","a2",second),subject(f,"CHECK_B","b2",second));
        var history=new PostgresPushEvaluatorExecutionHistoryRepository(db,MAPPER);
        var legacy=history.findAttemptLineage(f.project(),f.run(),f.versionA()).single().block();
        assertThat(legacy.rowResultLineageStatus()).isEqualTo("UNAVAILABLE");
        assertThat(legacy.subjects()).isEmpty();
        adapter.reserve(reservation(f,values)).block();
        var pending=history.findAttemptLineage(f.project(),f.run(),f.versionA()).single().block();
        assertThat(pending.rowResultLineageStatus()).isEqualTo("SUBJECTS_RECORDED");
        assertThat(pending.unavailableReason()).isEqualTo("RESULT_PENDING");
        assertThat(pending.stageResultId()).isNull();
        assertThat(pending.subjects()).extracting(s->s.itemRef()).containsExactly("a1","a2","b1","b2");
        db.sql("UPDATE push_evaluation_rows SET source_state='EXPIRED' WHERE id=:id")
            .bind("id",f.row()).fetch().rowsUpdated().block();
        UUID result=stage(f,4);
        record(f,result,references(values));
        var saved=history.findAttemptLineage(f.project(),f.run(),f.versionA()).single().block();
        assertThat(saved.rowResultLineageStatus()).isEqualTo("RESULTS_RECORDED");
        assertThat(saved.unavailableReason()).isNull();
        assertThat(saved.stageResultId()).isEqualTo(result);
        assertThat(saved.subjects()).filteredOn(s->s.rowId().equals(f.row()))
            .hasSize(2).allSatisfy(s->{assertThat(s.rowNumber()).isEqualTo(7);assertThat(s.sourceState()).isEqualTo("EXPIRED");});
        assertThat(history.findAttemptLineage(f.project(),f.run(),f.versionB()).single().block()).isEqualTo(saved);
        assertThat(MAPPER.valueToTree(saved).toString()).doesNotContain("contentHash","requestText","responseText","oracle","inputValues");
        assertThat(history.findAttemptLineage(UUID.randomUUID(),f.run(),f.versionA()).collectList().block()).isEmpty();
        assertThat(history.findAttemptLineage(f.project(),UUID.randomUUID(),f.versionA()).collectList().block()).isEmpty();
        assertThat(history.findAttemptLineage(f.project(),f.run(),UUID.randomUUID()).collectList().block()).isEmpty();
        db.sql("UPDATE push_evaluation_runs SET deleted_at=now() WHERE id=:id").bind("id",f.run()).fetch().rowsUpdated().block();
        assertThat(history.findAttemptLineage(f.project(),f.run(),f.versionA()).collectList().block()).isEmpty();
    }

    @Test void failedAttemptKeepsSubjectsWithoutInventingStageResultOrAvailableSource() {
        var f=fixture(false);
        adapter.reserve(reservation(f,List.of(subject(f,"CHECK_A","a",f.evaluation()),subject(f,"CHECK_B","b",f.evaluation())))).block();
        db.sql("UPDATE push_semantic_stage_attempts SET status='INVALID_OUTPUT',completed_at=now() WHERE id=:id")
            .bind("id",f.attempt()).fetch().rowsUpdated().block();
        // Even after source removal the pre-call coordinates, not a new anchor row, are retained.
        db.sql("DELETE FROM push_evaluation_rows WHERE id=:id").bind("id",f.row()).fetch().rowsUpdated().block();
        var value=new PostgresPushEvaluatorExecutionHistoryRepository(db,MAPPER)
            .findAttemptLineage(f.project(),f.run(),f.versionA()).single().block();
        assertThat(value.unavailableReason()).isEqualTo("RESULT_NOT_PRODUCED");
        assertThat(value.stageResultId()).isNull();
        assertThat(value.subjects()).hasSize(2).allSatisfy(s->assertThat(s.sourceState()).isEqualTo("DELETED"));
    }

    @Test void readsExactImmutableValuesWithIndependentSourceStateAndExplicitMissingSnapshot() {
        var f=fixture(true);
        UUID second=addRow(f,8);
        var subjects=List.of(subject(f,"CHECK_A","a1",f.evaluation()),subject(f,"CHECK_B","b1",f.evaluation()),
            subject(f,"CHECK_A","a2",second),subject(f,"CHECK_B","b2",second));
        adapter.reserve(reservation(f,subjects)).block();
        var history=new PostgresPushEvaluatorExecutionHistoryRepository(db,MAPPER);
        assertThat(history.findAttemptResult(f.project(),"CHECK_A",f.run(),f.versionA(),f.attempt(),"a2").block().resultStatus())
            .isEqualTo("PENDING");
        db.sql("UPDATE push_semantic_stage_attempts SET status='FAILED' WHERE id=:id").bind("id",f.attempt()).fetch().rowsUpdated().block();
        assertThat(history.findAttemptResult(f.project(),"CHECK_A",f.run(),f.versionA(),f.attempt(),"a2").block().resultStatus())
            .isEqualTo("NOT_PRODUCED");
        UUID result=stage(f,4);
        record(f,result,references(subjects));
        assertThat(history.findAttemptResult(f.project(),"CHECK_A",f.run(),f.versionA(),f.attempt(),"a2").block().unavailableReason())
            .isEqualTo("RESULT_VALUES_NOT_PERSISTED");
        var values=values(subjects);
        assertThat(recordValues(f,result,values)).isEqualTo(4);
        assertThat(recordValues(f,result,MAPPER.createArrayNode().add(values.get(3)).add(values.get(2)).add(values.get(1)).add(values.get(0)))).isEqualTo(4);
        db.sql("UPDATE push_evaluation_rows SET source_state='EXPIRED' WHERE run_id=:id").bind("id",f.run()).fetch().rowsUpdated().block();
        var read=history.findAttemptResult(f.project(),"CHECK_A",f.run(),f.versionA(),f.attempt(),"a2").block();
        assertThat(read.subject().rowEvaluationId()).isEqualTo(second);
        assertThat(read.subject().rowNumber()).isEqualTo(8);
        assertThat(read.subject().sourceState()).isEqualTo("EXPIRED");
        assertThat(read.resultStatus()).isEqualTo("AVAILABLE");
        assertThat(read.stageResultId()).isEqualTo(result);
        assertThat(read.values().rawScore()).isEqualByComparingTo("0");
        var other=history.findAttemptResult(f.project(),"CHECK_A",f.run(),f.versionA(),f.attempt(),"b2").block();
        assertThat(other.subject().evaluatorVersionId()).isEqualTo(f.versionB());
        assertThat(other.values().rawScore()).isEqualByComparingTo("0.75");
        assertThat(MAPPER.valueToTree(read).toString()).doesNotContain("contentHash","requestText","responseText","oracle","inputValues","outputFingerprint");
        assertThat(history.findAttemptResult(UUID.randomUUID(),"CHECK_A",f.run(),f.versionA(),f.attempt(),"a2").block()).isNull();
        assertThat(history.findAttemptResult(f.project(),"CHECK_B",f.run(),f.versionA(),f.attempt(),"a2").block()).isNull();
        assertThat(history.findAttemptResult(f.project(),"CHECK_A",UUID.randomUUID(),f.versionA(),f.attempt(),"a2").block()).isNull();
        assertThat(history.findAttemptResult(f.project(),"CHECK_A",f.run(),UUID.randomUUID(),f.attempt(),"a2").block()).isNull();
        assertThat(history.findAttemptResult(f.project(),"CHECK_A",f.run(),f.versionA(),UUID.randomUUID(),"a2").block()).isNull();
        assertThat(history.findAttemptResult(f.project(),"CHECK_A",f.run(),f.versionA(),f.attempt(),"foreign").block()).isNull();
        db.sql("UPDATE push_evaluation_runs SET deleted_at=now() WHERE id=:id").bind("id",f.run()).fetch().rowsUpdated().block();
        assertThat(history.findAttemptResult(f.project(),"CHECK_A",f.run(),f.versionA(),f.attempt(),"a2").block()).isNull();
    }

    @ParameterizedTest @ValueSource(strings={"score-range","missing-key","private-field","nested-private-field","wrong-schema",
        "missing-member","foreign-ref","foreign-code","duplicate-member","bad-evidence","null-score","wrong-stage"})
    void rejectsUnsafeOrUnboundValueSnapshots(String scenario) {
        var f=fixture(false);
        var subjects=List.of(subject(f,"CHECK_A","a",f.evaluation()),subject(f,"CHECK_B","b",f.evaluation()));
        adapter.reserve(reservation(f,subjects)).block();
        UUID result=stage(f,2);
        record(f,result,references(subjects));
        var values=values(subjects);
        var item=(com.fasterxml.jackson.databind.node.ObjectNode)values.get(0);
        var value=(com.fasterxml.jackson.databind.node.ObjectNode)item.get("value");
        switch(scenario) {
            case "score-range" -> value.put("rawScore",2);
            case "missing-key" -> value.remove("reason");
            case "private-field" -> item.put("contentHash","a".repeat(64));
            case "nested-private-field" -> value.put("providerPayload","must not persist");
            case "wrong-schema" -> value.put("outputSchemaVersion","unknown-v9");
            case "missing-member" -> values.remove(1);
            case "foreign-ref" -> item.put("itemRef","other");
            case "foreign-code" -> item.put("evaluatorCode","OTHER_CHECK");
            case "duplicate-member" -> values.set(1,item.deepCopy());
            case "bad-evidence" -> value.putArray("evidence").addObject().put("quote","no field");
            case "null-score" -> value.putNull("rawScore");
            default -> { }
        }
        assertThatThrownBy(()->recordValues(f,scenario.equals("wrong-stage")?UUID.randomUUID():result,values))
            .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(count("push_evaluator_quality_attempt_result_values",f.attempt())).isZero();
    }

    @Test void categoricalAbstentionUsesItsOwnSchemaAndNoNumericScore() {
        var f=fixture(false);
        var subjects=List.of(subject(f,"CHECK_A","a",f.evaluation()),subject(f,"CHECK_B","b",f.evaluation()));
        adapter.reserve(reservation(f,subjects)).block();
        UUID result=stage(f,2,"configurable-evaluator-v1"); record(f,result,references(subjects));
        var values=values(subjects);
        var categorical=new AttemptResultValues("configurable-evaluator-v1",null,null,
            com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorOutcome.ABSTAIN,null,null,
            com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.AbstainReason.AMBIGUOUS_INPUT,List.of());
        values.forEach(item->((com.fasterxml.jackson.databind.node.ObjectNode)item).set("value",MAPPER.valueToTree(categorical)));
        assertThat(recordValues(f,result,values)).isEqualTo(2);
        var read=new PostgresPushEvaluatorExecutionHistoryRepository(db,MAPPER)
            .findAttemptResult(f.project(),"CHECK_A",f.run(),f.versionA(),f.attempt(),"a").block();
        assertThat(read.values()).isEqualTo(categorical);
    }

    @Test void valueSnapshotIsAppendOnlyAndReplayCannotChangeAScore() {
        var f=fixture(false);
        var subjects=List.of(subject(f,"CHECK_A","a",f.evaluation()),subject(f,"CHECK_B","b",f.evaluation()));
        adapter.reserve(reservation(f,subjects)).block();
        UUID result=stage(f,2); record(f,result,references(subjects));
        var values=values(subjects);recordValues(f,result,values);
        ((com.fasterxml.jackson.databind.node.ObjectNode)values.get(0).get("value")).put("rawScore",0.1);
        assertThatThrownBy(()->recordValues(f,result,values)).hasMessageContaining("replay mismatch");
        for(String sql:List.of("UPDATE push_evaluator_quality_attempt_result_values SET created_at=now() WHERE attempt_id=:id",
            "DELETE FROM push_evaluator_quality_attempt_result_values WHERE attempt_id=:id")) {
            assertThatThrownBy(()->db.sql(sql).bind("id",f.attempt()).fetch().rowsUpdated().block()).hasMessageContaining("append only");
        }
        assertThatThrownBy(()->db.sql("TRUNCATE push_evaluator_quality_attempt_result_values").fetch().rowsUpdated().block())
            .hasMessageContaining("append only");
        assertThat(db.sql("SELECT count(*)::integer AS n FROM pg_proc WHERE proname LIKE '%evaluator_attempt%v789' AND prosecdef")
            .map((row,ignored)->row.get("n",Integer.class)).one().block()).isZero();
    }

    private static com.fasterxml.jackson.databind.node.ArrayNode values(List<Subject> subjects) {
        var result=MAPPER.createArrayNode();
        subjects.forEach(subject->{
            var value=new AttemptResultValues("configurable-evaluator-score-v2",new java.math.BigDecimal(
                subject.evaluatorCode().equals("CHECK_A")?"0":"0.75"),"Saved result",null,null,null,null,List.of());
            result.addObject().put("evaluatorCode",subject.evaluatorCode()).put("itemRef",subject.itemRef()).set("value",MAPPER.valueToTree(value));
        });
        return result;
    }

    private static int recordValues(Fixture f,UUID result,com.fasterxml.jackson.databind.JsonNode values) {
        return db.sql("SELECT public.record_push_evaluator_attempt_values_v789(:p,:r,:a,:i,:v) AS n")
            .bind("p",f.project()).bind("r",f.run()).bind("a",f.attempt()).bind("i",result).bind("v",Json.of(values.toString()))
            .map((row,ignored)->row.get("n",Integer.class)).one().block();
    }

    @Test void reservesSharedVersionsWithExactRowAndCanonicalIdempotency() {
        var f=fixture(false);
        var subjects=List.of(subject(f,"CHECK_B","b",f.evaluation()),subject(f,"CHECK_A","a",f.evaluation()));
        adapter.reserve(reservation(f,subjects)).block();
        adapter.reserve(reservation(f,subjects.reversed())).block();
        var stored=subjects(f);
        assertThat(stored.size()).isEqualTo(2);
        assertThat(stored.get(0).get("evaluatorVersionId").asText()).isEqualTo(f.versionA().toString());
        assertThat(stored.get(1).get("evaluatorVersionId").asText()).isEqualTo(f.versionB().toString());
        assertThat(stored.get(0).get("rowId").asText()).isEqualTo(f.row().toString());
        assertThat(stored.get(0).get("rowNumber").asInt()).isEqualTo(7);
        assertThat(count("push_evaluator_quality_attempt_subjects",f.attempt())).isEqualTo(1);
        assertThat(count("push_semantic_llm_exchanges",f.attempt())).isZero();
        assertThat(count("push_evaluator_quality_attempt_members",f.attempt())).isEqualTo(2);
    }

    @Test void batchKeepsAllFourRowVersionSubjectsAndOneStageResultWithoutUsageDuplication() {
        var f=fixture(true);
        UUID second=addRow(f,8);
        var values=List.of(subject(f,"CHECK_A","a1",f.evaluation()),subject(f,"CHECK_B","b1",f.evaluation()),
            subject(f,"CHECK_A","a2",second),subject(f,"CHECK_B","b2",second));
        adapter.reserve(reservation(f,values)).block();
        db.sql("INSERT INTO push_semantic_llm_exchanges VALUES(:attempt,120,30)").bind("attempt",f.attempt()).fetch().rowsUpdated().block();
        UUID result=stage(f,4);
        assertThat(record(f,result,references(values))).isEqualTo(4);
        assertThat(record(f,result,references(values.reversed()))).isEqualTo(4);
        assertThat(count("push_evaluator_quality_attempt_results",f.attempt())).isEqualTo(1);
        assertThat(count("push_semantic_llm_exchanges",f.attempt())).isEqualTo(1);
        assertThat(db.sql("SELECT sum(allocation_fraction) AS total FROM push_evaluator_quality_attempt_members WHERE attempt_id=:id")
            .bind("id",f.attempt()).map((row,ignored)->row.get("total",java.math.BigDecimal.class)).one().block()).isEqualByComparingTo("1");
        var saved=db.sql("SELECT members_json::text AS members FROM push_evaluator_quality_attempt_results WHERE attempt_id=:id")
            .bind("id",f.attempt()).map((row,ignored)->read(row.get("members",String.class))).one().block();
        assertThat(saved.size()).isEqualTo(4);
        assertThat(saved.toString()).doesNotContain("requestText","responseText","oracle","inputValues");
        // Reading a replay after a physical exchange does not append another subject manifest.
        adapter.reserve(reservation(f,values)).block();
        assertThat(count("push_evaluator_quality_attempt_subjects",f.attempt())).isEqualTo(1);
    }

    @ParameterizedTest @ValueSource(strings={"foreign-project","foreign-run","foreign-batch","foreign-attempt","foreign-row",
        "unknown-evaluator","missing-member","duplicate-ref","late-exchange","late-result","terminal-attempt"})
    void refusesUnprovenSubjectAuthorityBeforeAnyManifest(String scenario) {
        var f=fixture(false);
        var good=List.of(subject(f,"CHECK_A","a",f.evaluation()),subject(f,"CHECK_B","b",f.evaluation()));
        List<Subject> values=switch(scenario) {
            case "foreign-row" -> List.of(subject(f,"CHECK_A","a",addRow(f,8)),good.get(1));
            case "unknown-evaluator" -> List.of(subject(f,"CHECK_OTHER","a",f.evaluation()),good.get(1));
            case "missing-member" -> List.of(good.getFirst());
            default -> good;
        };
        if(scenario.equals("duplicate-ref")) {
            assertThatThrownBy(()->reservation(f,List.of(good.getFirst(),subject(f,"CHECK_B","a",f.evaluation()))))
                .isInstanceOf(IllegalArgumentException.class);
            return;
        }
        if(scenario.equals("late-exchange")) db.sql("INSERT INTO push_semantic_llm_exchanges VALUES(:id,1,1)").bind("id",f.attempt()).fetch().rowsUpdated().block();
        if(scenario.equals("late-result")) stage(f,2);
        if(scenario.equals("terminal-attempt")) db.sql("UPDATE push_semantic_stage_attempts SET status='COMPLETED' WHERE id=:id").bind("id",f.attempt()).fetch().rowsUpdated().block();
        var command=new Reservation(scenario.equals("foreign-project")?UUID.randomUUID():f.project(),
            scenario.equals("foreign-run")?UUID.randomUUID():f.run(),scenario.equals("foreign-batch")?UUID.randomUUID():f.batch(),
            scenario.equals("foreign-attempt")?UUID.randomUUID():f.attempt(),values);
        assertThatThrownBy(()->adapter.reserve(command).block())
            .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class)
            .satisfies(error -> assertThat(((io.r2dbc.spi.R2dbcException)error.getCause()).getSqlState()).isEqualTo("23514"));
        assertThat(count("push_evaluator_quality_attempt_subjects",f.attempt())).isZero();
    }

    @Test void rejectsChangedInputAndResultIdentityAndMissingOutputMembers() {
        var f=fixture(false);
        var values=List.of(subject(f,"CHECK_A","a",f.evaluation()),subject(f,"CHECK_B","b",f.evaluation()));
        adapter.reserve(reservation(f,values)).block();
        var changed=List.of(new Subject(f.evaluation(),"CHECK_A","a","e".repeat(64)),values.get(1));
        assertThatThrownBy(()->adapter.reserve(reservation(f,changed)).block()).hasMessageContaining("replay mismatch");
        UUID result=stage(f,2);
        assertThatThrownBy(()->record(f,result,references(values.subList(0,1)))).hasMessageContaining("differ from reserved");
        assertThatThrownBy(()->record(f,UUID.randomUUID(),references(values))).hasMessageContaining("exact stage");
        assertThat(record(f,result,references(values))).isEqualTo(2);
        assertThatThrownBy(()->record(f,UUID.randomUUID(),references(values))).hasMessageContaining("replay mismatch");
        assertThat(count("push_evaluator_quality_attempt_results",f.attempt())).isEqualTo(1);
    }

    @Test void directForgedInsertAndMutationsAreRejectedAndFunctionsStayInvokerScoped() {
        var f=fixture(false);
        adapter.reserve(reservation(f,List.of(subject(f,"CHECK_A","a",f.evaluation()),subject(f,"CHECK_B","b",f.evaluation())))).block();
        assertThatThrownBy(()->db.sql("UPDATE push_evaluator_quality_attempt_subjects SET subjects_json='[]' WHERE attempt_id=:id")
            .bind("id",f.attempt()).fetch().rowsUpdated().block()).hasMessageContaining("append only");
        assertThatThrownBy(()->db.sql("DELETE FROM push_evaluator_quality_attempt_subjects WHERE attempt_id=:id")
            .bind("id",f.attempt()).fetch().rowsUpdated().block()).hasMessageContaining("append only");
        var forged=subjects(f).deepCopy();
        ((com.fasterxml.jackson.databind.node.ObjectNode)forged.get(0)).put("rowId",UUID.randomUUID().toString());
        var other=fixture(false);
        assertThatThrownBy(()->db.sql("INSERT INTO push_evaluator_quality_attempt_subjects(project_id,run_id,attempt_id,semantic_batch_id,subjects_json) VALUES(:p,:r,:a,:b,:j)")
            .bind("p",other.project()).bind("r",other.run()).bind("a",other.attempt()).bind("b",other.batch())
            .bind("j",Json.of(forged.toString())).fetch().rowsUpdated().block()).hasMessageContaining("identity is inconsistent");
        assertThat(db.sql("SELECT count(*)::integer AS n FROM pg_proc WHERE proname LIKE '%evaluator_attempt%v788' AND prosecdef")
            .map((row,ignored)->row.get("n",Integer.class)).one().block()).isZero();
        assertThat(db.sql("SELECT has_function_privilege('qa_runtime','public.reserve_push_evaluator_attempt_subjects_v788(uuid,uuid,uuid,uuid,jsonb)','EXECUTE') AS ok")
            .map((row,ignored)->row.get("ok",Boolean.class)).one().block()).isTrue();
    }

    @Test void runtimeRoleResolvesOnlyPublicRelationsEvenWithHostileSearchPath() throws Exception {
        var f=fixture(false);
        var values=List.of(subject(f,"CHECK_A","a",f.evaluation()),subject(f,"CHECK_B","b",f.evaluation()));
        try(var connection=DriverManager.getConnection(POSTGRES.getJdbcUrl(),POSTGRES.getUsername(),POSTGRES.getPassword());
            var sql=connection.createStatement()) {
            sql.execute("BEGIN; SET LOCAL ROLE qa_runtime; SET LOCAL search_path=pg_catalog,pg_temp");
            sql.execute("CREATE TEMP TABLE push_evaluator_template_versions(id UUID,evaluator_code TEXT)");
            try(var command=connection.prepareStatement("SELECT public.reserve_push_evaluator_attempt_subjects_v788(?,?,?,?,?::jsonb)")) {
                command.setObject(1,f.project());command.setObject(2,f.run());command.setObject(3,f.batch());command.setObject(4,f.attempt());
                command.setString(5,MAPPER.writeValueAsString(values));
                try(var result=command.executeQuery()){assertThat(result.next()).isTrue();assertThat(result.getInt(1)).isEqualTo(2);}
            }
            sql.execute("COMMIT");
        }
        assertThat(subjects(f)).hasSize(2);
    }

    @Test void normalizedOutputIdentityAndMetadataPublicationCommitOrRollbackTogether() {
        var f=fixture(false);
        var values=List.of(subject(f,"CHECK_A","a",f.evaluation()),subject(f,"CHECK_B","b",f.evaluation()));
        adapter.reserve(reservation(f,values)).block();
        UUID resultId=UUID.randomUUID();
        var write=org.mockito.Mockito.mock(com.svedentsov.qa.pushquality.application.ValidatedSemanticStageResultWrite.class);
        var access=org.mockito.Mockito.mock(com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess.class);
        var output=org.mockito.Mockito.mock(com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreOutput.class);
        var first=org.mockito.Mockito.mock(com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreResult.class);
        var second=org.mockito.Mockito.mock(com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreResult.class);
        org.mockito.Mockito.when(write.access()).thenReturn(access);
        org.mockito.Mockito.when(access.projectId()).thenReturn(f.project());org.mockito.Mockito.when(access.runId()).thenReturn(f.run());
        org.mockito.Mockito.when(access.semanticBatchId()).thenReturn(f.batch());
        org.mockito.Mockito.when(write.stageAttemptId()).thenReturn(f.attempt());org.mockito.Mockito.when(write.stageResultId()).thenReturn(resultId);
        org.mockito.Mockito.when(write.outputFingerprint()).thenReturn("f".repeat(64));org.mockito.Mockito.when(write.output()).thenReturn(output);
        org.mockito.Mockito.when(output.results()).thenReturn(List.of(first,second));
        org.mockito.Mockito.when(first.ruleCode()).thenReturn(com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleCode.of("CHECK_A",com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleGroup.GENERAL));
        org.mockito.Mockito.when(second.ruleCode()).thenReturn(com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleCode.of("CHECK_B",com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleGroup.GENERAL));
        org.mockito.Mockito.when(first.itemRef()).thenReturn("a");org.mockito.Mockito.when(second.itemRef()).thenReturn("b");
        for(var value:List.of(first,second)) {
            org.mockito.Mockito.when(value.score()).thenReturn(java.math.BigDecimal.ZERO);
            org.mockito.Mockito.when(value.reason()).thenReturn("Saved result");
            org.mockito.Mockito.when(value.evidence()).thenReturn(List.of());
        }
        org.mockito.Mockito.when(first.contentHash()).thenReturn("e".repeat(64));org.mockito.Mockito.when(second.contentHash()).thenReturn("a".repeat(64));
        var publication=db.sql("INSERT INTO push_semantic_stage_results VALUES(:i,:p,:r,:b,:a,'CONFIGURABLE_EVALUATOR_EXECUTE',:h,2)")
            .bind("i",resultId).bind("p",f.project()).bind("r",f.run()).bind("b",f.batch()).bind("a",f.attempt()).bind("h","f".repeat(64))
            .fetch().rowsUpdated().thenReturn(new com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort.StageMetadataWriteResult(resultId,"f".repeat(64),false));
        assertThatThrownBy(()->adapter.publishWithMembership(write,publication).block()).hasMessageContaining("differ from reserved");
        assertThat(db.sql("SELECT count(*)::integer AS n FROM push_semantic_stage_results WHERE id=:i").bind("i",resultId)
            .map((row,ignored)->row.get("n",Integer.class)).one().block()).isZero();
        assertThat(count("push_evaluator_quality_attempt_results",f.attempt())).isZero();
        org.mockito.Mockito.when(first.contentHash()).thenReturn("a".repeat(64));
        var wrongSchemaPublication=db.sql("INSERT INTO push_semantic_stage_results VALUES(:i,:p,:r,:b,:a,'CONFIGURABLE_EVALUATOR_EXECUTE',:h,2,'configurable-evaluator-v1')")
            .bind("i",resultId).bind("p",f.project()).bind("r",f.run()).bind("b",f.batch()).bind("a",f.attempt()).bind("h","f".repeat(64))
            .fetch().rowsUpdated().thenReturn(new com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort.StageMetadataWriteResult(resultId,"f".repeat(64),false));
        assertThatThrownBy(()->adapter.publishWithMembership(write,wrongSchemaPublication).block()).hasMessageContaining("safe output schema");
        assertThat(count("push_evaluator_quality_attempt_results",f.attempt())).isZero();
        assertThat(count("push_evaluator_quality_attempt_result_values",f.attempt())).isZero();
        assertThat(db.sql("SELECT count(*)::integer AS n FROM push_semantic_stage_results WHERE id=:i").bind("i",resultId)
            .map((row,ignored)->row.get("n",Integer.class)).one().block()).isZero();
        assertThat(adapter.publishWithMembership(write,publication).block().stageResultId()).isEqualTo(resultId);
        adapter.record(write).block();
        assertThat(count("push_evaluator_quality_attempt_results",f.attempt())).isEqualTo(1);
        assertThat(count("push_evaluator_quality_attempt_result_values",f.attempt())).isEqualTo(1);
    }

    private static Fixture fixture(boolean batch) {
        var f=new Fixture(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID());
        db.sql("INSERT INTO push_evaluation_runs VALUES(:r,:p,NULL)").bind("r",f.run()).bind("p",f.project()).fetch().rowsUpdated().block();
        row(f,f.row(),f.evaluation(),7);
        db.sql("INSERT INTO push_semantic_batches VALUES(:b,:p,:r,'CONFIGURABLE_EVALUATOR_EXECUTE',:t,:s)")
            .bind("b",f.batch()).bind("p",f.project()).bind("r",f.run()).bind("t",batch?"BATCH_RUN":"ROW_REVISION")
            .bind("s",batch?f.run():f.evaluation()).fetch().rowsUpdated().block();
        db.sql("INSERT INTO push_semantic_stage_attempts VALUES(:a,:p,:r,:b,'CONFIGURABLE_EVALUATOR_EXECUTE','RUNNING')")
            .bind("a",f.attempt()).bind("p",f.project()).bind("r",f.run()).bind("b",f.batch()).fetch().rowsUpdated().block();
        db.sql("UPDATE push_semantic_stage_attempts SET semantic_execution_id=id WHERE id=:id")
            .bind("id",f.attempt()).fetch().rowsUpdated().block();
        db.sql("INSERT INTO push_evaluator_template_versions VALUES(:a,'CHECK_A'),(:b,'CHECK_B')").bind("a",f.versionA()).bind("b",f.versionB()).fetch().rowsUpdated().block();
        db.sql("INSERT INTO push_evaluator_quality_attempt_members VALUES(:p,:r,:a,:v1,0.5),(:p,:r,:a,:v2,0.5)")
            .bind("p",f.project()).bind("r",f.run()).bind("a",f.attempt()).bind("v1",f.versionA()).bind("v2",f.versionB()).fetch().rowsUpdated().block();
        return f;
    }
    private static UUID addRow(Fixture f,int number) { UUID evaluation=UUID.randomUUID();row(f,UUID.randomUUID(),evaluation,number);return evaluation; }
    private static void row(Fixture f,UUID row,UUID evaluation,int number) {
        db.sql("INSERT INTO push_evaluation_rows VALUES(:i,:p,:r,:n)").bind("i",row).bind("p",f.project()).bind("r",f.run()).bind("n",number).fetch().rowsUpdated().block();
        db.sql("INSERT INTO push_row_evaluations VALUES(:i,:p,:r,:s)").bind("i",evaluation).bind("p",f.project()).bind("r",f.run()).bind("s",row).fetch().rowsUpdated().block();
    }
    private static UUID stage(Fixture f,int count) {
        return stage(f,count,"configurable-evaluator-score-v2");
    }
    private static UUID stage(Fixture f,int count,String schema) {
        UUID result=UUID.randomUUID();
        db.sql("INSERT INTO push_semantic_stage_results VALUES(:i,:p,:r,:b,:a,'CONFIGURABLE_EVALUATOR_EXECUTE',:h,:n,:schema)")
            .bind("i",result).bind("p",f.project()).bind("r",f.run()).bind("b",f.batch()).bind("a",f.attempt())
            .bind("h","f".repeat(64)).bind("n",count).bind("schema",schema).fetch().rowsUpdated().block();return result;
    }
    private static Subject subject(Fixture f,String code,String ref,UUID evaluation) { return new Subject(evaluation,code,ref,"a".repeat(64)); }
    private static Reservation reservation(Fixture f,List<Subject> values) { return new Reservation(f.project(),f.run(),f.batch(),f.attempt(),values); }
    private static List<Map<String,String>> references(List<Subject> values) { return values.stream().map(s->Map.of("evaluatorCode",s.evaluatorCode(),"itemRef",s.itemRef(),"contentHash",s.contentHash())).toList(); }
    private static int record(Fixture f,UUID result,List<Map<String,String>> refs) {
        return db.sql("SELECT public.record_push_evaluator_attempt_results_v788(:p,:r,:b,:a,:i,:h,:j) AS n")
            .bind("p",f.project()).bind("r",f.run()).bind("b",f.batch()).bind("a",f.attempt()).bind("i",result)
            .bind("h","f".repeat(64)).bind("j",Json.of(MAPPER.valueToTree(refs).toString()))
            .map((row,ignored)->row.get("n",Integer.class)).one().block();
    }
    private static int count(String table,UUID attempt) { return db.sql("SELECT count(*)::integer AS n FROM "+table+" WHERE attempt_id=:i")
        .bind("i",attempt).map((row,ignored)->row.get("n",Integer.class)).one().block(); }
    private static com.fasterxml.jackson.databind.JsonNode subjects(Fixture f) { return db.sql("SELECT subjects_json::text AS value FROM push_evaluator_quality_attempt_subjects WHERE attempt_id=:i")
        .bind("i",f.attempt()).map((row,ignored)->read(row.get("value",String.class))).one().block(); }
    private static com.fasterxml.jackson.databind.JsonNode read(String json) { try {return MAPPER.readTree(json);}catch(Exception e){throw new IllegalArgumentException(e);} }
    private record Fixture(UUID project,UUID run,UUID batch,UUID attempt,UUID row,UUID evaluation,UUID versionA,UUID versionB) { }
}
