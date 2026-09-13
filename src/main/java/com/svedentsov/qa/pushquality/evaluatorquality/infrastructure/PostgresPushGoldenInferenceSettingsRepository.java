package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferenceSettingsPort;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import java.math.BigDecimal;
import java.util.UUID;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;
import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.*;

@Repository
public class PostgresPushGoldenInferenceSettingsRepository implements PushGoldenInferenceSettingsPort {
    private final DatabaseClient database;
    private final TransactionalOperator transactions;
    public PostgresPushGoldenInferenceSettingsRepository(DatabaseClient database, ReactiveTransactionManager manager) {
        this.database=database;
        this.transactions=TransactionalOperator.create(manager);
    }

    @Override
    public Mono<Snapshot> freeze(Lease lease,UUID datasetId,String role,UUID grant,Settings settings) {
        return transactions.transactional(Mono.defer(() -> {
            String hash=PushGoldenInferenceSettingsPort.fingerprint(settings);
            return requireLease(lease).then(find(lease,datasetId,role))
                .switchIfEmpty(Mono.defer(() -> database.sql("""
                    INSERT INTO push_quality_golden_inference_settings(run_id,golden_dataset_id,project_id,program_id,
                        role,principal_grant_id,provider,model,context_tokens,maximum_output_tokens,temperature,timeout_seconds,settings_hash)
                    VALUES (:run,:dataset,:project,:program,:role,:grant,:provider,:model,:context,:output,:temperature,:timeout,:hash)
                    """).bind("run",lease.runId()).bind("dataset",datasetId).bind("project",lease.projectId())
                    .bind("program",lease.programId()).bind("role",role).bind("grant",grant)
                    .bind("provider",settings.provider()).bind("model",settings.model()).bind("context",settings.contextTokens())
                    .bind("output",settings.maximumOutputTokens()).bind("temperature",settings.temperature())
                    .bind("timeout",settings.timeoutSeconds()).bind("hash",hash).fetch().rowsUpdated()
                    .then(find(lease,datasetId,role))))
                .flatMap(existing -> existing.principalGrantId().equals(grant) && existing.hash().equals(hash)
                    ? Mono.just(existing) : Mono.error(failure("GOLDEN_INFERENCE_SETTINGS_DRIFT")));
        }));
    }

    @Override
    public Mono<Snapshot> require(Lease lease,UUID datasetId,String role) {
        return transactions.transactional(requireLease(lease).then(find(lease,datasetId,role))
            .switchIfEmpty(Mono.error(failure("GOLDEN_INFERENCE_SETTINGS_NOT_FROZEN"))));
    }

    private Mono<Snapshot> find(Lease lease,UUID datasetId,String role) {
        return database.sql("""
                SELECT * FROM push_quality_golden_inference_settings WHERE run_id=:run AND golden_dataset_id=:dataset
                    AND project_id=:project AND program_id=:program AND role=:role
                """).bind("run",lease.runId()).bind("dataset",datasetId).bind("project",lease.projectId())
            .bind("program",lease.programId()).bind("role",role).map((row,ignored)-> {
                var settings=new Settings(row.get("provider",String.class),row.get("model",String.class),
                    row.get("context_tokens",Integer.class),row.get("maximum_output_tokens",Integer.class),
                    row.get("temperature",BigDecimal.class),row.get("timeout_seconds",Integer.class));
                String hash=row.get("settings_hash",String.class);
                if (!PushGoldenInferenceSettingsPort.fingerprint(settings).equals(hash))
                    throw failure("GOLDEN_INFERENCE_SETTINGS_HASH_MISMATCH");
                return new Snapshot(row.get("principal_grant_id",UUID.class),settings,hash);
            }).one();
    }

    private Mono<Void> requireLease(Lease lease) {
        return database.sql("""
                SELECT id FROM push_quality_golden_pipeline_runs
                WHERE id=:run AND project_id=:project AND program_id=:program AND status='RUNNING'
                    AND worker_id=:worker AND fencing_token=:token AND fence_generation=:generation
                    AND lease_until>clock_timestamp() FOR UPDATE
                """).bind("run",lease.runId()).bind("project",lease.projectId()).bind("program",lease.programId())
            .bind("worker",lease.workerId()).bind("token",lease.fencingToken()).bind("generation",lease.fenceGeneration())
            .map((row,ignored)->row.get("id",UUID.class)).one()
            .switchIfEmpty(Mono.error(failure("GOLDEN_INFERENCE_OWNER_FENCED"))).then();
    }
    private static PushQualityFailure failure(String code) { return new PushQualityFailure(CONFLICT,code); }
}
