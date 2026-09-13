package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.Lease;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferenceProtocol;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenReviewPlanningPort;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.UUID;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;

@Repository
public class PostgresPushGoldenReviewPlanningRepository implements PushGoldenReviewPlanningPort {
    private final DatabaseClient database;
    public PostgresPushGoldenReviewPlanningRepository(DatabaseClient database) { this.database=database; }

    @Override
    public Mono<Context> context(Lease lease,UUID datasetId,UUID waveId,String role,UUID initiatedBy) {
        return database.sql("""
                SELECT d.anchor_evaluator_version_id,d.evaluator_code,d.authority_manifest_hash,
                    g.id AS grant_id,g.provider,g.model,g.instruction_hash,v.content_json::TEXT AS definition,
                    policy.policy_json::TEXT AS policy,plan.profile_binding_snapshot::TEXT AS binding
                FROM push_quality_golden_pipeline_runs run
                JOIN push_quality_golden_datasets d ON d.program_id=run.program_id AND d.project_id=run.project_id
                JOIN push_quality_golden_dataset_waves w ON w.golden_dataset_id=d.id AND w.project_id=d.project_id
                JOIN push_quality_golden_evaluator_plans plan ON plan.id=d.evaluator_plan_id AND plan.program_id=d.program_id
                JOIN push_evaluator_template_versions v ON v.id=d.anchor_evaluator_version_id AND v.evaluator_code=d.evaluator_code
                JOIN push_evaluator_quality_policy_versions policy ON policy.id=plan.policy_version_id AND policy.project_id=d.project_id
                    AND policy.evaluator_code=d.evaluator_code
                JOIN push_quality_golden_dataset_participants participant ON participant.golden_dataset_id=d.id
                    AND participant.project_id=d.project_id AND participant.participant_role=:role AND participant.revoked_at IS NULL
                JOIN push_quality_golden_ai_principal_grants g ON g.id=participant.ai_principal_grant_id
                    AND g.project_id=d.project_id AND g.workflow_role=:role AND g.revoked_at IS NULL
                WHERE run.id=:run AND run.project_id=:project AND run.program_id=:program
                    AND run.worker_id=:worker AND run.fencing_token=:token AND run.fence_generation=:generation
                    AND run.status='RUNNING' AND run.lease_until>clock_timestamp()
                    AND d.id=:dataset AND w.id=:wave AND d.authority_model='AI_OPERATED'
                    AND ((:role IN ('REVIEWER_A','REVIEWER_B') AND w.status IN ('LABELING','ADJUDICATING'))
                        OR (:role='ADJUDICATOR' AND w.status='ADJUDICATING'))
                    AND public.push_quality_golden_curator_allowed_v761(:actor,:project)
                """).bind("run",lease.runId()).bind("project",lease.projectId()).bind("program",lease.programId())
            .bind("worker",lease.workerId()).bind("token",lease.fencingToken()).bind("generation",lease.fenceGeneration())
            .bind("dataset",datasetId).bind("wave",waveId).bind("role",role).bind("actor",initiatedBy)
            .map((row,ignored)->new Context(lease.projectId(),lease.programId(),datasetId,waveId,
                row.get("anchor_evaluator_version_id",UUID.class),row.get("evaluator_code",String.class),role,
                row.get("grant_id",UUID.class),row.get("provider",String.class),row.get("model",String.class),
                row.get("authority_manifest_hash",String.class),row.get("instruction_hash",String.class),
                json(row.get("definition",String.class)),json(row.get("policy",String.class)),json(row.get("binding",String.class))))
            .one().switchIfEmpty(Mono.error(new PushQualityFailure(CONFLICT,"GOLDEN_NATIVE_REVIEW_CONTEXT_UNAVAILABLE")));
    }

    @Override
    public Flux<Source> pending(Context context,int limit) {
        return database.sql("""
                SELECT a.id,a.unit_id,u.ordinal,u.frozen_input_hash,u.source_item_id,u.execution_candidate_id,
                    COALESCE(s.artifact_locator,e.artifact_locator) AS locator,
                    e.artifact_hash,e.expires_at,e.status AS execution_status
                FROM push_quality_golden_dataset_assignments a
                JOIN push_quality_golden_dataset_annotation_units u ON u.id=a.unit_id AND u.wave_id=a.wave_id
                JOIN push_quality_golden_ai_principal_grants g ON g.principal_user_id=a.participant_user_id
                    AND g.project_id=a.project_id AND g.workflow_role=a.assignment_role
                LEFT JOIN push_quality_golden_dataset_source_items s ON s.id=u.source_item_id
                    AND s.golden_dataset_id=a.golden_dataset_id AND s.project_id=a.project_id
                LEFT JOIN push_quality_golden_execution_candidates e ON e.id=u.execution_candidate_id
                    AND e.golden_dataset_id=a.golden_dataset_id AND e.project_id=a.project_id
                WHERE a.project_id=:project AND a.golden_dataset_id=:dataset AND a.wave_id=:wave
                    AND a.assignment_role=:role AND g.id=:grant AND g.revoked_at IS NULL
                    AND a.status IN ('AVAILABLE','CLAIMED','EXPIRED')
                    AND ((:role<>'ADJUDICATOR' AND u.assignment_state IN ('AVAILABLE','CLAIMED'))
                        OR (:role='ADJUDICATOR' AND u.assignment_state='DISAGREEMENT'))
                    AND NOT EXISTS(SELECT 1 FROM push_quality_golden_review_packet_members m WHERE m.assignment_id=a.id)
                ORDER BY u.ordinal,a.id LIMIT :limit
                """).bind("project",context.projectId()).bind("dataset",context.goldenDatasetId()).bind("wave",context.waveId())
            .bind("role",context.role()).bind("grant",context.principalGrantId()).bind("limit",limit)
            .map((row,ignored)->new Source(row.get("id",UUID.class),row.get("unit_id",UUID.class),row.get("ordinal",Integer.class),
                row.get("frozen_input_hash",String.class),row.get("source_item_id",UUID.class),row.get("execution_candidate_id",UUID.class),
                row.get("locator",String.class),row.get("artifact_hash",String.class),
                row.get("expires_at",OffsetDateTime.class)==null ? null:row.get("expires_at",OffsetDateTime.class).toInstant(),
                row.get("execution_status",String.class))).all();
    }

    @Override
    public Flux<PrimaryReview> primaryReviews(Context context,UUID unitId) {
        if (!"ADJUDICATOR".equals(context.role()))
            return Flux.error(new PushQualityFailure(CONFLICT,"GOLDEN_NATIVE_REVIEW_NOT_ADJUDICATOR"));
        return database.sql("""
                SELECT reviewer_role,label,rationale FROM push_quality_golden_dataset_votes
                WHERE project_id=:project AND golden_dataset_id=:dataset AND wave_id=:wave AND unit_id=:unit
                    AND reviewer_role IN ('REVIEWER_A','REVIEWER_B') AND vote_revision=1
                ORDER BY reviewer_role
                """).bind("project",context.projectId()).bind("dataset",context.goldenDatasetId()).bind("wave",context.waveId())
            .bind("unit",unitId).map((row,ignored)->new PrimaryReview(row.get("reviewer_role",String.class),
                row.get("label",String.class),row.get("rationale",String.class))).all();
    }
    private static JsonNode json(String text) {
        return PushGoldenInferenceProtocol.parse(text.getBytes(StandardCharsets.UTF_8));
    }
}
