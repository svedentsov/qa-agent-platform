package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.agent.PushMessageSemanticEvaluatorAgent;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess;
import com.svedentsov.qa.pushquality.application.PushSemanticExecutionApprovalPort;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/**
 * Exact database-time verification of approval, run and private-batch binding.
 */
@Repository
public class PostgresPushSemanticExecutionApprovalAdapter
    implements PushSemanticExecutionApprovalPort {

    private final DatabaseClient database;

    public PostgresPushSemanticExecutionApprovalAdapter(
        DatabaseClient database
    ) {
        this.database = Objects.requireNonNull(database, "database");
    }

    @Override
    public Mono<Void> requireActive(
        UUID approvalId,
        PushSemanticBatchAccess access
    ) {
        Objects.requireNonNull(approvalId, "approvalId");
        Objects.requireNonNull(access, "access");
        return database.sql("""
                SELECT count(*) AS matching
                  FROM push_semantic_execution_approvals approval
                  JOIN push_evaluation_runs run
                    ON run.id = approval.run_id
                   AND run.project_id = approval.project_id
                  JOIN push_semantic_batches batch
                    ON batch.id = :batchId
                   AND batch.project_id = approval.project_id
                   AND batch.run_id = approval.run_id
                   AND batch.evaluation_subject_type =
                       approval.evaluation_subject_type
                   AND batch.evaluation_subject_id =
                       approval.evaluation_subject_id
                   AND batch.config_fingerprint =
                       approval.config_fingerprint
                 WHERE approval.id = :approvalId
                   AND approval.project_id = :projectId
                   AND approval.run_id = :runId
                   AND approval.agent_name = :agentName
                   AND approval.permission_code = :permission
                   AND approval.authorized_read_scopes =
                       CAST(:readScopes AS jsonb)
                   AND approval.authorized_write_scopes =
                       CAST(:writeScopes AS jsonb)
                   AND approval.status = 'ACTIVE'
                   AND approval.expires_at > clock_timestamp()
                   AND batch.status = 'READY'
                   AND batch.retention_deadline > clock_timestamp()
                   AND batch.semantic_task_type = :taskType
                   AND batch.config_fingerprint =
                       :configFingerprint
                   AND batch.task_input_fingerprint =
                       :taskInputFingerprint
                   AND batch.batch_fingerprint = :batchFingerprint
                   AND batch.versions_json
                       ->> 'evaluationProfileVersion' =
                       :evaluationProfileVersion
                   AND (
                       (
                           approval.evaluation_subject_type =
                               'BATCH_RUN'
                           AND run.status IN (
                               'VALIDATING', 'EVALUATING',
                               'AGGREGATING', 'COMPLETED'
                           )
                           AND approval.evaluation_subject_id =
                               approval.run_id
                           AND run.semantic_approval_id = approval.id
                           AND run.config_fingerprint =
                               approval.config_fingerprint
                       )
                       OR
                       (
                           approval.evaluation_subject_type =
                               'ROW_REVISION'
                           AND run.status IN (
                               'COMPLETED', 'FAILED', 'CANCELLED'
                           )
                           AND EXISTS (
                               SELECT 1
                                 FROM push_row_evaluations revision
                                WHERE revision.id =
                                    approval.evaluation_subject_id
                                  AND revision.project_id =
                                    approval.project_id
                                   AND revision.source_run_id =
                                       approval.run_id
                                   AND revision.approval_id =
                                       approval.id
                                   AND revision.status =
                                       'EVALUATING'
                                   AND NOT revision
                                       .contributes_to_batch_verdict
                                   AND revision.execution_kind <>
                                       'EVALUATOR_RERUN'
                            )
                       )
                       OR
                       (
                           approval.evaluation_subject_type =
                               'EVALUATOR_RERUN'
                           AND run.status = 'COMPLETED'
                           AND EXISTS (
                               SELECT 1
                                 FROM push_evaluator_rerun_operations operation
                                 JOIN push_evaluator_rerun_targets target
                                   ON target.operation_id = operation.id
                                  AND target.project_id = operation.project_id
                                  AND target.source_run_id = operation.source_run_id
                                WHERE operation.id =
                                      approval.evaluation_subject_id
                                  AND operation.project_id = approval.project_id
                                  AND operation.source_run_id = approval.run_id
                                  AND operation.approval_id = approval.id
                                  AND operation.status = 'RUNNING'
                                  AND target.status = 'RUNNING'
                                  AND target.retention_deadline > clock_timestamp()
                           )
                       )
                   )
                """)
            .bind("batchId", access.semanticBatchId())
            .bind("approvalId", approvalId)
            .bind("projectId", access.projectId())
            .bind("runId", access.runId())
            .bind(
                "agentName",
                PushMessageSemanticEvaluatorAgent.AGENT_NAME
            )
            .bind(
                "permission",
                PushMessageSemanticEvaluatorAgent
                    .EXECUTE_PERMISSION
            )
            .bind(
                "readScopes",
                "[\""
                    + PushMessageSemanticEvaluatorAgent
                    .BATCH_READ_SCOPE
                    + "\"]"
            )
            .bind(
                "writeScopes",
                "[\""
                    + PushMessageSemanticEvaluatorAgent
                    .STAGE_WRITE_SCOPE
                    + "\"]"
            )
            .bind("taskType", access.taskType().name())
            .bind(
                "configFingerprint",
                access.configFingerprint()
            )
            .bind(
                "taskInputFingerprint",
                access.taskInputFingerprint()
            )
            .bind(
                "batchFingerprint",
                access.batchFingerprint()
            )
            .bind(
                "evaluationProfileVersion",
                access.versions().evaluationProfileVersion()
            )
            .map((row, ignored) -> number(row.get("matching")))
            .one()
            .flatMap(matching -> matching == 1
                ? Mono.empty()
                : Mono.error(denied()));
    }

    private static long number(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        return Long.parseLong(String.valueOf(value));
    }

    private static IllegalArgumentException denied() {
        return new IllegalArgumentException(
            "semantic execution approval binding is invalid"
        );
    }
}
