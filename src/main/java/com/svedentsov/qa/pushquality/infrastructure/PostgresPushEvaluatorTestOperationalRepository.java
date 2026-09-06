package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.*;
import io.r2dbc.postgresql.codec.Json;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.ZoneOffset;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Atomically materializes actual run/row/content/approval FK anchors, never a profile. */
@Repository
public class PostgresPushEvaluatorTestOperationalRepository implements PushEvaluatorTestOperationalPort {
    private final DatabaseClient database;
    private final PushEvaluatorTestRunPort jobs;
    private final ObjectMapper mapper;
    private final TransactionalOperator transactions;

    public PostgresPushEvaluatorTestOperationalRepository(DatabaseClient database, PushEvaluatorTestRunPort jobs,
        ObjectMapper mapper, ReactiveTransactionManager transactions) {
        this.database=Objects.requireNonNull(database); this.jobs=Objects.requireNonNull(jobs); this.mapper=Objects.requireNonNull(mapper);
        this.transactions=TransactionalOperator.create(Objects.requireNonNull(transactions));
    }

    @Override public Mono<PushEvaluatorTestRuntimeSnapshot> find(UUID projectId, UUID runId) {
        return database.sql("""
            SELECT input_snapshot_json->'evaluatorTestRuntime' AS runtime FROM push_evaluation_runs
            WHERE project_id=:project AND id=:run AND evaluator_test_run_id=id AND started_at IS NOT NULL
            """).bind("project",projectId).bind("run",runId).map((row,metadata)-> {
                var runtime=decode(row.get("runtime",Json.class));
                if (!projectId.equals(runtime.projectId()) || !runId.equals(runtime.runId())) throw failure("TEST_OPERATIONAL_CONTEXT_INVALID");
                return runtime;
            }).one();
    }

    @Override public Mono<PushEvaluatorTestRuntimeSnapshot> bootstrap(Bootstrap command) {
        return Mono.defer(()->database.sql("SELECT id FROM push_evaluator_test_runs WHERE project_id=:project AND id=:run FOR UPDATE")
            .bind("project",command.runtime().projectId()).bind("run",command.runtime().runId())
            .map((row,metadata)->row.get("id",UUID.class)).one().switchIfEmpty(Mono.error(failure("TEST_RUN_NOT_FOUND")))
            .flatMap(id->jobs.find(command.runtime().projectId(),id)).flatMap(snapshot->{
                command.runtime().requireJob(snapshot.job());
                if (!snapshot.items().stream().map(PushEvaluatorTestRunPort.SelectedItem::executionItemId).toList()
                    .equals(command.inputs().stream().map(Input::executionItemId).toList())) throw failure("TEST_OPERATIONAL_SELECTION_CHANGED");
                return find(snapshot.job().projectId(),snapshot.job().id()).flatMap(existing->{
                    existing.requireJob(snapshot.job());
                    return verifyAnchors(existing,command).thenReturn(existing);
                }).switchIfEmpty(Mono.defer(()->{
                    if (snapshot.job().status()!=PushEvaluatorTestRunPort.Status.PREPARING && snapshot.job().status()!=PushEvaluatorTestRunPort.Status.RUNNING) {
                        return Mono.error(failure("TEST_OPERATIONAL_START_CANCELLED"));
                    }
                    return insertRun(command.runtime(),snapshot.job()).then(insertApproval(command.runtime(),snapshot.job().createdBy()))
                        .thenMany(Flux.range(0,command.inputs().size()).concatMap(index->insertItem(command.runtime(),snapshot.job().createdBy(),
                            snapshot.items().get(index),command.inputs().get(index))))
                        .then(verifyAnchors(command.runtime(),command)).thenReturn(command.runtime());
                }));
            })).as(transactions::transactional);
    }

    private Mono<Void> insertRun(PushEvaluatorTestRuntimeSnapshot runtime, PushEvaluatorTestRunPort.Job job) {
        String input=json(Map.of("snapshotVersion","push-evaluator-test-run-input-v1","evaluatorTestRuntime",runtime));
        return database.sql("""
            INSERT INTO push_evaluation_runs(id,project_id,owner_id,evaluator_test_run_id,root_run_id,run_type,status,
                preflight_status,preflight_summary_json,input_snapshot_json,input_snapshot_hash,config_fingerprint,
                semantic_approval_id,total_rows,created_at,uploaded_at,started_at,updated_at,retention_deadline)
            VALUES(:run,:project,:actor,:run,:run,'INITIAL','EVALUATING','READY','{}',:input,:hash,:config,
                :approval,:count,:now,:now,:now,:now,:deadline)
            """).bind("run",runtime.runId()).bind("project",runtime.projectId()).bind("actor",job.createdBy())
            .bind("input",Json.of(input)).bind("hash",PushEvaluatorTestJson.hash(input))
            .bind("config",runtime.dependencies().fingerprint()).bind("approval",runtime.approvalId()).bind("count",job.itemCount())
            .bind("now",runtime.startedAt().atOffset(ZoneOffset.UTC)).bind("deadline",runtime.retentionDeadline().atOffset(ZoneOffset.UTC))
            .fetch().rowsUpdated().then();
    }

    private Mono<Void> insertApproval(PushEvaluatorTestRuntimeSnapshot runtime, String actor) {
        return database.sql("""
            INSERT INTO push_semantic_execution_approvals(id,project_id,run_id,evaluation_subject_type,evaluation_subject_id,
                agent_name,config_fingerprint,permission_code,authorized_read_scopes,authorized_write_scopes,status,created_by,created_at,expires_at)
            VALUES(:id,:project,:run,'BATCH_RUN',:run,'push-message-semantic-evaluator',:config,'PUSHQUALITY_SEMANTIC_EVALUATE',
                '["PUSHQUALITY_SEMANTIC_BATCH_READ"]','["PUSHQUALITY_SEMANTIC_STAGE_RESULTS_WRITE"]','ACTIVE',:actor,:now,:deadline)
            """).bind("id",runtime.approvalId()).bind("project",runtime.projectId()).bind("run",runtime.runId())
            .bind("config",runtime.dependencies().fingerprint()).bind("actor",actor).bind("now",runtime.startedAt().atOffset(ZoneOffset.UTC))
            .bind("deadline",runtime.retentionDeadline().atOffset(ZoneOffset.UTC)).fetch().rowsUpdated().then();
    }

    private Mono<Void> insertItem(PushEvaluatorTestRuntimeSnapshot runtime, String actor,
        PushEvaluatorTestRunPort.SelectedItem selected, Input input) {
        UUID rowId=selected.executionItemId(), contentId=PushEvaluatorTestRuntimeSnapshot.contentRevisionId(rowId),
            evaluationId=PushEvaluatorTestRuntimeSnapshot.evaluationId(rowId);
        var now=runtime.startedAt().atOffset(ZoneOffset.UTC);
        var versions=runtime.taskVersions();
        return database.sql("""
            INSERT INTO push_content_revisions(id,project_id,origin_row_id,content_hash,artifact_locator,content_visibility,
                created_by,created_at,retention_deadline) VALUES(:id,:project,:row,:hash,:artifact,'AVAILABLE',:actor,:now,:deadline)
            """).bind("id",contentId).bind("project",runtime.projectId()).bind("row",rowId).bind("hash",input.contentHash())
            .bind("artifact",input.artifactLocator()).bind("actor",actor).bind("now",now)
            .bind("deadline",runtime.retentionDeadline().atOffset(ZoneOffset.UTC)).fetch().rowsUpdated()
            .then(database.sql("""
                INSERT INTO push_evaluation_rows(id,project_id,run_id,row_number,origin_row_id,user_id_hmac,content_hash,semantic_state,created_at,updated_at)
                VALUES(:id,:project,:run,:ordinal,:id,:recipient,:hash,'QUEUED',:now,:now)
                """).bind("id",rowId).bind("project",runtime.projectId()).bind("run",runtime.runId())
                .bind("ordinal",selected.executionOrdinal()).bind("recipient",org.springframework.r2dbc.core.Parameter.fromOrEmpty(input.recipientHmac(),String.class)).bind("hash",input.contentHash())
                .bind("now",now).fetch().rowsUpdated())
            .then(database.sql("""
                INSERT INTO push_row_evaluations(id,project_id,source_run_id,root_run_id,source_row_id,origin_row_id,content_revision_id,
                    revision_number,trigger,status,contributes_to_batch_verdict,semantic_state,profile_version,rule_version,
                    prompt_version,rubric_version,model_capability_profile_version,model_fingerprint,
                    semantic_cache_policy,cache_status,approval_id,idempotency_key_hash,request_fingerprint,command_reason,
                    display_metrics_json,requires_human_review,created_by,created_at,started_at)
                VALUES(:id,:project,:run,:run,:row,:row,:content,1,'BATCH_INITIAL','EVALUATING',false,'QUEUED',NULL,:rule,
                    :prompt,:rubric,:capability,:model,'BYPASS','BYPASSED',:approval,:key,:key,'EVALUATOR_TEST_DIAGNOSTIC','{}',false,:actor,:now,:now)
                """).bind("id",evaluationId).bind("project",runtime.projectId()).bind("run",runtime.runId()).bind("row",rowId)
                .bind("content",contentId).bind("rule",PushDeterministicRuleEngine.RULE_SET_VERSION).bind("prompt",versions.promptVersion())
                .bind("rubric",versions.rubricVersion()).bind("capability",versions.modelCapabilityProfileVersion()).bind("model",versions.modelFingerprint())
                .bind("approval",runtime.approvalId()).bind("key",PushEvaluatorTestJson.hash("diagnostic-row:"+rowId))
                .bind("actor",actor).bind("now",now).fetch().rowsUpdated())
            .then(database.sql("UPDATE push_evaluation_rows SET initial_row_evaluation_id=:evaluation,latest_row_evaluation_id=:evaluation WHERE id=:row AND project_id=:project")
                .bind("evaluation",evaluationId).bind("row",rowId).bind("project",runtime.projectId()).fetch().rowsUpdated()).then();
    }

    private Mono<Void> verifyAnchors(PushEvaluatorTestRuntimeSnapshot runtime, Bootstrap command) {
        return Flux.fromIterable(command.inputs()).concatMap(input->database.sql("""
            SELECT count(*) AS count FROM push_evaluation_rows source
            JOIN push_row_evaluations evaluation ON evaluation.id=:evaluation AND evaluation.source_row_id=source.id
                AND evaluation.project_id=source.project_id AND evaluation.source_run_id=source.run_id
            JOIN push_content_revisions content ON content.id=evaluation.content_revision_id AND content.id=:content
                AND content.project_id=source.project_id AND content.origin_row_id=source.origin_row_id
            WHERE source.id=:row AND source.project_id=:project AND source.run_id=:run AND source.content_hash=:hash
                AND source.user_id_hmac IS NOT DISTINCT FROM :recipient AND content.content_hash=:hash AND content.artifact_locator=:artifact
                AND evaluation.profile_version IS NULL AND NOT evaluation.contributes_to_batch_verdict AND evaluation.approval_id=:approval
            """).bind("evaluation",PushEvaluatorTestRuntimeSnapshot.evaluationId(input.executionItemId()))
            .bind("content",PushEvaluatorTestRuntimeSnapshot.contentRevisionId(input.executionItemId())).bind("row",input.executionItemId())
            .bind("project",runtime.projectId()).bind("run",runtime.runId()).bind("hash",input.contentHash())
            .bind("recipient",org.springframework.r2dbc.core.Parameter.fromOrEmpty(input.recipientHmac(),String.class)).bind("artifact",input.artifactLocator()).bind("approval",runtime.approvalId())
            .map((row,metadata)->row.get("count",Long.class)).one()
            .filter(count->count==1).switchIfEmpty(Mono.error(failure("TEST_OPERATIONAL_INPUT_CHANGED")))).then();
    }

    private PushEvaluatorTestRuntimeSnapshot decode(Json json) {
        try { return mapper.readValue(json.asString(),PushEvaluatorTestRuntimeSnapshot.class); }
        catch (Exception invalid) { throw failure("TEST_OPERATIONAL_CONTEXT_INVALID"); }
    }
    private String json(Object value) {
        return PushEvaluatorTestJson.write(mapper,value);
    }
    private static IllegalStateException failure(String code) { return new IllegalStateException(code); }
}
