package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application
    .PushEvaluatorUsageAttributionPort;
import com.svedentsov.qa.pushquality.application
    .PushEvaluatorUsageAttributionPort.Command;
import com.svedentsov.qa.pushquality.application
    .PushEvaluatorUsageAttributionPort.SharedCommand;
import com.svedentsov.qa.pushquality.application
    .PushEvaluatorUsageAttributionPort.WriteDisposition;
import com.svedentsov.qa.pushquality.application
    .PushEvaluatorUsageAttributionPort.WriteResult;
import io.r2dbc.spi.Row;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * Persists authoritative one-call/one-evaluator usage lineage. Provider and
 * model come only from the exact durable exchange; price identity comes only
 * from the effective immutable rate card.
 */
@Repository
public class PostgresPushEvaluatorUsageAttributionAdapter
    implements PushEvaluatorUsageAttributionPort {

    private final DatabaseClient database;
    private final String pricingCurrency;

    @Autowired
    public PostgresPushEvaluatorUsageAttributionAdapter(
        DatabaseClient database,
        @Value("${app.pushquality.evaluator-quality.pricing-currency:USD}")
        String pricingCurrency
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.pricingCurrency = requireCurrency(pricingCurrency);
    }

    public PostgresPushEvaluatorUsageAttributionAdapter(
        DatabaseClient database
    ) {
        this(database, "USD");
    }

    @Override
    public boolean authoritativeProducer() {
        return true;
    }

    @Override
    public Mono<Void> reserveSharedCall(SharedCommand command) {
        SharedCommand required = Objects.requireNonNull(command, "command");
        return database.sql("""
                SELECT reserve_push_evaluator_quality_shared_call_v753(
                    :projectId, :runId, :semanticBatchId, :attemptId,
                    CAST(:evaluatorCodes AS TEXT[])
                ) AS member_count
                """)
            .bind("projectId", required.projectId())
            .bind("runId", required.runId())
            .bind("semanticBatchId", required.semanticBatchId())
            .bind("attemptId", required.attemptId())
            .bind(
                "evaluatorCodes",
                required.evaluatorCodes().toArray(String[]::new)
            )
            .map((row, ignored) -> required(
                row, "member_count", Number.class
            ).intValue())
            .one()
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "shared evaluator reservation returned no authority"
            )))
            .flatMap(memberCount -> memberCount
                == required.evaluatorCodes().size()
                ? Mono.<Void>empty()
                : Mono.error(new IllegalStateException(
                    "shared evaluator reservation member count mismatch"
                )));
    }

    @Override
    public Mono<WriteResult> recordSharedCall(SharedCommand command) {
        SharedCommand required = Objects.requireNonNull(command, "command");
        return database.sql("""
                SELECT disposition, token_usage_confirmed,
                       input_tokens, output_tokens
                  FROM record_push_evaluator_quality_shared_call_v753(
                      :projectId, :runId, :semanticBatchId, :attemptId,
                      CAST(:evaluatorCodes AS TEXT[]),
                      CAST(:pricingCurrency AS CHAR(3))
                  )
                """)
            .bind("projectId", required.projectId())
            .bind("runId", required.runId())
            .bind("semanticBatchId", required.semanticBatchId())
            .bind("attemptId", required.attemptId())
            .bind(
                "evaluatorCodes",
                required.evaluatorCodes().toArray(String[]::new)
            )
            .bind("pricingCurrency", pricingCurrency)
            .map((row, ignored) -> new WriteResult(
                WriteDisposition.valueOf(required(
                    row, "disposition", String.class
                )),
                Boolean.TRUE.equals(required(
                    row, "token_usage_confirmed", Boolean.class
                )),
                required(row, "input_tokens", Number.class).intValue(),
                required(row, "output_tokens", Number.class).intValue()
            ))
            .one()
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "shared evaluator attribution returned no authority"
            )));
    }

    @Override
    public Mono<WriteResult> recordExactCall(Command command) {
        return recordExactCall(command, false);
    }

    @Override
    public Mono<WriteResult> recordCancelledDiagnosticCall(Command command) {
        return recordExactCall(command, true);
    }

    private Mono<WriteResult> recordExactCall(Command command, boolean cancelledDiagnostic) {
        Command required = Objects.requireNonNull(command, "command");
        UUID evaluatorVersionId = required.exactEvaluatorVersionId();
        int evaluatorVersionNumber = required.exactEvaluatorVersionNumber();
        Mono<Resolution> authority = resolve(
            required,
            evaluatorVersionId,
            evaluatorVersionNumber,
            cancelledDiagnostic
        ).switchIfEmpty(Mono.error(new IllegalStateException(
            "evaluator usage attribution authority is invalid"
        )));
        return load(required, evaluatorVersionId)
            .flatMap(stored -> authority.map(resolution ->
                replay(stored, resolution)))
            .switchIfEmpty(Mono.defer(() -> authority.flatMap(resolution -> {
                if (resolution.provider() == null
                    || resolution.model() == null) {
                    return Mono.just(WriteResult.unavailable());
                }
                Attribution expected = Attribution.from(
                    required,
                    evaluatorVersionId,
                    resolution,
                    pricingCurrency
                );
                return insert(expected)
                    .flatMap(inserted -> load(
                        required,
                        evaluatorVersionId
                    )
                        .switchIfEmpty(Mono.error(new IllegalStateException(
                            "evaluator usage attribution persistence failed"
                        )))
                        .flatMap(stored -> stored.equals(expected)
                            ? Mono.just(new WriteResult(
                                inserted
                                    ? WriteDisposition.STORED
                                    : WriteDisposition.REPLAYED,
                                resolution.tokenUsageConfirmed(),
                                resolution.inputTokens() == null
                                    ? 0 : resolution.inputTokens(),
                                resolution.outputTokens() == null
                                    ? 0 : resolution.outputTokens()
                            ))
                            : Mono.error(new IllegalStateException(
                                "evaluator usage attribution idempotency mismatch"
                            ))));
            })));
    }

    private WriteResult replay(
        Attribution stored,
        Resolution resolution
    ) {
        boolean confirmed = resolution.tokenUsageConfirmed();
        String expectedStatus = !confirmed
            ? "UNAVAILABLE"
            : stored.rateCardVersionId() == null
                ? "NOT_CONFIGURED" : "EXACT";
        if (resolution.provider() == null
            || resolution.model() == null
            || !stored.provider().equals(resolution.provider())
            || !stored.model().equals(resolution.model())
            || !stored.currency().equals(pricingCurrency)
            || !stored.attributionStatus().equals(expectedStatus)) {
            throw new IllegalStateException(
                "evaluator usage attribution idempotency mismatch"
            );
        }
        return new WriteResult(
            WriteDisposition.REPLAYED,
            confirmed,
            confirmed ? resolution.inputTokens() : 0,
            confirmed ? resolution.outputTokens() : 0
        );
    }

    private Mono<Resolution> resolve(
        Command command,
        UUID evaluatorVersionId,
        int evaluatorVersionNumber,
        boolean cancelledDiagnostic
    ) {
        return database.sql("""
                SELECT exchange.provider_name AS provider,
                       exchange.model_name AS model,
                       exchange.token_usage_confirmed,
                       exchange.input_tokens,
                       exchange.output_tokens,
                       card.id AS rate_card_version_id,
                       btrim(card.currency) AS rate_card_currency,
                       attempt.started_at
                  FROM push_semantic_stage_attempts attempt
                  JOIN push_evaluation_runs run
                    ON run.id = attempt.run_id
                   AND run.project_id = attempt.project_id
                  JOIN push_semantic_evaluator_bindings_v783 publication
                    ON publication.project_id = run.project_id
                   AND publication.run_id = run.id
                  JOIN push_evaluator_template_versions evaluator_version
                    ON evaluator_version.id = :evaluatorVersionId
                   AND evaluator_version.evaluator_code = :evaluatorCode
                   AND evaluator_version.version_number
                       = :evaluatorVersionNumber
                  JOIN push_evaluator_quality_attempt_members member
                    ON member.project_id = attempt.project_id
                   AND member.run_id = attempt.run_id
                   AND member.attempt_id = attempt.id
                   AND member.evaluator_version_id = :evaluatorVersionId
                 CROSS JOIN LATERAL jsonb_array_elements(
                       publication.evaluator_bindings_json
                   ) binding
             LEFT JOIN push_semantic_llm_exchanges exchange
                    ON exchange.attempt_id = attempt.id
                   AND exchange.project_id = attempt.project_id
                   AND exchange.run_id = attempt.run_id
                   AND exchange.semantic_batch_id = attempt.semantic_batch_id
                   AND exchange.semantic_task_type
                       = attempt.semantic_task_type
             LEFT JOIN LATERAL (
                       SELECT rate.id, rate.currency
                         FROM push_evaluator_quality_rate_card_versions rate
                        WHERE rate.provider = exchange.provider_name
                          AND rate.model = exchange.model_name
                          AND rate.currency = :pricingCurrency
                          AND rate.effective_from <= attempt.started_at
                          AND (
                              rate.effective_until IS NULL
                              OR rate.effective_until > attempt.started_at
                          )
                        ORDER BY rate.effective_from DESC, rate.id
                        LIMIT 1
                   ) card ON TRUE
                 WHERE attempt.id = :attemptId
                   AND attempt.project_id = :projectId
                   AND attempt.run_id = :runId
                   AND attempt.semantic_batch_id = :semanticBatchId
                   AND attempt.semantic_task_type
                       = 'CONFIGURABLE_EVALUATOR_EXECUTE'
                   AND attempt.evaluator_version_id = :evaluatorVersionId
                   AND ((NOT :cancelledDiagnostic AND attempt.status = 'RUNNING')
                       OR (:cancelledDiagnostic AND attempt.status <> 'QUEUED' AND run.evaluator_test_run_id = run.id AND EXISTS (
                           SELECT 1 FROM push_evaluator_test_runs diagnostic
                           WHERE diagnostic.project_id = run.project_id AND diagnostic.id = run.id
                               AND diagnostic.status IN ('CANCEL_REQUESTED','CANCELLED'))))
                   AND (binding ->> 'evaluatorVersionId')::UUID
                       = :evaluatorVersionId
                   AND binding ->> 'evaluatorCode' = :evaluatorCode
                   AND (binding ->> 'evaluatorVersion')::INTEGER
                       = :evaluatorVersionNumber
                """)
            .bind("evaluatorVersionId", evaluatorVersionId)
            .bind("cancelledDiagnostic", cancelledDiagnostic)
            .bind("evaluatorVersionNumber", evaluatorVersionNumber)
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("pricingCurrency", pricingCurrency)
            .bind("attemptId", command.attemptId())
            .bind("projectId", command.projectId())
            .bind("runId", command.runId())
            .bind("semanticBatchId", command.semanticBatchId())
            .map((row, ignored) -> new Resolution(
                row.get("provider", String.class),
                row.get("model", String.class),
                Boolean.TRUE.equals(row.get(
                    "token_usage_confirmed",
                    Boolean.class
                )),
                row.get("input_tokens", Integer.class),
                row.get("output_tokens", Integer.class),
                row.get("rate_card_version_id", UUID.class),
                row.get("rate_card_currency", String.class),
                required(row, "started_at", OffsetDateTime.class)
            ))
            .one();
    }

    private Mono<Boolean> insert(Attribution value) {
        DatabaseClient.GenericExecuteSpec sql = database.sql("""
                INSERT INTO push_evaluator_quality_attempt_attributions (
                    project_id, run_id, attempt_id,
                    evaluator_version_id, attribution_status,
                    provider, model, currency,
                    rate_card_version_id, created_at
                ) VALUES (
                    :projectId, :runId, :attemptId,
                    :evaluatorVersionId, :attributionStatus,
                    :provider, :model, :currency,
                    :rateCardVersionId, :createdAt
                )
                ON CONFLICT (
                    project_id, run_id, attempt_id, evaluator_version_id
                ) DO NOTHING
                """)
            .bind("projectId", value.projectId())
            .bind("runId", value.runId())
            .bind("attemptId", value.attemptId())
            .bind("evaluatorVersionId", value.evaluatorVersionId())
            .bind("attributionStatus", value.attributionStatus())
            .bind("provider", value.provider())
            .bind("model", value.model())
            .bind("currency", value.currency())
            .bind("createdAt", value.createdAt());
        sql = value.rateCardVersionId() == null
            ? sql.bindNull("rateCardVersionId", UUID.class)
            : sql.bind("rateCardVersionId", value.rateCardVersionId());
        return sql.fetch().rowsUpdated().map(inserted -> inserted > 0);
    }

    private Mono<Attribution> load(
        Command command,
        UUID evaluatorVersionId
    ) {
        return database.sql("""
                SELECT project_id, run_id, attempt_id,
                       evaluator_version_id, attribution_status,
                       provider, model, btrim(currency) AS currency,
                       rate_card_version_id, created_at
                  FROM push_evaluator_quality_attempt_attributions
                 WHERE project_id = :projectId
                   AND run_id = :runId
                   AND attempt_id = :attemptId
                   AND evaluator_version_id = :evaluatorVersionId
                """)
            .bind("projectId", command.projectId())
            .bind("runId", command.runId())
            .bind("attemptId", command.attemptId())
            .bind("evaluatorVersionId", evaluatorVersionId)
            .map((row, ignored) -> new Attribution(
                required(row, "project_id", UUID.class),
                required(row, "run_id", UUID.class),
                required(row, "attempt_id", UUID.class),
                required(row, "evaluator_version_id", UUID.class),
                required(row, "attribution_status", String.class),
                required(row, "provider", String.class),
                required(row, "model", String.class),
                required(row, "currency", String.class),
                row.get("rate_card_version_id", UUID.class),
                required(row, "created_at", OffsetDateTime.class)
            ))
            .one();
    }

    private static String requireCurrency(String value) {
        Objects.requireNonNull(value, "pricingCurrency");
        String normalized = value.trim();
        if (!normalized.matches("[A-Z]{3}")) {
            throw new IllegalArgumentException(
                "pricingCurrency must be an uppercase ISO-4217 code"
            );
        }
        return normalized;
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        T value = row.get(column, type);
        if (value == null) {
            throw new IllegalStateException(
                "required evaluator attribution column is missing"
            );
        }
        return value;
    }

    private record Resolution(
        String provider,
        String model,
        boolean tokenUsageConfirmed,
        Integer inputTokens,
        Integer outputTokens,
        UUID rateCardVersionId,
        String rateCardCurrency,
        OffsetDateTime startedAt
    ) {

        private Resolution {
            if (tokenUsageConfirmed
                != (inputTokens != null && outputTokens != null)
                || inputTokens != null
                && (inputTokens < 0 || outputTokens < 0)) {
                throw new IllegalStateException(
                    "durable evaluator token usage is inconsistent"
                );
            }
        }
    }

    private record Attribution(
        UUID projectId,
        UUID runId,
        UUID attemptId,
        UUID evaluatorVersionId,
        String attributionStatus,
        String provider,
        String model,
        String currency,
        UUID rateCardVersionId,
        OffsetDateTime createdAt
    ) {

        private static Attribution from(
            Command command,
            UUID evaluatorVersionId,
            Resolution resolution,
            String pricingCurrency
        ) {
            boolean confirmed = resolution.tokenUsageConfirmed();
            boolean priced = confirmed
                && resolution.rateCardVersionId() != null;
            String status = !confirmed
                ? "UNAVAILABLE"
                : priced ? "EXACT" : "NOT_CONFIGURED";
            return new Attribution(
                command.projectId(),
                command.runId(),
                command.attemptId(),
                evaluatorVersionId,
                status,
                resolution.provider(),
                resolution.model(),
                priced ? resolution.rateCardCurrency() : pricingCurrency,
                priced ? resolution.rateCardVersionId() : null,
                resolution.startedAt()
            );
        }
    }
}
