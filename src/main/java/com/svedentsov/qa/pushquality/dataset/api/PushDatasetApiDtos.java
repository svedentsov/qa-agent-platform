package com.svedentsov.qa.pushquality.dataset.api;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Transport-only, versioned dataset API projections.
 *
 * <p>Command and readiness responses deliberately exclude input, oracle,
 * review narrative, LLM traces and other payload-bearing evidence. Item reads
 * receive data only after the application read boundary has applied the
 * project and oracle permissions.</p>
 */
public final class PushDatasetApiDtos {

    public static final String CONTRACT_VERSION = "push-dataset-api-v2";

    private PushDatasetApiDtos() {
    }

    public record Capability(
        String code,
        boolean allowed,
        List<String> requiredPermissions,
        String reasonCode
    ) {
        public Capability {
            code = PushDatasetApiDtos.code(code, "code");
            requiredPermissions = List.copyOf(Objects.requireNonNull(
                requiredPermissions,
                "requiredPermissions"
            ));
            reasonCode = PushDatasetApiDtos.code(reasonCode, "reasonCode");
        }
    }

    public record Capabilities(
        UUID projectId,
        String contractVersion,
        boolean readOnly,
        List<Capability> operations
    ) {
        public Capabilities {
            Objects.requireNonNull(projectId, "projectId");
            contractVersion = code(contractVersion, "contractVersion");
            operations = List.copyOf(Objects.requireNonNull(
                operations,
                "operations"
            ));
        }
    }

    public record DatasetLinks(
        String self,
        String items,
        String revisions,
        String itemFacets,
        String readiness,
        String publish,
        String imports,
        String exports
    ) {
        public DatasetLinks {
            self = path(self, "self");
            items = path(items, "items");
            revisions = path(revisions, "revisions");
            itemFacets = path(itemFacets, "itemFacets");
            readiness = path(readiness, "readiness");
            publish = path(publish, "publish");
            imports = path(imports, "imports");
            exports = path(exports, "exports");
        }
    }

    public record CatalogEntry(
        UUID datasetId,
        long revision,
        String name,
        String purpose,
        String status,
        long itemCount,
        Instant updatedAt,
        DatasetLinks links
    ) {
        public CatalogEntry {
            Objects.requireNonNull(datasetId, "datasetId");
            if (revision < 1 || itemCount < 0) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_API_CATALOG_ENTRY_INVALID"
                );
            }
            name = text(name, "name");
            purpose = code(purpose, "purpose");
            status = code(status, "status");
            Objects.requireNonNull(updatedAt, "updatedAt");
            Objects.requireNonNull(links, "links");
        }
    }

    public record Catalog(
        UUID projectId,
        List<CatalogEntry> datasets,
        Capabilities capabilities
    ) {
        public Catalog {
            Objects.requireNonNull(projectId, "projectId");
            datasets = List.copyOf(Objects.requireNonNull(datasets, "datasets"));
            Objects.requireNonNull(capabilities, "capabilities");
        }
    }

    public record SchemaReference(String id, int version, String fingerprint) {
        public SchemaReference {
            id = text(id, "id");
            if (version < 1 || fingerprint == null
                || !fingerprint.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_API_SCHEMA_REFERENCE_INVALID"
                );
            }
        }
    }

    public record Subject(
        String subjectType,
        int adapterVersion,
        SchemaReference inputSchema,
        SchemaReference expectedOutputSchema,
        SchemaReference oracleSchema,
        SchemaReference metricSet
    ) {
        public Subject {
            subjectType = code(subjectType, "subjectType");
            if (adapterVersion < 1) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_API_SUBJECT_INVALID"
                );
            }
            Objects.requireNonNull(inputSchema, "inputSchema");
            Objects.requireNonNull(expectedOutputSchema, "expectedOutputSchema");
            Objects.requireNonNull(oracleSchema, "oracleSchema");
            Objects.requireNonNull(metricSet, "metricSet");
        }
    }

    public record Detail(
        UUID projectId,
        UUID datasetId,
        long revision,
        String datasetKey,
        String name,
        String description,
        String purpose,
        String targetEvaluatorCode,
        UUID anchorEvaluatorVersionId,
        String status,
        String lifecycle,
        boolean historical,
        Subject subject,
        DatasetLinks links,
        Capabilities capabilities
    ) {
        public Detail {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(datasetId, "datasetId");
            if (revision < 1) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_API_DETAIL_REVISION_INVALID"
                );
            }
            datasetKey = text(datasetKey, "datasetKey");
            name = text(name, "name");
            description = Objects.requireNonNull(description, "description");
            purpose = code(purpose, "purpose");
            status = code(status, "status");
            lifecycle = code(lifecycle, "lifecycle");
            Objects.requireNonNull(subject, "subject");
            Objects.requireNonNull(links, "links");
            Objects.requireNonNull(capabilities, "capabilities");
        }
    }

    public record DatasetCommand(
        UUID datasetId,
        long revision,
        String lifecycle
    ) {
        public DatasetCommand {
            Objects.requireNonNull(datasetId, "datasetId");
            if (revision < 1) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_API_COMMAND_REVISION_INVALID"
                );
            }
            lifecycle = code(lifecycle, "lifecycle");
        }
    }

    /**
     * Safe metadata for a staged import.  It deliberately contains no CSV
     * values, item input, oracle, raw row payload or diagnostic text.
     */
    public record ImportLinks(String self, String report, String commit) {
        public ImportLinks {
            self = path(self, "self");
            report = path(report, "report");
            commit = path(commit, "commit");
        }
    }

    public record ImportJob(
        UUID importJobId,
        UUID datasetId,
        long baseRevision,
        Long committedRevision,
        String status,
        long sourceSizeBytes,
        String sourceSha256,
        long stagedRowCount,
        long validRowCount,
        long invalidRowCount,
        String failureCode,
        String failureReportSha256,
        Instant createdAt,
        Instant completedAt,
        ImportLinks links
    ) {
        public ImportJob {
            Objects.requireNonNull(importJobId, "importJobId");
            Objects.requireNonNull(datasetId, "datasetId");
            if (baseRevision < 1
                || (committedRevision != null
                    && committedRevision <= baseRevision)
                || sourceSizeBytes < 1
                || stagedRowCount < 0 || validRowCount < 0
                || invalidRowCount < 0
                || validRowCount + invalidRowCount > stagedRowCount
                || sourceSha256 == null
                || !sourceSha256.matches("[0-9a-f]{64}")
                || failureReportSha256 != null
                    && !failureReportSha256.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_API_IMPORT_JOB_INVALID"
                );
            }
            status = code(status, "status");
            failureCode = failureCode == null
                ? null
                : code(failureCode, "failureCode");
            Objects.requireNonNull(createdAt, "createdAt");
            Objects.requireNonNull(links, "links");
        }
    }

    public record ImportFailure(
        int sourceRowNumber,
        String failureCode,
        String failurePath
    ) {
        public ImportFailure {
            if (sourceRowNumber < 1 || sourceRowNumber > 100_000) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_API_IMPORT_FAILURE_ROW_INVALID"
                );
            }
            failureCode = code(failureCode, "failureCode");
            failurePath = PushDatasetApiDtos.failurePath(failurePath);
        }
    }

    public record ImportReport(
        UUID importJobId,
        String reportSha256,
        List<ImportFailure> failures,
        Integer nextAfterRowNumber
    ) {
        public ImportReport {
            Objects.requireNonNull(importJobId, "importJobId");
            if (reportSha256 == null
                || !reportSha256.matches("[0-9a-f]{64}")
                || nextAfterRowNumber != null
                    && (nextAfterRowNumber < 1
                        || nextAfterRowNumber > 100_000)) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_API_IMPORT_REPORT_INVALID"
                );
            }
            failures = List.copyOf(Objects.requireNonNull(failures, "failures"));
            if (failures.size() > 100) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_API_IMPORT_REPORT_TOO_LARGE"
                );
            }
        }
    }

    public record ExportLinks(String self, String download) {
        public ExportLinks {
            self = path(self, "self");
            download = path(download, "download");
        }
    }

    /**
     * Payload-free export status.  The query specification and the export
     * artifact remain server-side; callers get only immutable coordinates,
     * hashes and a protected download link.
     */
    public record ExportJob(
        UUID exportJobId,
        UUID datasetId,
        long resolvedRevision,
        String format,
        String oracleProfile,
        String queryFingerprint,
        String status,
        Integer exportedRowCount,
        String artifactSha256,
        Long artifactSizeBytes,
        String manifestSha256,
        String failureCode,
        Instant createdAt,
        Instant completedAt,
        Instant expiresAt,
        ExportLinks links
    ) {
        public ExportJob {
            Objects.requireNonNull(exportJobId, "exportJobId");
            Objects.requireNonNull(datasetId, "datasetId");
            if (resolvedRevision < 1
                || queryFingerprint == null
                    || !queryFingerprint.matches("[0-9a-f]{64}")
                || exportedRowCount != null && exportedRowCount < 0
                || artifactSizeBytes != null && artifactSizeBytes < 1) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_API_EXPORT_JOB_INVALID"
                );
            }
            format = code(format, "format");
            oracleProfile = code(oracleProfile, "oracleProfile");
            status = code(status, "status");
            if (artifactSha256 != null
                && !artifactSha256.matches("[0-9a-f]{64}")
                || manifestSha256 != null
                    && !manifestSha256.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_API_EXPORT_JOB_INVALID"
                );
            }
            failureCode = failureCode == null
                ? null
                : code(failureCode, "failureCode");
            Objects.requireNonNull(createdAt, "createdAt");
            Objects.requireNonNull(expiresAt, "expiresAt");
            if (!expiresAt.isAfter(createdAt)) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_API_EXPORT_JOB_INVALID"
                );
            }
            Objects.requireNonNull(links, "links");
        }
    }

    public record ItemCommand(
        UUID datasetId,
        UUID itemId,
        long revision,
        String lifecycle
    ) {
        public ItemCommand {
            Objects.requireNonNull(datasetId, "datasetId");
            Objects.requireNonNull(itemId, "itemId");
            if (revision < 1) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_API_ITEM_COMMAND_REVISION_INVALID"
                );
            }
            lifecycle = code(lifecycle, "lifecycle");
        }
    }

    public record ItemReviewCommand(
        UUID datasetId,
        UUID itemId,
        long revision,
        String labelStatus,
        String reviewState,
        String adjudicationState
    ) {
        public ItemReviewCommand {
            Objects.requireNonNull(datasetId, "datasetId");
            Objects.requireNonNull(itemId, "itemId");
            if (revision < 1) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_API_REVIEW_REVISION_INVALID"
                );
            }
            labelStatus = code(labelStatus, "labelStatus");
            reviewState = code(reviewState, "reviewState");
            adjudicationState = code(adjudicationState, "adjudicationState");
        }
    }

    public record Revision(
        UUID descriptorVersionId,
        long revision,
        long validFromRevision,
        Long validToRevision,
        String status,
        String changeType,
        Instant createdAt
    ) {
        public Revision {
            Objects.requireNonNull(descriptorVersionId, "descriptorVersionId");
            if (revision < 1 || validFromRevision < 1
                || validToRevision != null
                    && validToRevision <= validFromRevision) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_API_REVISION_INVALID"
                );
            }
            status = code(status, "status");
            changeType = code(changeType, "changeType");
            Objects.requireNonNull(createdAt, "createdAt");
        }
    }

    public record RevisionHistory(
        UUID datasetId,
        long currentRevision,
        List<Revision> revisions
    ) {
        public RevisionHistory {
            Objects.requireNonNull(datasetId, "datasetId");
            if (currentRevision < 1) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_API_HISTORY_REVISION_INVALID"
                );
            }
            revisions = List.copyOf(Objects.requireNonNull(revisions, "revisions"));
        }
    }

    public record Item(
        UUID itemId,
        UUID itemVersionId,
        long revision,
        String itemKey,
        JsonNode input,
        JsonNode expectedResult,
        boolean expectedResultVisible,
        List<String> slices,
        String labelStatus,
        String reviewState,
        String adjudicationState,
        String lifecycle,
        String sourceType,
        Instant updatedAt
    ) {
        public Item {
            Objects.requireNonNull(itemId, "itemId");
            Objects.requireNonNull(itemVersionId, "itemVersionId");
            if (revision < 1) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_API_ITEM_REVISION_INVALID"
                );
            }
            itemKey = text(itemKey, "itemKey");
            input = Objects.requireNonNull(input, "input").deepCopy();
            expectedResult = expectedResult == null ? null : expectedResult.deepCopy();
            if (expectedResultVisible != (expectedResult != null)) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_API_EXPECTED_RESULT_VISIBILITY_INVALID"
                );
            }
            slices = List.copyOf(Objects.requireNonNull(slices, "slices"));
            labelStatus = code(labelStatus, "labelStatus");
            reviewState = code(reviewState, "reviewState");
            adjudicationState = code(adjudicationState, "adjudicationState");
            lifecycle = code(lifecycle, "lifecycle");
            sourceType = code(sourceType, "sourceType");
            Objects.requireNonNull(updatedAt, "updatedAt");
        }
    }

    public record ItemPage(
        long revision,
        String queryFingerprint,
        List<Item> items,
        long totalCount,
        boolean hasMore,
        String nextCursor,
        Long offset
    ) {
        public ItemPage {
            if (revision < 1 || totalCount < 0
                || queryFingerprint == null
                || !queryFingerprint.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_API_ITEM_PAGE_INVALID"
                );
            }
            items = List.copyOf(Objects.requireNonNull(items, "items"));
        }
    }

    public record ItemDiff(
        Item from,
        Item to,
        Set<String> changedFields
    ) {
        public ItemDiff {
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
            changedFields = Set.copyOf(Objects.requireNonNull(
                changedFields,
                "changedFields"
            ));
        }
    }

    public record FacetCount(String key, long count) {
        public FacetCount {
            key = text(key, "key");
            if (count < 0) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_API_FACET_COUNT_INVALID"
                );
            }
        }
    }

    public record FacetValues(String facet, List<FacetCount> values) {
        public FacetValues {
            facet = code(facet, "facet");
            values = List.copyOf(Objects.requireNonNull(values, "values"));
        }
    }

    public record Facets(
        long revision,
        String queryFingerprint,
        List<FacetValues> values
    ) {
        public Facets {
            if (revision < 1 || queryFingerprint == null
                || !queryFingerprint.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_API_FACETS_INVALID"
                );
            }
            values = List.copyOf(Objects.requireNonNull(values, "values"));
        }
    }

    public record Neighbors(
        long revision,
        String queryFingerprint,
        UUID previousItemId,
        UUID nextItemId
    ) {
        public Neighbors {
            if (revision < 1 || queryFingerprint == null
                || !queryFingerprint.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_API_NEIGHBORS_INVALID"
                );
            }
        }
    }

    public record ReadinessGap(
        UUID itemId,
        String reasonCode,
        String sliceId,
        int requiredCount,
        int actualCount
    ) {
        public ReadinessGap {
            reasonCode = code(reasonCode, "reasonCode");
            if (sliceId != null) {
                sliceId = code(sliceId, "sliceId");
            }
            if (requiredCount < 0 || actualCount < 0) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_API_READINESS_GAP_INVALID"
                );
            }
        }
    }

    public record ReadinessPreflight(
        UUID datasetId,
        long revision,
        boolean ready,
        int activeItemCount,
        int finalItemCount,
        String reviewPolicyVersion,
        String coveragePolicyVersion,
        List<ReadinessGap> gaps
    ) {
        public ReadinessPreflight {
            Objects.requireNonNull(datasetId, "datasetId");
            if (revision < 1 || activeItemCount < 0 || finalItemCount < 0
                || finalItemCount > activeItemCount) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_API_READINESS_INVALID"
                );
            }
            reviewPolicyVersion = code(reviewPolicyVersion, "reviewPolicyVersion");
            coveragePolicyVersion = code(
                coveragePolicyVersion,
                "coveragePolicyVersion"
            );
            gaps = List.copyOf(Objects.requireNonNull(gaps, "gaps"));
        }
    }

    public record ReadyPublication(
        UUID datasetId,
        UUID manifestId,
        long revision,
        String manifestSha256,
        int itemCount
    ) {
        public ReadyPublication {
            Objects.requireNonNull(datasetId, "datasetId");
            Objects.requireNonNull(manifestId, "manifestId");
            if (revision < 1 || itemCount < 0 || manifestSha256 == null
                || !manifestSha256.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_API_PUBLICATION_INVALID"
                );
            }
        }
    }

    private static String text(String value, String field) {
        String normalized = Objects.requireNonNull(value, field).trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_API_" + field.toUpperCase() + "_INVALID"
            );
        }
        return normalized;
    }

    private static String code(String value, String field) {
        String normalized = text(value, field);
        if (!normalized.matches("[A-Z][A-Z0-9_:-]*")
            && !CONTRACT_VERSION.equals(normalized)) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_API_" + field.toUpperCase() + "_INVALID"
            );
        }
        return normalized;
    }

    private static String path(String value, String field) {
        String normalized = text(value, field);
        if (!normalized.startsWith("/api/v1/")) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_API_" + field.toUpperCase() + "_INVALID"
            );
        }
        return normalized;
    }

    private static String failurePath(String value) {
        String normalized = text(value, "failurePath");
        if (!normalized.matches("[A-Za-z][A-Za-z0-9_.\\[\\]-]{0,239}")) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_API_FAILURE_PATH_INVALID"
            );
        }
        return normalized;
    }
}
