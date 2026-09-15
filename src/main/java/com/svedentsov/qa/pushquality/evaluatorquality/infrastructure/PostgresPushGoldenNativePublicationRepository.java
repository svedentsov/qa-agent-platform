package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeControlPort.Control;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativePublicationPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenSourceIntentFidelityService;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeWorkerPort.Work;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

@Repository
public class PostgresPushGoldenNativePublicationRepository implements PushGoldenNativePublicationPort {
    private final DatabaseClient database;
    private final TransactionalOperator transactions;

    public PostgresPushGoldenNativePublicationRepository(DatabaseClient database, ReactiveTransactionManager manager) {
        this.database = Objects.requireNonNull(database);
        this.transactions = TransactionalOperator.create(Objects.requireNonNull(manager));
    }

    @Override
    public Mono<Publication> admit(Work work, Control control) {
        return transactions.transactional(requireSourceIntentFidelity(work).then(
            find(work, control).switchIfEmpty(Mono.defer(() ->
                insert(work, control).flatMap(id -> seal(id, control).then(attach(id, control)))
                    .then(find(work, control)).switchIfEmpty(invalid("ADMISSION"))))));
    }

    private Mono<Void> requireSourceIntentFidelity(Work work) {
        return database.sql("""
                SELECT public.push_quality_golden_source_intent_fidelity_passes_v870(
                    :projectId, :programId, :goldenDatasetId, NULL::uuid
                ) AS passed
                """)
            .bind("projectId", work.lease().projectId())
            .bind("programId", work.lease().programId())
            .bind("goldenDatasetId", work.goldenDatasetId())
            .map((row, ignored) -> Boolean.TRUE.equals(
                row.get("passed", Boolean.class)
            ))
            .one()
            .filter(Boolean.TRUE::equals)
            .switchIfEmpty(Mono.error(PushGoldenSourceIntentFidelityService.notReached()))
            .then();
    }

    private Mono<UUID> insert(Work work, Control control) {
        return database.sql("""
            INSERT INTO push_quality_golden_working_successors (
                id,project_id,program_id,golden_dataset_id,dataset_revision_id,
                evaluator_code,evaluator_version_id,profile_publication_id,candidate_hash,
                state,control_dataset_id,control_revision_id,created_at,updated_at,
                native_control_id,native_readiness_assessment_id,candidate_dataset_id)
            SELECT md5('golden-native-successor-v1:' || native.id::text)::uuid,
                golden.project_id,golden.program_id,golden.id,candidate.revision_id,
                candidate.evaluator_code,candidate.anchor_evaluator_version_id,run.profile_publication_id,
                candidate.release_hash,'CONTROL_PREPARING',native.dataset_id,native.revision_id,
                clock_timestamp(),clock_timestamp(),native.id,assessment.id,candidate.dataset_id
            FROM push_quality_golden_native_controls native
            JOIN push_quality_golden_dataset_release_candidates candidate ON candidate.id=native.candidate_id
            JOIN push_quality_golden_datasets golden ON golden.id=candidate.golden_dataset_id
                AND golden.project_id=candidate.project_id
            JOIN push_quality_golden_programs program ON program.id=golden.program_id AND program.project_id=golden.project_id
            JOIN push_quality_golden_dataset_readiness_assessments assessment ON assessment.golden_dataset_id=golden.id
                AND assessment.project_id=golden.project_id AND assessment.evaluator_code=golden.evaluator_code
                AND assessment.assessment_hash=golden.readiness_hash AND assessment.status='READY'
            JOIN push_quality_dataset_test_runs run ON run.id=native.test_run_id AND run.project_id=golden.project_id
                AND run.dataset_id=native.dataset_id AND run.dataset_revision_id=native.revision_id
                AND run.run_plan->'request'->>'profilePublicationId'=program.profile_publication_id::text
                AND run.purpose='HELD_OUT' AND run.status='COMPLETED'
                AND run.item_count=native.required_count
                AND run.completed_item_count=run.item_count AND run.failed_item_count=0
                AND COALESCE(run.metrics->>'completedItems','') ~ '^[0-9]+$'
                AND (run.metrics->>'completedItems')::integer=run.item_count
                AND COALESCE(run.metrics->>'failedItems','') ~ '^[0-9]+$'
                AND (run.metrics->>'failedItems')::integer=0
                AND jsonb_typeof(run.metrics->'evaluators')='object'
                AND COALESCE(run.metrics->'evaluators'->candidate.evaluator_code->>'evaluated','') ~ '^[0-9]+$'
                AND (run.metrics->'evaluators'->candidate.evaluator_code->>'evaluated')::integer=run.item_count
            JOIN push_quality_dataset_test_run_bindings binding ON binding.run_id=run.id
                AND binding.project_id=run.project_id AND binding.dataset_id=run.dataset_id
                AND binding.dataset_revision_id=run.dataset_revision_id
                AND binding.evaluator_code=candidate.evaluator_code
                AND binding.evaluator_version_id=candidate.anchor_evaluator_version_id
            WHERE native.id=:control AND native.run_id=:pipeline AND native.golden_dataset_id=:golden
                AND native.candidate_id=:candidate AND native.state='RUNNING'
                AND golden.project_id=:project AND golden.program_id=:program
                AND (SELECT count(*) FROM push_quality_dataset_test_run_bindings exact_binding
                    WHERE exact_binding.run_id=run.id)=1
            ORDER BY assessment.assessment_sequence DESC LIMIT 1
            ON CONFLICT (native_control_id) DO NOTHING RETURNING id
            """).bind("control",control.id()).bind("pipeline",work.lease().runId())
            .bind("golden",work.goldenDatasetId()).bind("candidate",control.candidateId())
            .bind("project",work.lease().projectId()).bind("program",work.lease().programId())
            .map((row,metadata)->row.get("id",UUID.class)).one();
    }

    private Mono<Void> seal(UUID id, Control control) {
        return database.sql("""
            INSERT INTO push_quality_golden_working_control_isolation_receipts (
                id,successor_id,project_id,golden_dataset_id,evaluator_code,evaluator_version_id,
                profile_publication_id,control_dataset_id,control_revision_id,control_content_sha256,item_count,
                binding_canonical_json,binding_hash,evidence_canonical_json,evidence_hash,reference_scope_hash,
                request_hash,audited_by,audited_at)
            SELECT md5('golden-native-successor-isolation-v1:' || successor.id::text)::uuid,
                successor.id,proof.project_id,proof.golden_dataset_id,proof.evaluator_code,
                proof.anchor_evaluator_version_id,successor.profile_publication_id,proof.control_dataset_id,
                proof.control_revision_id,proof.control_content_hash,proof.item_count,proof.binding_canonical_json,
                proof.binding_hash,proof.evidence_canonical_json,proof.evidence_hash,proof.reference_scope_hash,
                proof.request_hash,proof.audited_by,proof.audited_at
            FROM push_quality_golden_working_successors successor
            JOIN push_quality_golden_control_isolation_receipts proof ON proof.project_id=successor.project_id
                AND proof.golden_dataset_id=successor.golden_dataset_id AND proof.candidate_id=:candidate
                AND proof.control_dataset_id=successor.control_dataset_id AND proof.control_revision_id=successor.control_revision_id
                AND proof.evaluator_code=successor.evaluator_code AND proof.anchor_evaluator_version_id=successor.evaluator_version_id
            WHERE successor.id=:id AND successor.native_control_id=:control
            """).bind("id",id).bind("candidate",control.candidateId()).bind("control",control.id())
            .fetch().rowsUpdated().filter(count->count==1).switchIfEmpty(invalid("ISOLATION")).then();
    }

    private Mono<Void> attach(UUID id, Control control) {
        return database.sql("""
            UPDATE push_quality_golden_working_successors successor
               SET state='CONTROL_RUNNING',control_run_id=:run,isolation_evidence_hash=receipt.evidence_hash,
                   revision=successor.revision+1,updated_at=clock_timestamp()
              FROM push_quality_golden_working_control_isolation_receipts receipt
             WHERE successor.id=:id AND receipt.successor_id=successor.id
               AND successor.native_control_id=:control AND successor.state='CONTROL_PREPARING'
            """).bind("id",id).bind("run",control.testRunId()).bind("control",control.id())
            .fetch().rowsUpdated().filter(count->count==1).switchIfEmpty(invalid("CONTROL_LINK")).then();
    }

    private Mono<Publication> find(Work work, Control control) {
        return database.sql("""
            SELECT successor.state,successor.failure_code
              FROM push_quality_golden_working_successors successor
              JOIN push_quality_golden_native_controls native ON native.id=successor.native_control_id
             WHERE successor.native_control_id=:control AND successor.project_id=:project
               AND successor.program_id=:program AND successor.golden_dataset_id=:golden
               AND native.run_id=:pipeline AND native.candidate_id=:candidate
               AND successor.control_run_id=:run
            """).bind("control",control.id()).bind("project",work.lease().projectId())
            .bind("program",work.lease().programId()).bind("golden",work.goldenDatasetId())
            .bind("pipeline",work.lease().runId()).bind("candidate",control.candidateId()).bind("run",control.testRunId())
            .map((row,metadata)->new Publication(row.get("state",String.class),row.get("failure_code",String.class))).one();
    }

    private static <T> Mono<T> invalid(String stage) {
        return Mono.error(new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT,
            "GOLDEN_NATIVE_PUBLICATION_" + stage + "_EVIDENCE_REQUIRED"));
    }
}
