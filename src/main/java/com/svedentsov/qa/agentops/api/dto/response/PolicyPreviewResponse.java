package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Builder
public record PolicyPreviewResponse(
        UUID modelVersionId,
        UUID compareVersionId,
        int sampleSize,
        BigDecimal forecastScore,
        String forecastLabel,
        ScoreRangeDto scoreRange,
        ImpactDto impact,
        List<VerdictDistributionDto> verdictDistribution,
        List<HistogramBucketDto> histogram,
        List<String> warnings,
        OffsetDateTime generatedAt
) {

    @Builder
    public record ScoreRangeDto(
            BigDecimal min,
            BigDecimal max
    ) {
    }

    @Builder
    public record ImpactDto(
            BigDecimal scoreDelta,
            BigDecimal passThresholdDelta,
            BigDecimal passRateDelta
    ) {
    }

    @Builder
    public record VerdictDistributionDto(
            String verdict,
            long count,
            BigDecimal percent
    ) {
    }

    @Builder
    public record HistogramBucketDto(
            int bucketStart,
            int bucketEnd,
            long count
    ) {
    }
}
