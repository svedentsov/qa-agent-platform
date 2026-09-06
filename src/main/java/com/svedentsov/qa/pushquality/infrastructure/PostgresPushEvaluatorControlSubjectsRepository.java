package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushEvaluatorControlSubjectsPort;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import java.util.Objects;
import java.util.UUID;

/** Enumerates frozen items, not exchanges: missing payload/cache lineage cannot hide an item. */
@Repository
public class PostgresPushEvaluatorControlSubjectsRepository implements PushEvaluatorControlSubjectsPort {
    private final DatabaseClient database;
    public PostgresPushEvaluatorControlSubjectsRepository(DatabaseClient database) {
        this.database = Objects.requireNonNull(database);
    }

    @Override public Flux<SubjectAttempt> subjects(UUID projectId, UUID testRunId, UUID evaluatorVersionId) {
        Objects.requireNonNull(projectId);
        Objects.requireNonNull(testRunId);
        Objects.requireNonNull(evaluatorVersionId);
        return database.sql("""
            SELECT item.revision_item_id, item.ordinal, control.operational_run_id,
                   source.id AS row_id, evaluation.id AS row_evaluation_id,
                   lineage.semantic_batch_id, lineage.attempt_id, lineage.status, lineage.item_ref,
                   binding.evaluator_code,
                   COALESCE(evaluation.completed_at IS NOT NULL AND evaluation.failure_code IS NULL
                       AND result.result_count=1 AND result.result_status='COMPLETED', FALSE) AS exact_result_completed
            FROM public.push_quality_dataset_test_runs control
            JOIN public.push_quality_dataset_test_run_bindings binding
              ON binding.run_id=control.id AND binding.project_id=control.project_id
             AND binding.dataset_id=control.dataset_id AND binding.dataset_revision_id=control.dataset_revision_id
             AND binding.evaluator_version_id=:version
            JOIN public.push_quality_dataset_test_run_items item
              ON item.run_id=control.id AND item.project_id=control.project_id
            LEFT JOIN public.push_evaluation_rows source
              ON source.project_id=control.project_id AND source.run_id=control.operational_run_id
             AND source.row_number=item.ordinal
            LEFT JOIN public.push_row_evaluations evaluation
              ON evaluation.id=source.initial_row_evaluation_id AND evaluation.project_id=source.project_id
             AND evaluation.source_run_id=source.run_id AND evaluation.source_row_id=source.id
             AND evaluation.contributes_to_batch_verdict
            LEFT JOIN LATERAL (
                SELECT count(*) AS result_count, min(output->>'status') AS result_status
                FROM jsonb_array_elements(CASE
                    WHEN jsonb_typeof(evaluation.display_metrics_json->'evaluatorResults')='array'
                    THEN evaluation.display_metrics_json->'evaluatorResults' ELSE '[]'::jsonb END) output
                WHERE output->>'evaluatorCode'=binding.evaluator_code
                  AND output->>'evaluatorVersionId'=binding.evaluator_version_id::text
            ) result ON TRUE
            LEFT JOIN LATERAL (
                SELECT DISTINCT attempt.id AS attempt_id, attempt.semantic_batch_id, attempt.status,
                       subject->>'itemRef' AS item_ref
                FROM public.push_evaluator_quality_attempt_members member
                JOIN public.push_semantic_stage_attempts attempt
                  ON attempt.id=member.attempt_id AND attempt.project_id=member.project_id AND attempt.run_id=member.run_id
                JOIN public.push_evaluator_quality_attempt_subjects manifest
                  ON manifest.project_id=attempt.project_id AND manifest.run_id=attempt.run_id
                 AND manifest.attempt_id=attempt.id AND manifest.semantic_batch_id=attempt.semantic_batch_id
                CROSS JOIN LATERAL jsonb_array_elements(manifest.subjects_json) subject
                WHERE member.project_id=control.project_id AND member.run_id=control.operational_run_id
                  AND member.evaluator_version_id=binding.evaluator_version_id
                  AND subject->>'evaluatorVersionId'=binding.evaluator_version_id::text
                  AND subject->>'evaluatorCode'=binding.evaluator_code
                  AND subject->>'rowId'=source.id::text
                  AND subject->>'rowEvaluationId'=evaluation.id::text
            ) lineage ON TRUE
            WHERE control.project_id=:project AND control.id=:testRun
            ORDER BY item.ordinal, lineage.attempt_id
            """).bind("project", projectId).bind("testRun", testRunId).bind("version", evaluatorVersionId)
            .map((row, metadata) -> new SubjectAttempt(row.get("revision_item_id", UUID.class),
                Objects.requireNonNull(row.get("ordinal", Integer.class)), row.get("operational_run_id", UUID.class),
                row.get("row_id", UUID.class), row.get("row_evaluation_id", UUID.class),
                row.get("semantic_batch_id", UUID.class), row.get("attempt_id", UUID.class), row.get("status", String.class),
                Boolean.TRUE.equals(row.get("exact_result_completed", Boolean.class)),
                row.get("item_ref", String.class), row.get("evaluator_code", String.class)))
            .all();
    }
}
