package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushProjectSemanticBudgetPort;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** All monthly counters and money buckets are read from one MVCC statement. */
@Repository
public class PostgresPushProjectSemanticBudgetRepository implements PushProjectSemanticBudgetPort {
    private final DatabaseClient database;
    private final ObjectMapper mapper;
    private final TransactionalOperator transactions;
    public PostgresPushProjectSemanticBudgetRepository(DatabaseClient database,ObjectMapper mapper,ReactiveTransactionManager transactions) {
        this.database=Objects.requireNonNull(database); this.mapper=Objects.requireNonNull(mapper);
        this.transactions=TransactionalOperator.create(Objects.requireNonNull(transactions));
    }

    @Override public Mono<Snapshot> read(UUID projectId) {
        return Mono.defer(()->database.sql("""
            WITH observed AS MATERIALIZED(SELECT statement_timestamp() AS now),
            period AS MATERIALIZED(SELECT now,date_trunc('month',now AT TIME ZONE 'UTC') AT TIME ZONE 'UTC' AS start_at,
                (date_trunc('month',now AT TIME ZONE 'UTC')+interval '1 month') AT TIME ZONE 'UTC' AS end_at FROM observed),
            policy AS MATERIALIZED(SELECT * FROM push_project_semantic_budget_policies WHERE project_id=:project ORDER BY revision DESC LIMIT 1),
            physical AS MATERIALIZED(
                SELECT reservation.attempt_id,reservation.reserved_tokens,reservation.actual_input_tokens,reservation.actual_output_tokens,
                    reservation.telemetry_recorded_at,
                    run.evaluator_test_run_id IS NOT NULL AS diagnostic,
                    public.push_quality_execution_scope_v1(run.project_id,run.id) AS scope,
                    price.currency,price.cost
                FROM push_semantic_budget_reservations reservation
                JOIN push_evaluation_runs run ON run.project_id=reservation.project_id AND run.id=reservation.run_id
                JOIN push_semantic_stage_attempts attempt ON attempt.id=reservation.attempt_id AND attempt.project_id=reservation.project_id AND attempt.run_id=reservation.run_id
                CROSS JOIN period
                LEFT JOIN push_semantic_llm_exchanges exchange ON exchange.project_id=reservation.project_id AND exchange.run_id=reservation.run_id
                    AND exchange.attempt_id=reservation.attempt_id AND exchange.semantic_batch_id=reservation.semantic_batch_id
                LEFT JOIN LATERAL(
                    SELECT CASE WHEN COUNT(DISTINCT card.id)=1 THEN MAX(btrim(card.currency)) END AS currency,
                        CASE WHEN COUNT(DISTINCT card.id)=1 AND exchange.token_usage_confirmed
                             THEN (exchange.input_tokens::numeric*MAX(card.input_token_rate)+exchange.output_tokens::numeric*MAX(card.output_token_rate))/1000000::numeric END AS cost
                    FROM push_evaluator_quality_attempt_attributions attribution
                    JOIN push_evaluator_quality_rate_card_versions card ON card.id=attribution.rate_card_version_id
                        AND card.provider=exchange.provider_name AND card.model=exchange.model_name AND card.currency=attribution.currency
                        AND card.effective_from<=attempt.started_at AND (card.effective_until IS NULL OR card.effective_until>attempt.started_at)
                    WHERE attribution.project_id=reservation.project_id AND attribution.run_id=reservation.run_id
                        AND attribution.attempt_id=reservation.attempt_id AND attribution.attribution_status IN ('EXACT','ALLOCATED')
                ) price ON true
                WHERE reservation.project_id=:project AND reservation.reserved_at>=period.start_at AND reservation.reserved_at<period.end_at
            ),
            counters AS(SELECT COUNT(*) AS calls,COUNT(*) FILTER(WHERE telemetry_recorded_at IS NULL) AS pending,
                COALESCE(SUM(actual_input_tokens),0) AS input,COALESCE(SUM(actual_output_tokens),0) AS output,
                COALESCE(SUM(reserved_tokens) FILTER(WHERE telemetry_recorded_at IS NULL),0) AS held,
                COALESCE(SUM(COALESCE(actual_input_tokens::bigint+actual_output_tokens,reserved_tokens)),0) AS charged,
                COUNT(*) FILTER(WHERE diagnostic) AS test_calls,
                COUNT(*) FILTER(WHERE diagnostic AND telemetry_recorded_at IS NULL) AS test_pending,
                COALESCE(SUM(actual_input_tokens) FILTER(WHERE diagnostic),0) AS test_input,
                COALESCE(SUM(actual_output_tokens) FILTER(WHERE diagnostic),0) AS test_output,
                COALESCE(SUM(reserved_tokens) FILTER(WHERE diagnostic AND telemetry_recorded_at IS NULL),0) AS test_held,
                COALESCE(SUM(COALESCE(actual_input_tokens::bigint+actual_output_tokens,reserved_tokens)) FILTER(WHERE diagnostic),0) AS test_charged
                FROM physical),
            money AS(SELECT bucket.scope,physical.currency,COUNT(*) AS physical_attempts,COUNT(*) FILTER(WHERE cost IS NULL) AS unpriced,
                COALESCE(SUM(cost),0) AS known_cost,CASE WHEN COUNT(*) FILTER(WHERE cost IS NULL)=0 THEN SUM(cost) END AS confirmed_cost
                FROM physical CROSS JOIN LATERAL(VALUES(physical.scope),('TOTAL')) bucket(scope) GROUP BY bucket.scope,physical.currency)
            SELECT period.*,policy.revision,policy.monthly_call_limit,policy.monthly_token_limit,policy.diagnostic_call_limit,policy.diagnostic_token_limit,
                policy.created_at,counters.*,COALESCE((SELECT jsonb_agg(jsonb_build_object('scope',scope,'currency',currency,'physicalAttempts',physical_attempts,
                    'unpricedAttempts',unpriced,'knownCostSubtotal',known_cost,'confirmedCost',confirmed_cost) ORDER BY scope,currency NULLS LAST) FROM money),'[]'::jsonb) AS money
                FROM period CROSS JOIN counters LEFT JOIN policy ON true
            """).bind("project",Objects.requireNonNull(projectId)).map((row,metadata)->new Snapshot(Snapshot.VERSION,projectId,
                row.get("start_at",OffsetDateTime.class).toInstant(),row.get("end_at",OffsetDateTime.class).toInstant(),row.get("now",OffsetDateTime.class).toInstant(),
                policy(row),counters(row,""),counters(row,"test_"),spend(row.get("money",Json.class)))).one());
    }

    @Override public Mono<Snapshot> readForAdmission(UUID projectId) {
        Objects.requireNonNull(projectId);
        return Mono.defer(() -> database.sql(
                "SELECT pg_advisory_xact_lock(hashtextextended('push-project-semantic-budget:' || CAST(:project AS text),785))"
            ).bind("project", projectId).fetch().rowsUpdated()
            .then(read(projectId)))
            .as(transactions::transactional);
    }

    @Override public Mono<Snapshot> appendPolicy(UUID projectId,long expectedRevision,Limits limits,String actor) {
        return Mono.defer(()->{
            Objects.requireNonNull(projectId); Objects.requireNonNull(limits);
            if(expectedRevision<0 || actor==null || actor.isBlank() || actor.length()>255) throw new IllegalArgumentException("Invalid project budget update");
            return database.sql("SELECT pg_advisory_xact_lock(hashtextextended('push-project-semantic-budget:' || CAST(:project AS text),785))")
                .bind("project",projectId).fetch().rowsUpdated()
                .then(database.sql("SELECT COALESCE(MAX(revision),0) AS revision FROM push_project_semantic_budget_policies WHERE project_id=:project")
                    .bind("project",projectId).map((row,metadata)->row.get("revision",Long.class)).one())
                .flatMap(revision->{
                    if(revision!=expectedRevision) return Mono.error(new PushQualityFailure(PushQualityFailure.FailureKind.PRECONDITION_FAILED,"PROJECT_BUDGET_REVISION_CONFLICT"));
                    return database.sql("""
                        INSERT INTO push_project_semantic_budget_policies(project_id,revision,monthly_call_limit,monthly_token_limit,
                            diagnostic_call_limit,diagnostic_token_limit,created_by) VALUES(:project,:revision,:calls,:tokens,:testCalls,:testTokens,:actor)
                        """).bind("project",projectId).bind("revision",Math.addExact(expectedRevision,1)).bind("calls",limits.monthlyCallLimit())
                        .bind("tokens",limits.monthlyTokenLimit()).bind("testCalls",limits.diagnosticCallLimit()).bind("testTokens",limits.diagnosticTokenLimit())
                        .bind("actor",actor).fetch().rowsUpdated().then(read(projectId));
                });
        }).as(transactions::transactional);
    }

    private static Policy policy(Row row) {
        Long revision=row.get("revision",Long.class);
        return revision==null?null:new Policy(revision,new Limits(number(row,"monthly_call_limit"),number(row,"monthly_token_limit"),
            number(row,"diagnostic_call_limit"),number(row,"diagnostic_token_limit")),row.get("created_at",OffsetDateTime.class).toInstant());
    }
    private static Counters counters(Row row,String prefix) { return new Counters(number(row,prefix+"calls"),number(row,prefix+"pending"),
        number(row,prefix+"input"),number(row,prefix+"output"),number(row,prefix+"held"),number(row,prefix+"charged")); }
    private static long number(Row row,String name) { return new java.math.BigDecimal(Objects.requireNonNull(row.get(name)).toString()).longValueExact(); }
    private List<Spend> spend(Json json) {
        try { return mapper.readValue(json.asString(),new TypeReference<List<Spend>>() { }); }
        catch(Exception error) { throw new IllegalStateException("Invalid project spend projection"); }
    }
}
