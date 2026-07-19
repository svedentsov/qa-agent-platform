package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.*;

/** PostgreSQL-адаптер неизменяемого журнала J2 с проверкой идемпотентного повтора в БД. */
@Component
public final class PostgresRegressionJourneyRepository implements RegressionJourneyRepository {

    private final DatabaseClient databaseClient;
    private final RegressionJourneyCodec codec;

    public PostgresRegressionJourneyRepository(DatabaseClient databaseClient, ObjectMapper mapper) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.codec = new RegressionJourneyCodec(mapper);
    }

    @Override
    public Mono<RegressionAssessment> appendAssessment(RegressionAssessment assessment) {
        RegressionAssessment value = Objects.requireNonNull(assessment, "assessment");
        try {
            RegressionIntegrity.requireAssessment(value);
        } catch (RuntimeException error) {
            return Mono.error(error);
        }
        RegressionJourneyCodec.Encoded encoded = codec.encode(value);
        DatabaseClient.GenericExecuteSpec query = databaseClient.sql("""
            SELECT stored_hash, created_new
            FROM append_workspace_regression_assessment(
                :journeyId, :workspaceId, :idempotencyKey, :repositoryId,
                :baseRef, :baseCommit, :headRef, :headCommit,
                :diffSnapshotHash, :diffHash, :impactHash, :affectedHash,
                :planStatus, :planHash, :selectedHash, :evaluationStatus,
                :recall, :precision, :targetRecall, :targetPrecision,
                :assessmentHash, :documentHash, :documentJson,
                :observedAt, :createdAt
            )
            """)
            .bind("journeyId", value.journeyId())
            .bind("workspaceId", value.workspaceId())
            .bind("idempotencyKey", value.idempotencyKey())
            .bind("repositoryId", value.diff().repositoryId())
            .bind("baseRef", value.diff().base().ref())
            .bind("baseCommit", value.diff().base().commitHash())
            .bind("headRef", value.diff().head().ref())
            .bind("headCommit", value.diff().head().commitHash())
            .bind("diffSnapshotHash", value.diff().snapshotHash())
            .bind("diffHash", value.diff().diffHash())
            .bind("impactHash", value.impact().impactHash())
            .bind("affectedHash", value.affectedTests().testSetHash())
            .bind("planStatus", value.plan().status().name())
            .bind("planHash", value.plan().planHash())
            .bind("selectedHash", value.plan().selectedTestSetHash())
            .bind("evaluationStatus", value.evaluation().status().name())
            .bind("targetRecall", value.evaluation().targetRecallBasisPoints())
            .bind("targetPrecision", value.evaluation().targetPrecisionBasisPoints())
            .bind("assessmentHash", value.assessmentHash())
            .bind("documentHash", encoded.hash())
            .bind("documentJson", encoded.json())
            .bind("observedAt", value.diff().observedAt())
            .bind("createdAt", value.createdAt());
        query = bindMetric(query, "recall", value.evaluation().recall());
        query = bindMetric(query, "precision", value.evaluation().precision());
        return query.map((row, metadata) -> row.get("stored_hash", String.class))
            .one()
            .switchIfEmpty(Mono.error(new IllegalStateException("REGRESSION_ASSESSMENT_NOT_STORED")))
            .flatMap(stored -> value.assessmentHash().equals(trim(stored))
                ? Mono.just(value)
                : Mono.error(new IllegalStateException("REGRESSION_ASSESSMENT_REPLAY_MISMATCH")));
    }

    @Override
    public Mono<VerifiedCiReceipt> appendCiReceipt(
        UUID journeyId,
        String idempotencyKey,
        VerifiedCiReceipt receipt
    ) {
        VerifiedCiReceipt value = Objects.requireNonNull(receipt, "receipt");
        if (!Objects.equals(journeyId, value.journeyId())) {
            return Mono.error(new IllegalArgumentException("REGRESSION_CI_JOURNEY_MISMATCH"));
        }
        try {
            RegressionIntegrity.requireCiReceipt(value);
        } catch (RuntimeException error) {
            return Mono.error(error);
        }
        String safeIdempotencyKey;
        try {
            safeIdempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
        } catch (RuntimeException error) {
            return Mono.error(error);
        }
        RegressionJourneyCodec.Encoded encoded = codec.encode(value);
        return databaseClient.sql("""
            SELECT stored_hash, created_new
            FROM append_workspace_regression_ci_receipt(
                :receiptId, :journeyId, :workspaceId, :idempotencyKey,
                :provider, :project, :pipeline, :externalRunId, :attempt,
                :bindingHash, :diffSnapshotHash, :baseCommit, :headCommit,
                :planHash, :selectedHash, :configHash, :assessmentHash,
                :approvalTargetHash, :approvalHash, :outcome, :exitCode,
                :resultDigest, :verifierId, :startedAt, :finishedAt, :verifiedAt,
                :receiptHash, :documentHash, :documentJson
            )
            """)
            .bind("receiptId", value.receiptId())
            .bind("journeyId", journeyId)
            .bind("workspaceId", value.binding().workspaceId())
            .bind("idempotencyKey", safeIdempotencyKey)
            .bind("provider", value.handle().provider())
            .bind("project", value.handle().project())
            .bind("pipeline", value.handle().pipeline())
            .bind("externalRunId", value.handle().externalRunId())
            .bind("attempt", value.handle().attempt())
            .bind("bindingHash", value.binding().bindingHash())
            .bind("diffSnapshotHash", value.binding().diffSnapshotHash())
            .bind("baseCommit", value.binding().baseCommit())
            .bind("headCommit", value.binding().headCommit())
            .bind("planHash", value.binding().regressionPlanHash())
            .bind("selectedHash", value.binding().selectedTestSetHash())
            .bind("configHash", value.binding().ciConfigurationHash())
            .bind("assessmentHash", value.binding().assessmentHash())
            .bind("approvalTargetHash", value.binding().approvalTargetHash())
            .bind("approvalHash", value.binding().approvalHash())
            .bind("outcome", value.outcome().name())
            .bind("exitCode", value.exitCode())
            .bind("resultDigest", value.resultDigest())
            .bind("verifierId", value.verifierId())
            .bind("startedAt", value.startedAt())
            .bind("finishedAt", value.finishedAt())
            .bind("verifiedAt", value.verifiedAt())
            .bind("receiptHash", value.receiptHash())
            .bind("documentHash", encoded.hash())
            .bind("documentJson", encoded.json())
            .map((row, metadata) -> row.get("stored_hash", String.class))
            .one()
            .switchIfEmpty(Mono.error(new IllegalStateException("REGRESSION_CI_RECEIPT_NOT_STORED")))
            .flatMap(stored -> value.receiptHash().equals(trim(stored))
                ? Mono.just(value)
                : Mono.error(new IllegalStateException("REGRESSION_CI_RECEIPT_REPLAY_MISMATCH")));
    }

    private DatabaseClient.GenericExecuteSpec bindMetric(
        DatabaseClient.GenericExecuteSpec query,
        String name,
        MetricValue metric
    ) {
        return metric.evaluated()
            ? query.bind(name, metric.basisPoints())
            : query.bindNull(name, Integer.class);
    }

    private String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
