package com.svedentsov.qa.pushquality.api;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.svedentsov.qa.pushquality.domain.PushAgentOpsScorecardContracts
        .AggregateRate;
import com.svedentsov.qa.pushquality.domain.PushAgentOpsScorecardContracts
        .HardGate;
import com.svedentsov.qa.pushquality.domain.PushAgentOpsScorecardContracts
        .Metric;
import com.svedentsov.qa.pushquality.domain.PushAgentOpsScorecardContracts
        .Scorecard;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

public record PushAgentOpsScorecardResponse(
        HeaderMeta headerMeta,
        ScoreSummary scoreSummary,
        BatchAggregatesResponse batchAggregates,
        LineageResponse lineage,
        RelatedAlertResponse relatedAlert,
        Object compareSummary,
        List<MetricScore> metrics,
        List<HardGateResult> hardGateResults,
        List<TopContributor> topContributors,
        List<Object> recommendations
) {

    public static PushAgentOpsScorecardResponse from(Scorecard scorecard) {
        List<MetricScore> metrics = scorecard.metrics().stream()
                .map(MetricScore::from)
                .toList();
        List<TopContributor> contributors = scorecard.metrics().stream()
                .sorted(Comparator.comparing(
                        Metric::contribution
                ).reversed())
                .limit(3)
                .map(metric -> new TopContributor(
                        metric.metricCode(),
                        metric.metricName(),
                        metric.contribution()
                ))
                .toList();
        return new PushAgentOpsScorecardResponse(
                new HeaderMeta(
                        scorecard.calculatedAt(),
                        scorecard.modelVersionId(),
                        "push-quality-scorecard"
                ),
                new ScoreSummary(
                        scorecard.totalScore(),
                        scorecard.verdict(),
                        true,
                        null,
                        null
                ),
                BatchAggregatesResponse.from(scorecard),
                LineageResponse.from(scorecard),
                RelatedAlertResponse.from(scorecard),
                null,
                metrics,
                scorecard.hardGates().stream()
                        .map(HardGateResult::from)
                        .toList(),
                contributors,
                List.of()
        );
    }

    public record BatchAggregatesResponse(
            int totalRows,
            int partialFailureCount,
            List<AggregateRateResponse> rowVerdictRates,
            List<AggregateRateResponse> issueRates
    ) {

        private static BatchAggregatesResponse from(
                Scorecard scorecard
        ) {
            var aggregates = scorecard.batchAggregates();
            return new BatchAggregatesResponse(
                    aggregates.totalRows(),
                    aggregates.partialFailureCount(),
                    aggregates.rowVerdictRates().stream()
                            .map(AggregateRateResponse::from)
                            .toList(),
                    aggregates.issueRates().stream()
                            .map(AggregateRateResponse::from)
                            .toList()
            );
        }
    }

    public record AggregateRateResponse(
            String code,
            long count,
            long denominator,
            String denominatorCode,
            BigDecimal rate
    ) {

        private static AggregateRateResponse from(
                AggregateRate rate
        ) {
            return new AggregateRateResponse(
                    rate.code(),
                    rate.count(),
                    rate.denominator(),
                    rate.denominatorCode(),
                    rate.rate()
            );
        }
    }

    public record LineageResponse(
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
            UUID rootRunId,
            UUID parentRunId
    ) {

        private static LineageResponse from(Scorecard scorecard) {
            var lineage = scorecard.lineage();
            return new LineageResponse(
                    lineage.profileVersion(),
                    lineage.ruleVersion(),
                    lineage.promptVersion(),
                    lineage.rubricVersion(),
                    lineage.modelCapabilityProfileVersion(),
                    lineage.modelFingerprint(),
                    lineage.calibrationProfileVersion(),
                    lineage.calibrationStatus(),
                    lineage.recommendationPolicyVersion(),
                    lineage.sourceSha256(),
                    lineage.configFingerprint(),
                    lineage.decisionVersion(),
                    lineage.rootRunId(),
                    lineage.parentRunId()
            );
        }
    }

    public record RelatedAlertResponse(
            UUID alertId,
            String severity,
            String status,
            String detailsUrl
    ) {

        private static RelatedAlertResponse from(Scorecard scorecard) {
            var alert = scorecard.relatedAlert();
            return alert == null
                    ? null
                    : new RelatedAlertResponse(
                            alert.alertId(),
                            alert.severity(),
                            alert.status(),
                            alert.detailsUrl()
                    );
        }
    }

    public record HeaderMeta(
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            Instant generatedAt,
            UUID modelVersionId,
            String dataFreshness
    ) {
    }

    public record ScoreSummary(
            BigDecimal totalScore,
            String verdict,
            boolean persistedScorecard,
            BigDecimal compareScore,
            BigDecimal scoreDelta
    ) {
    }

    public record MetricScore(
            UUID metricId,
            String metricCode,
            String metricName,
            String groupCode,
            String groupName,
            BigDecimal rawValue,
            BigDecimal normalizedScore,
            BigDecimal weightPercent,
            BigDecimal effectiveWeightPercent,
            BigDecimal contribution,
            BigDecimal compareNormalizedScore,
            BigDecimal compareContribution,
            BigDecimal scoreDelta,
            String compareStatus,
            String status,
            String impactMode,
            List<String> scenarioTypes,
            boolean normalizationApplied,
            boolean hardGate,
            String reason
    ) {

        private static MetricScore from(Metric metric) {
            return new MetricScore(
                    metric.metricId(),
                    metric.metricCode(),
                    metric.metricName(),
                    metric.groupCode(),
                    metric.groupName(),
                    metric.rawValue(),
                    metric.normalizedScore(),
                    metric.weightPercent(),
                    metric.weightPercent(),
                    metric.contribution(),
                    null,
                    null,
                    null,
                    null,
                    metric.status(),
                    "canonical",
                    List.of("push-quality"),
                    false,
                    metric.hardGate(),
                    null
            );
        }
    }

    public record HardGateResult(
            UUID metricId,
            String metricCode,
            String metricName,
            UUID groupId,
            String groupCode,
            String groupName,
            String scope,
            BigDecimal rawValue,
            BigDecimal failThreshold,
            boolean passed,
            String gateMode,
            String hardGateAction,
            String operator,
            String thresholdLabel,
            BigDecimal actualValue,
            String status,
            String statusLabel,
            String reason
    ) {

        private static HardGateResult from(HardGate gate) {
            return new HardGateResult(
                    null,
                    gate.metricCode(),
                    gate.metricName(),
                    null,
                    gate.groupCode(),
                    gate.groupName(),
                    "batch",
                    null,
                    null,
                    gate.passed(),
                    "blocking",
                    gate.action(),
                    null,
                    null,
                    null,
                    gate.passed() ? "PASS" : "FAIL",
                    gate.passed() ? "Passed" : "Failed",
                    gate.reason()
            );
        }
    }

    public record TopContributor(
            String metricCode,
            String metricName,
            BigDecimal contribution
    ) {
    }
}
