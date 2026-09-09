package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenExecutionCandidatePort;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

@Repository
public class PostgresPushGoldenExecutionCandidateRepository implements PushGoldenExecutionCandidatePort {
    private final DatabaseClient database;
    private final TransactionalOperator transactions;
    public PostgresPushGoldenExecutionCandidateRepository(DatabaseClient database, ReactiveTransactionManager manager) {
        this.database=Objects.requireNonNull(database);
        transactions=TransactionalOperator.create(Objects.requireNonNull(manager));
    }

    @Override public Mono<Receipt> createOrFind(Command command) {
        return create(command,null);
    }

    @Override public reactor.core.publisher.Flux<AdjudicatedSource> adjudicatedSources(UUID projectId, UUID datasetId, UUID waveId) {
        return database.sql("""
            SELECT candidate.id AS candidate_id, unit.id AS unit_id, unit.ordinal, unit.evaluator_code,
                   oracle.id AS oracle_id, oracle.final_label, candidate.artifact_hash,
                   candidate.artifact_locator, candidate.expires_at
            FROM push_quality_golden_dataset_waves wave
            JOIN push_quality_golden_dataset_annotation_units unit ON unit.wave_id=wave.id
              AND unit.project_id=wave.project_id AND unit.golden_dataset_id=wave.golden_dataset_id
              AND unit.evaluator_code=wave.evaluator_code
            JOIN push_quality_golden_execution_candidates candidate ON candidate.id=unit.execution_candidate_id
              AND candidate.project_id=unit.project_id AND candidate.golden_dataset_id=unit.golden_dataset_id
              AND candidate.evaluator_code=unit.evaluator_code
            JOIN push_quality_golden_dataset_oracles oracle ON oracle.unit_id=unit.id
              AND oracle.project_id=unit.project_id AND oracle.golden_dataset_id=unit.golden_dataset_id
              AND oracle.evaluator_code=unit.evaluator_code
            WHERE wave.id=:wave AND wave.project_id=:project AND wave.golden_dataset_id=:dataset
              AND wave.source_purpose='EXECUTION_REGRESSION' AND wave.status IN ('LABELING','ADJUDICATING')
              AND unit.assignment_state='ADJUDICATED' AND unit.source_item_id IS NULL
              AND candidate.source_classification='EXECUTION_DERIVED' AND NOT candidate.control_eligible
              AND candidate.status IN ('PENDING_REVIEW','IN_REVIEW') AND candidate.expires_at>clock_timestamp()
            ORDER BY unit.ordinal,unit.id
            """).bind("project",projectId).bind("dataset",datasetId).bind("wave",waveId)
            .map((row,metadata)->new AdjudicatedSource(row.get("candidate_id",UUID.class),row.get("unit_id",UUID.class),
                row.get("ordinal",Integer.class),row.get("evaluator_code",String.class),row.get("final_label",String.class),
                row.get("oracle_id",UUID.class),row.get("artifact_hash",String.class),row.get("artifact_locator",String.class),
                row.get("expires_at",java.time.OffsetDateTime.class).toInstant())).all();
    }

    @Override public reactor.core.publisher.Flux<ReviewSource> reviewSources(UUID projectId, UUID datasetId,
            String evaluatorCode, java.util.List<UUID> candidateIds) {
        Objects.requireNonNull(projectId); Objects.requireNonNull(datasetId);
        if (evaluatorCode == null || !evaluatorCode.matches("[A-Z][A-Z0-9_]{2,119}")
            || candidateIds == null || candidateIds.isEmpty() || candidateIds.size() > 100
            || candidateIds.stream().anyMatch(Objects::isNull)
            || candidateIds.stream().distinct().count() != candidateIds.size()) {
            return reactor.core.publisher.Flux.error(new IllegalArgumentException("Golden regression selection invalid"));
        }
        return database.sql("""
            SELECT candidate.id,candidate.prepared_content_hash,candidate.artifact_hash,
                candidate.artifact_locator,candidate.expires_at
            FROM push_quality_golden_execution_candidates candidate
            WHERE candidate.project_id=:project AND candidate.golden_dataset_id=:dataset
              AND candidate.evaluator_code=:code AND candidate.id=ANY(:ids)
              AND candidate.status IN ('PENDING_REVIEW','IN_REVIEW') AND candidate.expires_at>clock_timestamp()
              AND candidate.source_classification='EXECUTION_DERIVED' AND NOT candidate.control_eligible
              AND NOT EXISTS (SELECT 1 FROM push_quality_golden_dataset_annotation_units unit
                  WHERE unit.execution_candidate_id=candidate.id AND unit.golden_dataset_id=candidate.golden_dataset_id
                    AND unit.project_id=candidate.project_id)
            ORDER BY array_position(:ids,candidate.id)
            """).bind("project",projectId).bind("dataset",datasetId).bind("code",evaluatorCode)
            .bind("ids",candidateIds.toArray(UUID[]::new))
            .map((row,metadata)->new ReviewSource(row.get("id",UUID.class),row.get("prepared_content_hash",String.class),
                row.get("artifact_hash",String.class),row.get("artifact_locator",String.class),
                row.get("expires_at",java.time.OffsetDateTime.class).toInstant())).all();
    }

    @Override public reactor.core.publisher.Flux<Intake> intakes(UUID projectId,UUID datasetId,UUID candidateId,UUID afterId,int limit) {
        Objects.requireNonNull(projectId); Objects.requireNonNull(datasetId); Objects.requireNonNull(candidateId);
        if(limit<1 || limit>101) return reactor.core.publisher.Flux.error(new IllegalArgumentException("Golden intake page limit invalid"));
        var query=database.sql("""
            SELECT id,candidate_id,evaluator_code,evaluator_version_id,source_run_id,source_attempt_id,
                source_row_evaluation_id,source_row_id,source_row_number,source_member_id,source_content_hash,
                prepared_content_hash,preparation_fingerprint,created_by,created_at,content_representation
            FROM push_quality_golden_execution_candidate_intakes
            WHERE project_id=:project AND golden_dataset_id=:dataset AND candidate_id=:candidate
              AND content_representation='ORIGINAL_V2'
            """+(afterId==null?"":" AND id>:after")+" ORDER BY id LIMIT :limit")
            .bind("project",projectId).bind("dataset",datasetId).bind("candidate",candidateId).bind("limit",limit);
        if(afterId!=null) query=query.bind("after",afterId);
        return query.map((row,metadata)->new Intake(row.get("id",UUID.class),row.get("candidate_id",UUID.class),datasetId,
            new com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptExchangeBindingPort.Selection(projectId,
                row.get("evaluator_code",String.class),row.get("evaluator_version_id",UUID.class),row.get("source_run_id",UUID.class),
                row.get("source_attempt_id",UUID.class),row.get("source_member_id",String.class),row.get("source_row_evaluation_id",UUID.class),
                row.get("source_row_id",UUID.class),row.get("source_row_number",Integer.class)),row.get("source_content_hash",String.class),
            row.get("prepared_content_hash",String.class),row.get("preparation_fingerprint",String.class),row.get("created_by",String.class),
            row.get("created_at",java.time.OffsetDateTime.class).toInstant(),
            ContentRepresentation.ORIGINAL_V2)).all();
    }

    @Override public Mono<Receipt> createOrFindAtRevision(Command command,long expectedDatasetRevision) {
        if(expectedDatasetRevision<1) return Mono.error(new IllegalArgumentException("Golden dataset revision invalid"));
        return create(command,expectedDatasetRevision);
    }

    private Mono<Receipt> create(Command command,Long expectedDatasetRevision) {
        Objects.requireNonNull(command);
        var source=command.source();
        // Serialize intake per target; unlike a no-op UPDATE, this does not mutate an existing candidate.
        var query=database.sql("SELECT id FROM push_quality_golden_datasets WHERE id=:dataset AND project_id=:project AND evaluator_code=:code"
                +(expectedDatasetRevision==null?"":" AND aggregate_revision=:revision")+" FOR UPDATE")
            .bind("dataset",command.datasetId()).bind("project",source.projectId()).bind("code",source.evaluatorCode())
            ;
        if(expectedDatasetRevision!=null) query=query.bind("revision",expectedDatasetRevision);
        return query.map((row,metadata)->row.get("id",UUID.class)).one()
            .switchIfEmpty(Mono.error(new IllegalStateException("GOLDEN_CANDIDATE_TARGET_NOT_FOUND")))
            .flatMap(ignored->find(command).flatMap(found->Mono.just(found))
                .switchIfEmpty(Mono.defer(()->insert(command))))
            .flatMap(receipt->recordIntake(command,receipt).thenReturn(receipt))
            .as(transactions::transactional);
    }

    private Mono<Void> recordIntake(Command command,Receipt receipt) {
        var source=command.source();
        var fields=new java.util.LinkedHashMap<String,Object>();
        fields.put("version","golden-intake-command-v1"); fields.put("candidateId",receipt.id().toString());
        fields.put("commandId",command.id().toString()); fields.put("datasetId",command.datasetId().toString());
        fields.put("source",source); fields.put("sourceHash",command.sourceHash()); fields.put("contentHash",command.contentHash());
        fields.put("policyHash",command.preparationFingerprint()); fields.put("artifactHash",command.artifactHash());
        fields.put("artifactLocator",command.artifactLocator()); fields.put("actor",command.actorId());
        fields.put("createdAt",command.createdAt().toString()); fields.put("expiresAt",command.expiresAt().toString());
        final String fingerprint;
        try {
            var mapper=new com.fasterxml.jackson.databind.ObjectMapper()
                .enable(com.fasterxml.jackson.databind.SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
            fingerprint=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(mapper.writeValueAsBytes(fields)));
        } catch(Exception error) {
            return Mono.error(new IllegalStateException("GOLDEN_INTAKE_FINGERPRINT_FAILED"));
        }
        return database.sql("""
            INSERT INTO push_quality_golden_execution_candidate_intakes(id,command_fingerprint,candidate_id,project_id,golden_dataset_id,
                evaluator_code,evaluator_version_id,source_run_id,source_attempt_id,source_row_evaluation_id,
                source_row_id,source_row_number,source_member_id,source_content_hash,prepared_content_hash,
                preparation_fingerprint,created_by,created_at,content_representation)
            VALUES (:id,:fingerprint,:candidate,:project,:dataset,:code,:version,:run,:attempt,:evaluation,:row,:number,:member,
                :sourceHash,:contentHash,:policyHash,:actor,:created,'ORIGINAL_V2')
            ON CONFLICT (id) DO NOTHING
            """).bind("id",command.id()).bind("fingerprint",fingerprint).bind("candidate",receipt.id()).bind("project",source.projectId())
            .bind("dataset",command.datasetId()).bind("code",source.evaluatorCode()).bind("version",source.evaluatorVersionId())
            .bind("run",source.runId()).bind("attempt",source.attemptId()).bind("evaluation",source.rowEvaluationId())
            .bind("row",source.rowId()).bind("number",source.rowNumber()).bind("member",source.memberId())
            .bind("sourceHash",command.sourceHash()).bind("contentHash",command.contentHash())
            .bind("policyHash",command.preparationFingerprint()).bind("actor",command.actorId())
            .bind("created",command.createdAt().atOffset(ZoneOffset.UTC)).fetch().rowsUpdated()
            .flatMap(count->count>0?Mono.empty():database.sql("SELECT id FROM push_quality_golden_execution_candidate_intakes WHERE id=:id AND command_fingerprint=:fingerprint")
                .bind("id",command.id()).bind("fingerprint",fingerprint).map((row,metadata)->row.get("id",UUID.class)).one()
                .switchIfEmpty(Mono.error(new IllegalStateException("GOLDEN_INTAKE_COMMAND_CONFLICT"))).then());
    }

    private Mono<Receipt> find(Command command) {
        var source=command.source();
        return database.sql("""
            SELECT id,status,revision FROM push_quality_golden_execution_candidates
            WHERE golden_dataset_id=:dataset AND project_id=:project AND evaluator_code=:code
            AND content_representation='ORIGINAL_V2'
            AND (prepared_content_hash=:hash OR (source_run_id=:run AND source_attempt_id=:attempt
                AND source_row_evaluation_id=:evaluation AND source_member_id=:member AND evaluator_version_id=:version))
            ORDER BY id LIMIT 2
            """).bind("dataset",command.datasetId()).bind("project",source.projectId()).bind("code",source.evaluatorCode())
            .bind("hash",command.contentHash()).bind("run",source.runId()).bind("attempt",source.attemptId())
            .bind("evaluation",source.rowEvaluationId()).bind("member",source.memberId()).bind("version",source.evaluatorVersionId())
            .map((row,metadata)->new Receipt(row.get("id",UUID.class),source.projectId(),command.datasetId(),
                row.get("status",String.class),row.get("revision",Long.class),true)).all().collectList()
            .flatMap(rows->rows.isEmpty()?Mono.empty():rows.size()==1?Mono.just(rows.getFirst())
                :Mono.error(new IllegalStateException("GOLDEN_CANDIDATE_DEDUP_AMBIGUOUS")));
    }

    private Mono<Receipt> insert(Command command) {
        var source=command.source();
        return database.sql("""
            INSERT INTO push_quality_golden_execution_candidates(id,project_id,golden_dataset_id,evaluator_code,
                evaluator_version_id,source_run_id,source_attempt_id,source_row_evaluation_id,source_row_id,
                source_row_number,source_member_id,source_content_hash,prepared_content_hash,preparation_fingerprint,
                artifact_hash,artifact_locator,created_by,created_at,expires_at,content_representation)
            VALUES (:id,:project,:dataset,:code,:version,:run,:attempt,:evaluation,:row,:number,:member,
                :sourceHash,:contentHash,:policyHash,:artifactHash,:locator,:actor,:created,:expires,'ORIGINAL_V2')
            RETURNING id,status,revision
            """).bind("id",command.id()).bind("project",source.projectId()).bind("dataset",command.datasetId())
            .bind("code",source.evaluatorCode()).bind("version",source.evaluatorVersionId()).bind("run",source.runId())
            .bind("attempt",source.attemptId()).bind("evaluation",source.rowEvaluationId()).bind("row",source.rowId())
            .bind("number",source.rowNumber()).bind("member",source.memberId()).bind("sourceHash",command.sourceHash())
            .bind("contentHash",command.contentHash()).bind("policyHash",command.preparationFingerprint())
            .bind("artifactHash",command.artifactHash()).bind("locator",command.artifactLocator()).bind("actor",command.actorId())
            .bind("created",command.createdAt().atOffset(ZoneOffset.UTC)).bind("expires",command.expiresAt().atOffset(ZoneOffset.UTC))
            .map((row,metadata)->new Receipt(row.get("id",UUID.class),source.projectId(),command.datasetId(),
                row.get("status",String.class),row.get("revision",Long.class),false)).one();
    }
}
