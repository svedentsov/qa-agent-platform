package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record SignalContractResponse(
        List<SignalContractSummaryDto> items,
        List<SourceFacetDto> sources,
        CountsDto counts,
        FacetsDto facets,
        PageMetaDto pageMeta
) {

    @Builder
    public record SignalContractDetailResponse(
            SignalContractSummaryDto contract,
            List<SignalContractFieldDto> fields,
            Map<String, Object> jsonSchema,
            SignalContractValidationRunDto latestValidation,
            List<SignalContractConsumerDto> consumers,
            SignalContractImpactDto impact,
            List<SignalContractVersionDto> versions,
            SignalContractCompareResponse compare
    ) {
    }

    @Builder
    public record SignalContractSummaryDto(
            UUID id,
            String code,
            String displayName,
            String description,
            String status,
            String domain,
            UUID currentVersionId,
            String version,
            String lifecycleStatus,
            int fieldCount,
            int requiredFieldCount,
            int compatibleMetricCount,
            int breakingChangeCount,
            String compatibilityStatus,
            String validationStatus,
            SourceDto source,
            String owner,
            String changedBy,
            OffsetDateTime updatedAt
    ) {
    }

    @Builder
    public record SignalContractVersionDto(
            UUID id,
            String version,
            int versionOrder,
            String lifecycleStatus,
            String compatibilityStatus,
            String validationStatus,
            int fieldCount,
            int requiredCount,
            int breakingChangeCount,
            UUID previousVersionId,
            Map<String, Object> changeSummary,
            OffsetDateTime publishedAt,
            OffsetDateTime updatedAt
    ) {
    }

    @Builder
    public record SignalContractFieldDto(
            UUID id,
            UUID versionId,
            String fieldPath,
            String fieldName,
            String parentPath,
            String jsonType,
            String format,
            boolean required,
            boolean nullable,
            List<String> enumValues,
            String description,
            UUID sourceSignalId,
            String sourceSignalCode,
            int sortOrder
    ) {
    }

    @Builder
    public record SignalContractConsumerDto(
            UUID id,
            String consumerType,
            UUID consumerId,
            String consumerCode,
            String consumerName,
            String relationRole,
            String impactLevel,
            boolean requiresUpdate,
            Map<String, Object> details
    ) {
    }

    @Builder
    public record SignalContractValidationRunDto(
            UUID id,
            String runScope,
            String status,
            int errorCount,
            int warningCount,
            int sampleSize,
            OffsetDateTime completedAt,
            Map<String, Object> context,
            List<SignalContractValidationResultDto> results
    ) {
    }

    @Builder
    public record SignalContractValidationResultDto(
            UUID id,
            String severity,
            String fieldPath,
            String message,
            Object expectedValue,
            Object actualValue,
            String sampleRef
    ) {
    }

    @Builder
    public record SignalContractCompareResponse(
            SignalContractVersionDto fromVersion,
            SignalContractVersionDto toVersion,
            SignalContractDiffSummaryDto summary,
            List<SignalContractFieldChangeDto> changes,
            SignalContractImpactDto impact
    ) {
    }

    @Builder
    public record SignalContractDiffSummaryDto(
            int added,
            int changed,
            int removed,
            int compatible,
            int warnings,
            int breaking
    ) {
    }

    @Builder
    public record SignalContractFieldChangeDto(
            String fieldPath,
            String changeType,
            String fromType,
            String toType,
            Boolean fromRequired,
            Boolean toRequired,
            String compatibility,
            boolean breaking,
            String description
    ) {
    }

    @Builder
    public record SignalContractImpactDto(
            int totalConsumers,
            ImpactBucketDto metrics,
            ImpactBucketDto profiles,
            ImpactBucketDto checks,
            List<SignalContractConsumerDto> impactedConsumers
    ) {
    }

    @Builder
    public record ImpactBucketDto(
            int total,
            int requireUpdate,
            int compatible
    ) {
    }

    @Builder
    public record SourceDto(
            UUID id,
            String code,
            String name,
            String sourceType,
            String owner,
            String schemaVersion
    ) {
    }

    @Builder
    public record SourceFacetDto(
            UUID id,
            String code,
            String name,
            String sourceType,
            long contractCount
    ) {
    }

    @Builder
    public record CountsDto(
            long all,
            long current,
            long deprecated,
            long withWarnings,
            long withErrors
    ) {
    }

    @Builder
    public record FacetsDto(
            List<FacetCountDto> statuses,
            List<FacetCountDto> sources,
            List<FacetCountDto> domains,
            List<FacetCountDto> owners,
            List<FacetCountDto> validationStatuses
    ) {
    }

    @Builder
    public record FacetCountDto(
            String value,
            long count
    ) {
    }

    @Builder
    public record PageMetaDto(
            int offset,
            int limit,
            int returned,
            int total,
            boolean hasMore
    ) {
    }
}
