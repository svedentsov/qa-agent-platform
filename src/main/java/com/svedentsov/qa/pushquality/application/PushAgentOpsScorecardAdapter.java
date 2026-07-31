package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
        .Verdict;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Lossless adapter from the canonical Push Quality decision to AgentOps.
 *
 * <p>This component deliberately has no {@code ScoringEngine} dependency.
 * AgentOps receives the score and verdict already calculated by
 * {@link PushEvaluationAggregator}; it is a governance projection, never a
 * competing decision authority.</p>
 */
@Component
public final class PushAgentOpsScorecardAdapter {

    public static final UUID MODEL_ID = UUID.fromString(
            "48900000-0000-0000-0000-000000000002"
    );
    public static final UUID MODEL_VERSION_ID = UUID.fromString(
            "48900000-0000-0000-0000-000000000003"
    );
    public static final String MODEL_CODE = "push-content-v1";
    public static final String METRIC_CODE =
            "push_content_canonical_score";

    public ScorecardProjection adapt(CanonicalRunDecision decision) {
        CanonicalRunDecision source = Objects.requireNonNull(
                decision,
                "decision"
        );
        MetricProjection metric = new MetricProjection(
                METRIC_CODE,
                source.totalScore(),
                source.totalScore(),
                source.totalScore(),
                metricStatus(source.verdict())
        );
        List<HardGateProjection> hardGates;
        if (source.verdict() == Verdict.BLOCK) {
            hardGates = List.of(new HardGateProjection(
                    "push_batch_block",
                    true,
                    "block",
                    source.hardGatePolicyVersion()
            ));
        } else {
            hardGates = List.of();
        }
        return new ScorecardProjection(
                MODEL_ID,
                MODEL_VERSION_ID,
                MODEL_CODE,
                source.projectId(),
                source.runId(),
                source.totalScore(),
                source.verdict().name(),
                Map.of("quality", source.totalScore()),
                List.of(metric),
                hardGates,
                new LineageProjection(
                        source.rootRunId(),
                        source.parentRunId(),
                        source.decisionVersion(),
                        source.thresholdVersion(),
                        source.hardGatePolicyVersion(),
                        source.totalRows(),
                        source.blockedRows(),
                        source.reviewRows(),
                        source.warningRows(),
                        source.passedRows(),
                        source.partialFailureCount()
                ),
                source.completedAt()
        );
    }

    private static String metricStatus(Verdict verdict) {
        return switch (verdict) {
            case PASS -> "PASS";
            case WARN, REVIEW -> "WARN";
            case BLOCK -> "FAIL";
        };
    }

    public record CanonicalRunDecision(
            UUID projectId,
            UUID runId,
            UUID rootRunId,
            UUID parentRunId,
            long decisionVersion,
            BigDecimal totalScore,
            Verdict verdict,
            int totalRows,
            int blockedRows,
            int reviewRows,
            int warningRows,
            int passedRows,
            int partialFailureCount,
            String thresholdVersion,
            String hardGatePolicyVersion,
            Instant completedAt
    ) {

        public CanonicalRunDecision {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            rootRunId = rootRunId == null ? runId : rootRunId;
            if (decisionVersion < 1) {
                throw new IllegalArgumentException(
                        "decisionVersion must be positive"
                );
            }
            totalScore = Objects.requireNonNull(
                    totalScore,
                    "totalScore"
            ).setScale(3, RoundingMode.UNNECESSARY);
            if (totalScore.signum() < 0
                    || totalScore.compareTo(BigDecimal.valueOf(100)) > 0) {
                throw new IllegalArgumentException(
                        "totalScore must be between 0 and 100"
                );
            }
            Objects.requireNonNull(verdict, "verdict");
            if (totalRows < 1
                    || blockedRows < 0
                    || reviewRows < 0
                    || warningRows < 0
                    || passedRows < 0
                    || partialFailureCount < 0
                    || blockedRows + reviewRows + warningRows + passedRows
                    != totalRows
                    || partialFailureCount > totalRows) {
                throw new IllegalArgumentException(
                        "canonical batch counters are invalid"
                );
            }
            thresholdVersion = required(
                    thresholdVersion,
                    "thresholdVersion"
            );
            hardGatePolicyVersion = required(
                    hardGatePolicyVersion,
                    "hardGatePolicyVersion"
            );
            Objects.requireNonNull(completedAt, "completedAt");
        }
    }

    public record ScorecardProjection(
            UUID modelId,
            UUID modelVersionId,
            String modelCode,
            UUID projectId,
            UUID runId,
            BigDecimal totalScore,
            String verdict,
            Map<String, BigDecimal> groupScores,
            List<MetricProjection> metricScores,
            List<HardGateProjection> hardGateResults,
            LineageProjection lineage,
            Instant calculatedAt
    ) {

        public ScorecardProjection {
            Objects.requireNonNull(modelId, "modelId");
            Objects.requireNonNull(modelVersionId, "modelVersionId");
            modelCode = required(modelCode, "modelCode");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(totalScore, "totalScore");
            verdict = required(verdict, "verdict");
            groupScores = Map.copyOf(groupScores);
            metricScores = List.copyOf(metricScores);
            hardGateResults = List.copyOf(hardGateResults);
            Objects.requireNonNull(lineage, "lineage");
            Objects.requireNonNull(calculatedAt, "calculatedAt");
        }
    }

    public record MetricProjection(
            String metricCode,
            BigDecimal rawValue,
            BigDecimal normalizedScore,
            BigDecimal contribution,
            String status
    ) {

        public MetricProjection {
            metricCode = required(metricCode, "metricCode");
            Objects.requireNonNull(rawValue, "rawValue");
            Objects.requireNonNull(normalizedScore, "normalizedScore");
            Objects.requireNonNull(contribution, "contribution");
            status = required(status, "status");
        }
    }

    public record HardGateProjection(
            String code,
            boolean triggered,
            String action,
            String policyVersion
    ) {

        public HardGateProjection {
            code = required(code, "code");
            action = required(action, "action");
            policyVersion = required(policyVersion, "policyVersion");
            if (!triggered) {
                throw new IllegalArgumentException(
                        "only triggered hard gates are projected"
                );
            }
        }
    }

    public record LineageProjection(
            UUID rootRunId,
            UUID parentRunId,
            long decisionVersion,
            String thresholdVersion,
            String hardGatePolicyVersion,
            int totalRows,
            int blockedRows,
            int reviewRows,
            int warningRows,
            int passedRows,
            int partialFailureCount
    ) {

        public LineageProjection {
            Objects.requireNonNull(rootRunId, "rootRunId");
            thresholdVersion = required(
                    thresholdVersion,
                    "thresholdVersion"
            );
            hardGatePolicyVersion = required(
                    hardGatePolicyVersion,
                    "hardGatePolicyVersion"
            );
        }
    }

    private static String required(String value, String name) {
        if (value == null
                || value.isBlank()
                || value.trim().length() > 120) {
            throw new IllegalArgumentException(
                    name + " is required and bounded"
            );
        }
        return value.trim();
    }
}
