package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ColumnMapping;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotSelection;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public final class PushExportContracts {

    public static final String MANIFEST_SCHEMA_VERSION = "push-export-manifest-v1";
    public static final String ANNOTATED_CSV_SCHEMA_VERSION =
            "push-annotated-csv-v1";
    public static final String CORRECTED_CSV_SCHEMA_VERSION =
            "push-corrected-csv-v1";
    public static final String STRUCTURED_JSON_SCHEMA_VERSION =
            "push-structured-remediation-json-v1";
    public static final String SUMMARY_TEXT_SCHEMA_VERSION =
            "push-human-summary-v1";
    public static final String FORMULA_ESCAPE_VERSION =
            "push-spreadsheet-escape-v1";
    public static final String NO_FORMULA_ESCAPE_VERSION =
            "not-applicable-v1";

    private PushExportContracts() {
    }

    public enum ExportType {
        ANNOTATED_CSV,
        CORRECTED_CSV,
        STRUCTURED_JSON,
        SUMMARY_TEXT
    }

    public enum ExportStatus {
        QUEUED,
        RUNNING,
        COMPLETED,
        FAILED,
        CANCELLED,
        EXPIRED
    }

    public record ExportSelection(UUID rowId, UUID rowEvaluationId) {

        public ExportSelection {
            Objects.requireNonNull(rowId, "rowId");
            Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
        }
    }

    public record ExportRunContext(
            UUID projectId,
            UUID runId,
            String sourceSha256,
            String sourceState,
            ColumnMapping columnMapping,
            long decisionVersion,
            int totalRows,
            int profileVersion,
            String configFingerprint
    ) {

        public ExportRunContext {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            requireHash(sourceSha256, "sourceSha256");
            sourceState = required(sourceState, "sourceState", 24).toUpperCase();
            if (!List.of("AVAILABLE", "EXPIRED", "DELETED").contains(sourceState)) {
                throw new IllegalArgumentException("invalid source state");
            }
            Objects.requireNonNull(columnMapping, "columnMapping");
            if (!columnMapping.complete()
                    || decisionVersion < 1
                    || totalRows < 1
                    || profileVersion < 1) {
                throw new IllegalArgumentException("invalid completed export context");
            }
            requireHash(configFingerprint, "configFingerprint");
        }

        public boolean sourceAvailable() {
            return "AVAILABLE".equals(sourceState);
        }
    }

    public record ExportRow(
            UUID rowId,
            UUID originRowId,
            UUID rowEvaluationId,
            int rowNumber,
            String userIdHmac,
            String contentHash,
            String systemVerdict,
            String effectiveVerdict,
            BigDecimal qualityScore,
            String maximumSeverity,
            List<String> issueCodes,
            String evidenceJson,
            List<String> recommendationCodes,
            String recommendationSummary,
            String remediationsJson,
            List<String> claimTypes,
            UUID clusterId,
            boolean requiresHumanReview,
            int profileVersion,
            String ruleVersion,
            String modelCapabilityProfileVersion,
            String modelFingerprint,
            String recommendationPolicyVersion,
            String evaluatorResultsJson
    ) {

        public ExportRow {
            Objects.requireNonNull(rowId, "rowId");
            Objects.requireNonNull(originRowId, "originRowId");
            Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
            if (rowNumber < 1 || profileVersion < 1) {
                throw new IllegalArgumentException("invalid export row identity");
            }
            requireHash(userIdHmac, "userIdHmac");
            requireHash(contentHash, "contentHash");
            systemVerdict = verdict(systemVerdict, "systemVerdict");
            effectiveVerdict = verdict(effectiveVerdict, "effectiveVerdict");
            score(qualityScore);
            maximumSeverity = optionalCode(maximumSeverity, 16);
            issueCodes = sortedCodes(issueCodes);
            evidenceJson = evidenceJson == null || evidenceJson.isBlank()
                    ? "[]"
                    : evidenceJson;
            recommendationCodes = remediationCodes(recommendationCodes);
            recommendationSummary = optionalText(recommendationSummary, 500);
            remediationsJson = remediationsJson == null
                    || remediationsJson.isBlank()
                    ? "[]"
                    : remediationsJson;
            claimTypes = sortedCodes(claimTypes);
            ruleVersion = required(ruleVersion, "ruleVersion", 80);
            modelCapabilityProfileVersion = optionalText(
                    modelCapabilityProfileVersion,
                    80
            );
            if (modelFingerprint != null) {
                requireHash(modelFingerprint, "modelFingerprint");
            }
            recommendationPolicyVersion = required(
                    recommendationPolicyVersion,
                    "recommendationPolicyVersion",
                    80
            );
            evaluatorResultsJson = optionalText(
                    evaluatorResultsJson,
                    1_000_000
            );
            evaluatorResultsJson =
                    PushEvaluatorResultExportProjection.safeJson(
                            evaluatorResultsJson
                    );
        }

        /** Legacy constructor keeps v1/v2 exports byte-for-byte unchanged. */
        public ExportRow(
                UUID rowId,
                UUID originRowId,
                UUID rowEvaluationId,
                int rowNumber,
                String userIdHmac,
                String contentHash,
                String systemVerdict,
                String effectiveVerdict,
                BigDecimal qualityScore,
                String maximumSeverity,
                List<String> issueCodes,
                String evidenceJson,
                List<String> recommendationCodes,
                String recommendationSummary,
                String remediationsJson,
                List<String> claimTypes,
                UUID clusterId,
                boolean requiresHumanReview,
                int profileVersion,
                String ruleVersion,
                String modelCapabilityProfileVersion,
                String modelFingerprint,
                String recommendationPolicyVersion
        ) {
            this(
                    rowId,
                    originRowId,
                    rowEvaluationId,
                    rowNumber,
                    userIdHmac,
                    contentHash,
                    systemVerdict,
                    effectiveVerdict,
                    qualityScore,
                    maximumSeverity,
                    issueCodes,
                    evidenceJson,
                    recommendationCodes,
                    recommendationSummary,
                    remediationsJson,
                    claimTypes,
                    clusterId,
                    requiresHumanReview,
                    profileVersion,
                    ruleVersion,
                    modelCapabilityProfileVersion,
                    modelFingerprint,
                    recommendationPolicyVersion,
                    null
            );
        }
    }

    public record CorrectedSelection(
            UUID rowId,
            UUID originRowId,
            UUID rowEvaluationId,
            UUID contentRevisionId,
            UUID artifactId,
            int rowNumber,
            String contentHash,
            String systemVerdict,
            BigDecimal qualityScore,
            String maximumSeverity,
            List<String> issueCodes,
            List<String> recommendationCodes,
            int profileVersion,
            String ruleVersion,
            String modelCapabilityProfileVersion,
            String modelFingerprint,
            String recommendationPolicyVersion
    ) {

        public CorrectedSelection {
            Objects.requireNonNull(rowId, "rowId");
            Objects.requireNonNull(originRowId, "originRowId");
            Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
            Objects.requireNonNull(contentRevisionId, "contentRevisionId");
            Objects.requireNonNull(artifactId, "artifactId");
            if (rowNumber < 1 || profileVersion < 1) {
                throw new IllegalArgumentException("invalid corrected selection identity");
            }
            requireHash(contentHash, "contentHash");
            systemVerdict = verdict(systemVerdict, "systemVerdict");
            score(qualityScore);
            maximumSeverity = optionalCode(maximumSeverity, 16);
            issueCodes = sortedCodes(issueCodes);
            recommendationCodes = remediationCodes(recommendationCodes);
            ruleVersion = required(ruleVersion, "ruleVersion", 80);
            modelCapabilityProfileVersion = optionalText(
                    modelCapabilityProfileVersion,
                    80
            );
            if (modelFingerprint != null) {
                requireHash(modelFingerprint, "modelFingerprint");
            }
            recommendationPolicyVersion = required(
                    recommendationPolicyVersion,
                    "recommendationPolicyVersion",
                    80
            );
        }
    }

    public record ExportSnapshot(
            ExportRunContext context,
            List<CorrectedSelection> correctedSelections,
            String selectionFingerprint,
            SnapshotSelection rowSelection
    ) {

        public ExportSnapshot {
            Objects.requireNonNull(context, "context");
            correctedSelections = List.copyOf(
                    correctedSelections == null ? List.of() : correctedSelections
            );
            requireHash(selectionFingerprint, "selectionFingerprint");
            if (rowSelection != null
                    && (!context.projectId().equals(
                    rowSelection.projectId()
            )
                    || !context.runId().equals(rowSelection.runId())
                    || !context.configFingerprint().equals(
                    rowSelection.configFingerprint()
            ))) {
                throw new IllegalArgumentException(
                        "export row selection does not belong to the run"
                );
            }
            if (rowSelection != null
                    && rowSelection.filteredPopulation() > Integer.MAX_VALUE) {
                throw new IllegalArgumentException(
                        "filtered export population is too large"
                );
            }
        }

        public ExportSnapshot(
                ExportRunContext context,
                List<CorrectedSelection> correctedSelections,
                String selectionFingerprint
        ) {
            this(
                    context,
                    correctedSelections,
                    selectionFingerprint,
                    null
            );
        }

        public int selectedRowCount() {
            return rowSelection == null
                    ? context.totalRows()
                    : Math.toIntExact(rowSelection.filteredPopulation());
        }
    }

    public record ExportJob(
            UUID id,
            UUID projectId,
            UUID runId,
            String requestedBy,
            ExportType type,
            ExportStatus status,
            String selectionFingerprint,
            String reportFingerprint,
            String artifactLocator,
            String artifactSha256,
            long artifactBytes,
            int rowCount,
            String downloadTokenHash,
            String idempotencyKeyHash,
            String failureCode,
            Map<String, Object> manifestMetadata,
            int attemptCount,
            String leaseOwner,
            UUID leaseToken,
            Instant leaseExpiresAt,
            Instant createdAt,
            Instant completedAt,
            Instant expiresAt
    ) {

        public ExportJob {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            requestedBy = required(requestedBy, "requestedBy", 255);
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(status, "status");
            requireHash(selectionFingerprint, "selectionFingerprint");
            optionalHash(reportFingerprint, "reportFingerprint");
            optionalHash(artifactSha256, "artifactSha256");
            optionalHash(downloadTokenHash, "downloadTokenHash");
            requireHash(idempotencyKeyHash, "idempotencyKeyHash");
            if (artifactBytes < 0 || rowCount < 0 || attemptCount < 0) {
                throw new IllegalArgumentException("invalid export counters");
            }
            manifestMetadata = Map.copyOf(
                    manifestMetadata == null ? Map.of() : manifestMetadata
            );
            Objects.requireNonNull(createdAt, "createdAt");
        }
    }

    public record ClaimedExport(
            ExportJob job,
            String leaseOwner,
            UUID leaseToken,
            UUID abandonedArtifactId
    ) {

        public ClaimedExport {
            Objects.requireNonNull(job, "job");
            leaseOwner = required(leaseOwner, "leaseOwner", 160);
            Objects.requireNonNull(leaseToken, "leaseToken");
            if (job.status() != ExportStatus.RUNNING
                    || !leaseOwner.equals(job.leaseOwner())
                    || !leaseToken.equals(job.leaseToken())) {
                throw new IllegalArgumentException("invalid claimed export fencing");
            }
        }
    }

    private static String verdict(String value, String name) {
        String normalized = required(value, name, 16).toUpperCase();
        if (!List.of("PASS", "WARN", "REVIEW", "BLOCK").contains(normalized)) {
            throw new IllegalArgumentException("invalid " + name);
        }
        return normalized;
    }

    private static void score(BigDecimal value) {
        if (value == null
                || value.compareTo(BigDecimal.ZERO) < 0
                || value.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new IllegalArgumentException("qualityScore must be between 0 and 100");
        }
    }

    private static List<String> sortedCodes(List<String> values) {
        return (values == null ? List.<String>of() : values).stream()
                .map(value -> required(value, "code", 100).toUpperCase())
                .distinct()
                .sorted()
                .toList();
    }

    private static List<String> remediationCodes(List<String> values) {
        List<String> result = sortedCodes(values);
        for (String value : result) {
            try {
                PushRemediationContracts.RemediationAction.valueOf(value);
            } catch (IllegalArgumentException exception) {
                throw new IllegalArgumentException(
                        "recommendationCodes contains an unapproved action",
                        exception
                );
            }
        }
        return result;
    }

    private static String optionalCode(String value, int maximumLength) {
        String normalized = optionalText(value, maximumLength);
        return normalized == null ? null : normalized.toUpperCase();
    }

    private static String optionalText(String value, int maximumLength) {
        return value == null || value.isBlank()
                ? null
                : required(value, "value", maximumLength);
    }

    private static String required(String value, String name, int maximumLength) {
        if (value == null || value.isBlank() || value.trim().length() > maximumLength) {
            throw new IllegalArgumentException(name + " is required and bounded");
        }
        return value.trim();
    }

    private static void optionalHash(String value, String name) {
        if (value != null) {
            requireHash(value, name);
        }
    }

    private static void requireHash(String value, String name) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(name + " must be lowercase SHA-256");
        }
    }
}
