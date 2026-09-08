package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptExchangeBindingPort;
import com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptExchangeView.Cost;
import com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptExchangeView.CostStatus;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/** Source-independent provenance; no profile-only product view and no request/response/artifact reads. */
@Repository
public class PostgresPushEvaluatorAttemptExchangeBindingRepository implements PushEvaluatorAttemptExchangeBindingPort {
    private static final String SELECT = """
        WITH target AS MATERIALIZED (
            SELECT attempt.semantic_batch_id, attempt.semantic_execution_id, attempt.semantic_task_type,
                attempt.status, attempt.started_at, attempt.completed_at, manifest.subjects_json,
                batch.status AS batch_status, LEAST(batch.retention_deadline, run.source_expires_at) AS expires_at
            FROM public.push_evaluator_quality_attempt_members member
            JOIN public.push_evaluator_template_versions version ON version.id=member.evaluator_version_id
                AND version.evaluator_code=:evaluatorCode
            JOIN public.push_evaluation_runs run ON run.project_id=member.project_id AND run.id=member.run_id
                AND run.deleted_at IS NULL
            JOIN public.push_semantic_stage_attempts attempt ON attempt.project_id=member.project_id
                AND attempt.run_id=member.run_id AND attempt.id=member.attempt_id
                AND attempt.semantic_execution_id=attempt.id
            JOIN public.push_evaluator_quality_attempt_subjects manifest ON manifest.project_id=member.project_id
                AND manifest.run_id=member.run_id AND manifest.attempt_id=member.attempt_id
                AND manifest.semantic_batch_id=attempt.semantic_batch_id
            JOIN public.push_semantic_batches batch ON batch.project_id=member.project_id AND batch.run_id=member.run_id
                AND batch.id=attempt.semantic_batch_id AND batch.semantic_task_type=attempt.semantic_task_type
            CROSS JOIN LATERAL jsonb_array_elements(manifest.subjects_json) subject
            WHERE member.project_id=:projectId AND member.run_id=:runId AND member.attempt_id=:attemptId
                AND member.evaluator_version_id=:evaluatorVersionId
                AND subject->>'itemRef'=:memberId AND subject->>'evaluatorCode'=:evaluatorCode
                AND (subject->>'evaluatorVersionId')::uuid=:evaluatorVersionId
                AND (subject->>'rowEvaluationId')::uuid=:rowEvaluationId
                AND (subject->>'rowId')::uuid=:rowId AND (subject->>'rowNumber')::integer=:rowNumber
            FOR SHARE OF run, batch
        ), sources AS MATERIALIZED (
            SELECT source.id, source.source_state FROM public.push_evaluation_rows source
            JOIN target ON source.project_id=:projectId AND source.run_id=:runId
            WHERE source.id IN (SELECT (subject->>'rowId')::uuid FROM jsonb_array_elements(target.subjects_json) subject)
            FOR SHARE OF source
        )
        SELECT semantic_batch_id, semantic_execution_id, semantic_task_type, status,
            started_at, completed_at, expires_at, jsonb_array_length(subjects_json) AS subject_count,
            CASE
                WHEN EXISTS (SELECT 1 FROM jsonb_array_elements(subjects_json) subject
                    LEFT JOIN sources ON sources.id=(subject->>'rowId')::uuid
                    WHERE sources.id IS NULL OR sources.source_state='DELETED') THEN 'DELETED'
                WHEN batch_status='EXPIRED' OR expires_at<=clock_timestamp()
                    OR EXISTS (SELECT 1 FROM sources WHERE source_state='EXPIRED') THEN 'EXPIRED'
                WHEN batch_status NOT IN ('READY','CONSUMED')
                    OR EXISTS (SELECT 1 FROM sources WHERE source_state IS DISTINCT FROM 'AVAILABLE') THEN 'UNAVAILABLE'
                ELSE 'AVAILABLE'
            END AS visibility
        FROM target
        """;

    private final DatabaseClient database;

    public PostgresPushEvaluatorAttemptExchangeBindingRepository(DatabaseClient database) {
        this.database = Objects.requireNonNull(database);
    }

    @Override
    public Mono<Binding> find(Selection selection) {
        return database.sql(SELECT).bind("projectId", selection.projectId()).bind("evaluatorCode", selection.evaluatorCode())
            .bind("evaluatorVersionId", selection.evaluatorVersionId()).bind("runId", selection.runId())
            .bind("attemptId", selection.attemptId()).bind("memberId", selection.memberId())
            .bind("rowEvaluationId", selection.rowEvaluationId()).bind("rowId", selection.rowId()).bind("rowNumber", selection.rowNumber())
            .map((row, metadata) -> {
                var completed = row.get("completed_at", OffsetDateTime.class);
                return new Binding(selection, row.get("semantic_batch_id", UUID.class), row.get("semantic_execution_id", UUID.class),
                    row.get("semantic_task_type", String.class), row.get("status", String.class),
                    Objects.requireNonNull(row.get("started_at", OffsetDateTime.class)).toInstant(),
                    completed == null ? null : completed.toInstant(), Objects.requireNonNull(row.get("subject_count", Integer.class)),
                    Objects.requireNonNull(row.get("expires_at", OffsetDateTime.class)).toInstant(),
                    Visibility.valueOf(row.get("visibility", String.class)));
            }).one();
    }

    @Override
    public Mono<Cost> findCost(Selection selection) {
        // All members must agree on the original currency and rate-card pin. The
        // physical price is calculated from the exchange once, never SUM(shares).
        return database.sql("""
            WITH priced_members AS (
                SELECT member.evaluator_version_id, member.allocation_method, member.allocation_fraction,
                    attribution.attribution_status, btrim(attribution.currency) AS currency,
                    card.id AS rate_card_id,
                    CASE WHEN attribution.attribution_status IN ('EXACT','ALLOCATED')
                        AND exchange.token_usage_confirmed AND card.id IS NOT NULL
                        THEN (exchange.input_tokens * card.input_token_rate
                            + exchange.output_tokens * card.output_token_rate) / 1000000::numeric
                        ELSE NULL::numeric END AS physical_cost
                FROM public.push_evaluator_quality_attempt_members member
                JOIN public.push_semantic_stage_attempts attempt ON attempt.project_id=member.project_id
                    AND attempt.run_id=member.run_id AND attempt.id=member.attempt_id
                JOIN public.push_semantic_llm_exchanges exchange ON exchange.project_id=member.project_id
                    AND exchange.run_id=member.run_id AND exchange.attempt_id=member.attempt_id
                    AND exchange.semantic_batch_id=attempt.semantic_batch_id
                LEFT JOIN public.push_evaluator_quality_attempt_attributions attribution
                    ON attribution.project_id=member.project_id AND attribution.run_id=member.run_id
                    AND attribution.attempt_id=member.attempt_id AND attribution.evaluator_version_id=member.evaluator_version_id
                    AND attribution.provider=exchange.provider_name AND attribution.model=exchange.model_name
                LEFT JOIN public.push_evaluator_quality_rate_card_versions card ON card.id=attribution.rate_card_version_id
                    AND card.provider=attribution.provider AND card.model=attribution.model AND card.currency=attribution.currency
                    AND card.effective_from<=attempt.started_at
                    AND (card.effective_until IS NULL OR card.effective_until>attempt.started_at)
                WHERE member.project_id=:project AND member.run_id=:run AND member.attempt_id=:attempt
            ), totals AS (
                SELECT count(*)::integer AS evaluator_count, sum(allocation_fraction) AS fraction_total,
                    count(DISTINCT currency) AS currency_count, min(currency) AS currency,
                    count(DISTINCT rate_card_id) AS rate_card_count,
                    bool_and(physical_cost IS NOT NULL) AS fully_priced,
                    bool_and(COALESCE(attribution_status='NOT_CONFIGURED',false)) AS not_configured,
                    min(physical_cost) AS physical_cost
                FROM priced_members
            )
            SELECT totals.*, selected.allocation_method, selected.allocation_fraction
            FROM totals JOIN priced_members selected ON selected.evaluator_version_id=:version
            """).bind("project", selection.projectId()).bind("run", selection.runId())
            .bind("attempt", selection.attemptId()).bind("version", selection.evaluatorVersionId())
            .map((row, metadata) -> {
                boolean exact = Boolean.TRUE.equals(row.get("fully_priced", Boolean.class))
                    && Long.valueOf(1).equals(row.get("currency_count", Long.class))
                    && Long.valueOf(1).equals(row.get("rate_card_count", Long.class))
                    && BigDecimal.ONE.compareTo(Objects.requireNonNull(row.get("fraction_total", BigDecimal.class))) == 0;
                CostStatus status = exact ? CostStatus.EXACT
                    : Boolean.TRUE.equals(row.get("not_configured", Boolean.class)) ? CostStatus.NOT_CONFIGURED : CostStatus.UNAVAILABLE;
                BigDecimal amount = exact ? row.get("physical_cost", BigDecimal.class) : null;
                BigDecimal fraction = row.get("allocation_fraction", BigDecimal.class);
                String currency = Long.valueOf(1).equals(row.get("currency_count", Long.class)) ? row.get("currency", String.class) : null;
                return new Cost(status, currency, amount, amount == null ? null : amount.multiply(fraction),
                    row.get("allocation_method", String.class), fraction, row.get("evaluator_count", Integer.class));
            }).one().defaultIfEmpty(Cost.unavailable());
    }
}
