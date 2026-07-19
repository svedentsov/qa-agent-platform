package com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.spi.R2dbcException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.*;

/** PostgreSQL-адаптер четырёх неизменяемых документов J4. */
@Component
public final class PostgresExploratoryJourneyRepository implements ExploratoryJourneyRepository {

    private final DatabaseClient databaseClient;
    private final ExploratoryHashing hashing;
    private final ExploratoryIntegrity integrity;

    public PostgresExploratoryJourneyRepository(DatabaseClient databaseClient, ObjectMapper mapper) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.hashing = new ExploratoryHashing(Objects.requireNonNull(mapper, "mapper"));
        this.integrity = new ExploratoryIntegrity(hashing);
    }

    @Override
    public Mono<ExplorationPlan> appendPlan(ExplorationPlan plan) {
        ExplorationPlan value = Objects.requireNonNull(plan, "plan");
        try {
            integrity.requirePlan(value);
        } catch (RuntimeException error) {
            return Mono.error(error);
        }
        ExploratoryHashing.EncodedDocument encoded = hashing.encode(value);
        return databaseClient.sql("""
                SELECT stored_hash, created_new
                FROM append_agent_exploratory_plan(
                    :journeyId, :planId, :workspaceId, :taskBoardId, :taskId,
                    :idempotencyKey, :policyVersion, :planHash,
                    :documentHash, :documentJson, :createdAt
                )
                """)
            .bind("journeyId", value.journeyId())
            .bind("planId", value.planId())
            .bind("workspaceId", value.scope().workspaceId())
            .bind("taskBoardId", value.scope().taskBoardId())
            .bind("taskId", value.scope().taskId())
            .bind("idempotencyKey", value.idempotencyKey())
            .bind("policyVersion", value.policyVersion())
            .bind("planHash", value.planHash())
            .bind("documentHash", encoded.documentHash())
            .bind("documentJson", encoded.json())
            .bind("createdAt", value.createdAt())
            .map((row, metadata) -> trim(row.get("stored_hash", String.class)))
            .one()
            .switchIfEmpty(notStored("EXPLORATORY_PLAN_NOT_STORED"))
            .flatMap(hash -> sameHash(value.planHash(), hash, value, "EXPLORATORY_PLAN_REPLAY_MISMATCH"))
            .onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<ExplorationRun> appendRun(ExplorationRun run) {
        ExplorationRun value = Objects.requireNonNull(run, "run");
        try {
            integrity.requireRun(value);
        } catch (RuntimeException error) {
            return Mono.error(error);
        }
        ExploratoryHashing.EncodedDocument encoded = hashing.encode(value);
        return databaseClient.sql("""
                SELECT stored_hash, created_new
                FROM append_agent_exploratory_run(
                    :runId, :journeyId, :workspaceId, :planId, :idempotencyKey,
                    :state, :planHash, :actionPlanHash, :traceHash, :actionCount,
                    :runHash, :documentHash, :documentJson, :startedAt, :finishedAt
                )
                """)
            .bind("runId", value.runId())
            .bind("journeyId", value.journeyId())
            .bind("workspaceId", value.scope().workspaceId())
            .bind("planId", value.planId())
            .bind("idempotencyKey", value.idempotencyKey())
            .bind("state", value.state().name())
            .bind("planHash", value.planHash())
            .bind("actionPlanHash", value.actionPlanHash())
            .bind("traceHash", value.traceHash())
            .bind("actionCount", value.trace().size())
            .bind("runHash", value.runHash())
            .bind("documentHash", encoded.documentHash())
            .bind("documentJson", encoded.json())
            .bind("startedAt", value.startedAt())
            .bind("finishedAt", value.finishedAt())
            .map((row, metadata) -> trim(row.get("stored_hash", String.class)))
            .one()
            .switchIfEmpty(notStored("EXPLORATORY_RUN_NOT_STORED"))
            .flatMap(hash -> sameHash(value.runHash(), hash, value, "EXPLORATORY_RUN_REPLAY_MISMATCH"))
            .onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<FindingPackage> appendFindings(FindingPackage findings) {
        FindingPackage value = Objects.requireNonNull(findings, "findings");
        ExploratoryHashing.EncodedDocument encoded = hashing.encode(value);
        return databaseClient.sql("""
                SELECT stored_hash, created_new
                FROM append_agent_exploratory_findings(
                    :packageId, :journeyId, :runId, :workspaceId, :idempotencyKey,
                    :state, :runHash, :traceHash, :packageHash,
                    :documentHash, :documentJson, :createdAt
                )
                """)
            .bind("packageId", value.packageId())
            .bind("journeyId", value.journeyId())
            .bind("runId", value.runId())
            .bind("workspaceId", value.scope().workspaceId())
            .bind("idempotencyKey", value.idempotencyKey())
            .bind("state", value.state().name())
            .bind("runHash", value.runHash())
            .bind("traceHash", value.traceHash())
            .bind("packageHash", value.packageHash())
            .bind("documentHash", encoded.documentHash())
            .bind("documentJson", encoded.json())
            .bind("createdAt", value.createdAt())
            .map((row, metadata) -> trim(row.get("stored_hash", String.class)))
            .one()
            .switchIfEmpty(notStored("EXPLORATORY_FINDINGS_NOT_STORED"))
            .flatMap(hash -> sameHash(value.packageHash(), hash, value, "EXPLORATORY_FINDINGS_REPLAY_MISMATCH"))
            .onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<VerifiedHumanReview> appendHumanReview(VerifiedHumanReview review) {
        VerifiedHumanReview value = Objects.requireNonNull(review, "review");
        ExploratoryHashing.EncodedDocument encoded = hashing.encode(value);
        return databaseClient.sql("""
                SELECT stored_hash, created_new
                FROM append_agent_exploratory_human_review(
                    :reviewId, :packageId, :journeyId, :runId, :workspaceId,
                    :idempotencyKey, :packageHash, :runHash, :reviewHash,
                    :serverReceiptId, :documentHash, :documentJson, :reviewedAt, :verifiedAt
                )
                """)
            .bind("reviewId", value.claim().reviewId())
            .bind("packageId", value.claim().packageId())
            .bind("journeyId", value.claim().journeyId())
            .bind("runId", value.claim().runId())
            .bind("workspaceId", value.claim().scope().workspaceId())
            .bind("idempotencyKey", value.idempotencyKey())
            .bind("packageHash", value.claim().packageHash())
            .bind("runHash", value.claim().runHash())
            .bind("reviewHash", value.reviewHash())
            .bind("serverReceiptId", value.claim().serverReceiptId())
            .bind("documentHash", encoded.documentHash())
            .bind("documentJson", encoded.json())
            .bind("reviewedAt", value.claim().reviewedAt())
            .bind("verifiedAt", value.verifiedAt())
            .map((row, metadata) -> trim(row.get("stored_hash", String.class)))
            .one()
            .switchIfEmpty(notStored("EXPLORATORY_HUMAN_REVIEW_NOT_STORED"))
            .flatMap(hash -> sameHash(value.reviewHash(), hash, value, "EXPLORATORY_REVIEW_REPLAY_MISMATCH"))
            .onErrorMap(this::mapFailure);
    }

    private <T> Mono<T> sameHash(String expected, String stored, T value, String message) {
        return expected.equals(stored)
            ? Mono.just(value)
            : Mono.error(new ExploratoryJourneyException(ExploratoryFailureCode.STORAGE_REJECTED, message));
    }

    private <T> Mono<T> notStored(String message) {
        return Mono.error(new ExploratoryJourneyException(ExploratoryFailureCode.STORAGE_REJECTED, message));
    }

    private Throwable mapFailure(Throwable error) {
        if (error instanceof ExploratoryJourneyException) {
            return error;
        }
        R2dbcException database = findR2dbc(error);
        if (database != null && "23505".equals(database.getSqlState())) {
            return new ExploratoryJourneyException(
                ExploratoryFailureCode.IDEMPOTENCY_CONFLICT,
                "Ключ повтора J4 уже использован с другим содержимым", error);
        }
        return new ExploratoryJourneyException(
            ExploratoryFailureCode.STORAGE_REJECTED,
            "PostgreSQL отклонил неизменяемую запись J4", error);
    }

    private R2dbcException findR2dbc(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof R2dbcException database) {
                return database;
            }
            current = current.getCause();
        }
        return null;
    }

    private String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
