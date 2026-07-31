package com.svedentsov.qa.pushquality.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Project-scoped read model for the immutable AgentOps projection of one
 * canonical Push Quality run.
 */
public final class PushAgentOpsScorecardContracts {

    private PushAgentOpsScorecardContracts() {
    }

    public record Scorecard(
            UUID modelVersionId,
            UUID projectId,
            UUID runId,
            BigDecimal totalScore,
            String verdict,
            List<Metric> metrics,
            List<HardGate> hardGates,
            BatchAggregates batchAggregates,
            Lineage lineage,
            RelatedAlert relatedAlert,
            Instant calculatedAt
    ) {

        public Scorecard {
            Objects.requireNonNull(modelVersionId, "modelVersionId");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(totalScore, "totalScore");
            verdict = required(verdict, "verdict");
            metrics = List.copyOf(metrics);
            hardGates = List.copyOf(hardGates);
            Objects.requireNonNull(batchAggregates, "batchAggregates");
            Objects.requireNonNull(lineage, "lineage");
            Objects.requireNonNull(calculatedAt, "calculatedAt");
            if (metrics.isEmpty()) {
                throw new IllegalArgumentException(
                        "scorecard metrics are required"
                );
            }
        }
    }

    /**
     * Canonical batch aggregates copied from the completed Push Quality
     * decision and its immutable findings. Rates keep their numerator and
     * denominator so AgentOps never has to infer or average them.
     */
    public record BatchAggregates(
            int totalRows,
            int partialFailureCount,
            List<AggregateRate> rowVerdictRates,
            List<AggregateRate> issueRates
    ) {

        public BatchAggregates {
            if (totalRows < 1
                    || partialFailureCount < 0
                    || partialFailureCount > totalRows) {
                throw new IllegalArgumentException(
                        "batch aggregate counters are invalid"
                );
            }
            rowVerdictRates = List.copyOf(rowVerdictRates);
            issueRates = List.copyOf(issueRates);
            if (rowVerdictRates.isEmpty()
                    || rowVerdictRates.stream()
                    .anyMatch(rate -> rate.denominator() != totalRows)
                    || rowVerdictRates.stream()
                    .mapToLong(AggregateRate::count)
                    .sum() != totalRows) {
                throw new IllegalArgumentException(
                        "row verdict aggregates are invalid"
                );
            }
        }
    }

    public record AggregateRate(
            String code,
            long count,
            long denominator,
            String denominatorCode,
            BigDecimal rate
    ) {

        public AggregateRate {
            code = required(code, "code");
            denominatorCode = required(
                    denominatorCode,
                    "denominatorCode"
            );
            Objects.requireNonNull(rate, "rate");
            if (count < 0
                    || denominator < 1
                    || count > denominator
                    || rate.signum() < 0
                    || rate.compareTo(BigDecimal.ONE) > 0) {
                throw new IllegalArgumentException(
                        "aggregate rate is invalid"
                );
            }
        }
    }

    /**
     * Privacy-minimal immutable lineage required to reproduce the exact
     * Push Quality decision from AgentOps.
     */
    public record Lineage(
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

        public Lineage {
            if (profileVersion < 1 || decisionVersion < 1) {
                throw new IllegalArgumentException(
                        "lineage versions must be positive"
                );
            }
            ruleVersion = required(ruleVersion, "ruleVersion");
            promptVersion = optional(promptVersion, "promptVersion");
            rubricVersion = optional(rubricVersion, "rubricVersion");
            modelCapabilityProfileVersion = optional(
                    modelCapabilityProfileVersion,
                    "modelCapabilityProfileVersion"
            );
            modelFingerprint = optionalDigest(
                    modelFingerprint,
                    "modelFingerprint"
            );
            calibrationProfileVersion = optional(
                    calibrationProfileVersion,
                    "calibrationProfileVersion"
            );
            calibrationStatus = required(
                    calibrationStatus,
                    "calibrationStatus"
            );
            recommendationPolicyVersion = required(
                    recommendationPolicyVersion,
                    "recommendationPolicyVersion"
            );
            sourceSha256 = digest(sourceSha256, "sourceSha256");
            configFingerprint = digest(
                    configFingerprint,
                    "configFingerprint"
            );
            Objects.requireNonNull(rootRunId, "rootRunId");
        }
    }

    public record RelatedAlert(
            UUID alertId,
            String severity,
            String status,
            String detailsUrl
    ) {

        public RelatedAlert {
            Objects.requireNonNull(alertId, "alertId");
            severity = required(severity, "severity");
            status = required(status, "status");
            detailsUrl = required(detailsUrl, "detailsUrl");
        }
    }

    public record Metric(
            UUID metricId,
            String metricCode,
            String metricName,
            String groupCode,
            String groupName,
            BigDecimal rawValue,
            BigDecimal normalizedScore,
            BigDecimal weightPercent,
            BigDecimal contribution,
            String status,
            boolean hardGate
    ) {

        public Metric {
            metricCode = required(metricCode, "metricCode");
            metricName = required(metricName, "metricName");
            groupCode = required(groupCode, "groupCode");
            groupName = required(groupName, "groupName");
            Objects.requireNonNull(normalizedScore, "normalizedScore");
            Objects.requireNonNull(weightPercent, "weightPercent");
            Objects.requireNonNull(contribution, "contribution");
            status = required(status, "status");
        }
    }

    public record HardGate(
            String metricCode,
            String metricName,
            String groupCode,
            String groupName,
            boolean passed,
            String action,
            String reason
    ) {

        public HardGate {
            metricCode = required(metricCode, "metricCode");
            metricName = required(metricName, "metricName");
            groupCode = required(groupCode, "groupCode");
            groupName = required(groupName, "groupName");
            action = required(action, "action");
            reason = required(reason, "reason");
        }
    }

    private static String required(String value, String field) {
        if (value == null
                || value.isBlank()
                || value.trim().length() > 500) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return value.trim();
    }

    private static String optional(String value, String field) {
        return value == null ? null : required(value, field);
    }

    private static String digest(String value, String field) {
        String digest = required(value, field);
        if (!digest.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return digest;
    }

    private static String optionalDigest(String value, String field) {
        return value == null ? null : digest(value, field);
    }
}
