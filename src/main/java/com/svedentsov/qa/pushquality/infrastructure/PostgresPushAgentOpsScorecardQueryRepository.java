package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushAgentOpsScorecardAdapter;
import com.svedentsov.qa.pushquality.application
        .PushAgentOpsScorecardQueryPort;
import com.svedentsov.qa.pushquality.domain.PushAgentOpsScorecardContracts
        .AggregateRate;
import com.svedentsov.qa.pushquality.domain.PushAgentOpsScorecardContracts
        .BatchAggregates;
import com.svedentsov.qa.pushquality.domain.PushAgentOpsScorecardContracts
        .HardGate;
import com.svedentsov.qa.pushquality.domain.PushAgentOpsScorecardContracts
        .Lineage;
import com.svedentsov.qa.pushquality.domain.PushAgentOpsScorecardContracts
        .Metric;
import com.svedentsov.qa.pushquality.domain.PushAgentOpsScorecardContracts
        .RelatedAlert;
import com.svedentsov.qa.pushquality.domain.PushAgentOpsScorecardContracts
        .Scorecard;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Repository
public class PostgresPushAgentOpsScorecardQueryRepository
        implements PushAgentOpsScorecardQueryPort {

    private static final String AGENT_NAME =
            "push-content-quality-gate";

    private final DatabaseClient database;

    public PostgresPushAgentOpsScorecardQueryRepository(
            DatabaseClient database
    ) {
        this.database = database;
    }

    @Override
    public Mono<Scorecard> find(UUID projectId, UUID runId) {
        return database.sql("""
                        SELECT scorecard.id,
                               scorecard.model_version_id,
                               scorecard.project_id,
                               scorecard.run_id,
                               scorecard.total_score,
                               scorecard.verdict,
                               scorecard.calculated_at,
                               run.source_sha256,
                               run.profile_version,
                               run.config_fingerprint,
                               run.decision_version,
                               run.total_rows,
                               run.partial_failure_count,
                               COALESCE((
                                   completed.metadata_json
                                       ->> 'blockedRows'
                               )::integer, 0) AS blocked_rows,
                               COALESCE((
                                   completed.metadata_json
                                       ->> 'reviewRows'
                               )::integer, 0) AS review_rows,
                               COALESCE((
                                   completed.metadata_json
                                       ->> 'warningRows'
                               )::integer, 0) AS warning_rows,
                               COALESCE((
                                   completed.metadata_json
                                       ->> 'passedRows'
                               )::integer, 0) AS passed_rows,
                               COALESCE(run.root_run_id, run.id)
                                   AS root_run_id,
                               run.parent_run_id,
                               lineage.rule_version,
                               lineage.prompt_version,
                               lineage.rubric_version,
                               lineage.model_capability_profile_version,
                               lineage.model_fingerprint,
                               lineage.calibration_profile_version,
                               lineage.calibration_status,
                               lineage.recommendation_policy_version,
                               related_alert.id AS alert_id,
                               related_alert.severity AS alert_severity,
                               related_alert.status AS alert_status
                          FROM agentops_scorecards scorecard
                          JOIN push_quality_product_runs_v1 run
                            ON run.id = scorecard.run_id
                           AND run.project_id = scorecard.project_id
                          JOIN LATERAL (
                              SELECT event.metadata_json
                                FROM push_evaluation_state_events event
                               WHERE event.project_id = run.project_id
                                 AND event.run_id = run.id
                                 AND event.new_status = 'COMPLETED'
                               ORDER BY event.sequence_number DESC
                               LIMIT 1
                          ) completed ON TRUE
                          JOIN LATERAL (
                              SELECT evaluation.rule_version,
                                     evaluation.prompt_version,
                                     evaluation.rubric_version,
                                     evaluation
                                         .model_capability_profile_version,
                                     evaluation.model_fingerprint,
                                     evaluation.calibration_profile_version,
                                     evaluation.calibration_status,
                                     evaluation.recommendation_policy_version
                                FROM push_row_evaluations evaluation
                               WHERE evaluation.project_id = run.project_id
                                 AND evaluation.source_run_id = run.id
                                 AND evaluation
                                     .contributes_to_batch_verdict = TRUE
                               ORDER BY evaluation.revision_number,
                                        evaluation.id
                               LIMIT 1
                          ) lineage ON TRUE
                          LEFT JOIN LATERAL (
                              SELECT alert.id,
                                     alert.severity,
                                     alert.status
                                FROM agent_alerts alert
                               WHERE alert.project_id = scorecard.project_id
                                 AND alert.scorecard_id = scorecard.id
                               ORDER BY alert.triggered_at DESC, alert.id
                               LIMIT 1
                          ) related_alert ON TRUE
                         WHERE scorecard.project_id = :projectId
                           AND scorecard.run_id = :runId
                           AND scorecard.model_version_id =
                               :modelVersionId
                           AND scorecard.agent_name = :agentName
                        """)
                .bind("projectId", projectId)
                .bind("runId", runId)
                .bind(
                        "modelVersionId",
                        PushAgentOpsScorecardAdapter.MODEL_VERSION_ID
                )
                .bind("agentName", AGENT_NAME)
                .map((row, metadata) -> new ScorecardHead(
                        row.get("id", UUID.class),
                        row.get("model_version_id", UUID.class),
                        row.get("project_id", UUID.class),
                        row.get("run_id", UUID.class),
                        row.get("total_score", BigDecimal.class),
                        row.get("verdict", String.class),
                        row.get("calculated_at", OffsetDateTime.class),
                        number(row.get("profile_version")).intValue(),
                        row.get("rule_version", String.class),
                        row.get("prompt_version", String.class),
                        row.get("rubric_version", String.class),
                        row.get(
                                "model_capability_profile_version",
                                String.class
                        ),
                        row.get("model_fingerprint", String.class),
                        row.get(
                                "calibration_profile_version",
                                String.class
                        ),
                        row.get("calibration_status", String.class),
                        row.get(
                                "recommendation_policy_version",
                                String.class
                        ),
                        row.get("source_sha256", String.class),
                        row.get("config_fingerprint", String.class),
                        number(row.get("decision_version")).longValue(),
                        number(row.get("total_rows")).intValue(),
                        number(row.get(
                                "partial_failure_count"
                        )).intValue(),
                        number(row.get("blocked_rows")).intValue(),
                        number(row.get("review_rows")).intValue(),
                        number(row.get("warning_rows")).intValue(),
                        number(row.get("passed_rows")).intValue(),
                        row.get("root_run_id", UUID.class),
                        row.get("parent_run_id", UUID.class),
                        row.get("alert_id", UUID.class),
                        row.get("alert_severity", String.class),
                        row.get("alert_status", String.class)
                ))
                .one()
                .flatMap(head -> metrics(head.id())
                        .collectList()
                        .zipWith(issueRates(
                                head.projectId(),
                                head.runId()
                        ).collectList())
                        .map(values -> scorecard(
                                head,
                                values.getT1(),
                                values.getT2()
                        )));
    }

    private Flux<Metric> metrics(UUID scorecardId) {
        return database.sql("""
                        SELECT id, metric_code, metric_name,
                               group_code, group_name, raw_value,
                               normalized_score, weight_percent,
                               contribution, status, hard_gate
                          FROM agentops_metric_results
                         WHERE scorecard_id = :scorecardId
                         ORDER BY metric_code, id
                        """)
                .bind("scorecardId", scorecardId)
                .map((row, metadata) -> new Metric(
                        row.get("id", UUID.class),
                        row.get("metric_code", String.class),
                        row.get("metric_name", String.class),
                        row.get("group_code", String.class),
                        row.get("group_name", String.class),
                        row.get("raw_value", BigDecimal.class),
                        row.get("normalized_score", BigDecimal.class),
                        row.get("weight_percent", BigDecimal.class),
                        row.get("contribution", BigDecimal.class),
                        row.get("status", String.class),
                        Boolean.TRUE.equals(row.get(
                                "hard_gate",
                                Boolean.class
                        ))
                ))
                .all();
    }

    private Flux<AggregateRate> issueRates(
            UUID projectId,
            UUID runId
    ) {
        return database.sql("""
                        WITH issue_counts AS (
                            SELECT finding.rule_code,
                                   count(*)::bigint AS item_count
                              FROM push_evaluation_findings finding
                              JOIN push_row_evaluations evaluation
                                ON evaluation.id =
                                   finding.row_evaluation_id
                               AND evaluation.project_id =
                                   finding.project_id
                               AND evaluation.source_run_id =
                                   finding.run_id
                               AND evaluation
                                   .contributes_to_batch_verdict = TRUE
                             WHERE finding.project_id = :projectId
                               AND finding.run_id = :runId
                             GROUP BY finding.rule_code
                        )
                        SELECT rule_code,
                               item_count,
                               sum(item_count) OVER ()::bigint
                                   AS denominator
                          FROM issue_counts
                         ORDER BY item_count DESC, rule_code
                        """)
                .bind("projectId", projectId)
                .bind("runId", runId)
                .map((row, metadata) -> aggregateRate(
                        row.get("rule_code", String.class),
                        number(row.get("item_count")).longValue(),
                        number(row.get("denominator")).longValue(),
                        "FILTERED_FINDINGS"
                ))
                .all();
    }

    private static Scorecard scorecard(
            ScorecardHead head,
            List<Metric> metrics,
            List<AggregateRate> issueRates
    ) {
        List<HardGate> hardGates = "BLOCK".equals(head.verdict())
                ? List.of(new HardGate(
                        "push_batch_block",
                        "Push batch block policy",
                        "quality",
                        "Quality",
                        false,
                        "block",
                        "Canonical Push Quality verdict blocked the batch."
                ))
                : List.of();
        return new Scorecard(
                head.modelVersionId(),
                head.projectId(),
                head.runId(),
                head.totalScore(),
                head.verdict(),
                metrics,
                hardGates,
                new BatchAggregates(
                        head.totalRows(),
                        head.partialFailureCount(),
                        List.of(
                                aggregateRate(
                                        "BLOCK",
                                        head.blockedRows(),
                                        head.totalRows(),
                                        "FILTERED_ROWS"
                                ),
                                aggregateRate(
                                        "REVIEW",
                                        head.reviewRows(),
                                        head.totalRows(),
                                        "FILTERED_ROWS"
                                ),
                                aggregateRate(
                                        "WARN",
                                        head.warningRows(),
                                        head.totalRows(),
                                        "FILTERED_ROWS"
                                ),
                                aggregateRate(
                                        "PASS",
                                        head.passedRows(),
                                        head.totalRows(),
                                        "FILTERED_ROWS"
                                )
                        ),
                        issueRates
                ),
                new Lineage(
                        head.profileVersion(),
                        head.ruleVersion(),
                        head.promptVersion(),
                        head.rubricVersion(),
                        head.modelCapabilityProfileVersion(),
                        head.modelFingerprint(),
                        head.calibrationProfileVersion(),
                        head.calibrationStatus(),
                        head.recommendationPolicyVersion(),
                        head.sourceSha256(),
                        head.configFingerprint(),
                        head.decisionVersion(),
                        head.rootRunId(),
                        head.parentRunId()
                ),
                relatedAlert(head),
                head.calculatedAt().toInstant()
        );
    }

    private static AggregateRate aggregateRate(
            String code,
            long count,
            long denominator,
            String denominatorCode
    ) {
        return new AggregateRate(
                code,
                count,
                denominator,
                denominatorCode,
                BigDecimal.valueOf(count).divide(
                        BigDecimal.valueOf(denominator),
                        4,
                        RoundingMode.HALF_UP
                )
        );
    }

    private static RelatedAlert relatedAlert(ScorecardHead head) {
        if (head.alertId() == null) {
            return null;
        }
        return new RelatedAlert(
                head.alertId(),
                head.alertSeverity(),
                head.alertStatus(),
                "/agentops/evaluation-alerts?period=24h&projectId="
                        + head.projectId()
                        + "&pushRunId="
                        + head.runId()
                        + "&alertId="
                        + head.alertId()
        );
    }

    private static Number number(Object value) {
        if (value instanceof Number number) {
            return number;
        }
        throw new IllegalStateException("Required numeric value is absent");
    }

    private record ScorecardHead(
            UUID id,
            UUID modelVersionId,
            UUID projectId,
            UUID runId,
            BigDecimal totalScore,
            String verdict,
            OffsetDateTime calculatedAt,
            int profileVersion,
            String ruleVersion,
            String promptVersion,
            String rubricVersion,
            String modelCapabilityProfileVersion,
            String modelFingerprint,
            String calibrationProfileVersion,
            String calibrationStatus,
            String recommendationPolicyVersion,
            String sourceSha256,
            String configFingerprint,
            long decisionVersion,
            int totalRows,
            int partialFailureCount,
            int blockedRows,
            int reviewRows,
            int warningRows,
            int passedRows,
            UUID rootRunId,
            UUID parentRunId,
            UUID alertId,
            String alertSeverity,
            String alertStatus
    ) {
    }
}
