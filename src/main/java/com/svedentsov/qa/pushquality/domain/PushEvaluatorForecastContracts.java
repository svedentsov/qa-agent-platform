package com.svedentsov.qa.pushquality.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Aggregate-only forecast. Source text and raw project references never enter the response. */
public final class PushEvaluatorForecastContracts {
    public static final String VERSION = "push-evaluator-forecast-v1";
    public static final int MAX_SAMPLE = 200;
    private PushEvaluatorForecastContracts() { }

    public record Selection(UUID projectId, String evaluatorCode, UUID evaluatorVersionId, long evaluatorVersion,
                            UUID profileDraftId, UUID profileFamilyId, long draftRevision,
                            String configurationFingerprint, String promptDigest, String runtimePolicyVersion,
                            List<Reference> references) {
        public Selection { references = List.copyOf(references); }
    }
    public record Reference(String type, UUID versionId, List<UUID> entryIds) {
        public Reference { entryIds = List.copyOf(entryIds); }
    }
    public record Coverage(long totalRows, int scannedRows, int applicableRows, int ineligibleRows,
                           int unknownRows, long unscannedRows, boolean sampleLimited,
                           BigDecimal minimumPercent, BigDecimal maximumPercent, String state) { }
    public record ReasonCount(String code, int rows) { }
    public record Calls(String mechanism, long logicalInvocations, long physicalCallsUpperBound,
                        String basis, boolean includesRetries, boolean includesCacheReuse) { }
    public record Tokens(Long estimatedInputTokens, Long minimumOutputTokens, Long maximumOutputTokens,
                         int estimatedRows, int unavailableRows, String method) { }
    public record Cost(String state, String currency, BigDecimal estimatedMinimum, BigDecimal estimatedMaximum,
                       UUID rateCardVersionId, Instant rateEffectiveFrom, Instant rateEffectiveUntil,
                       String provider, String model, String basis) { }
    public record Forecast(String schemaVersion, Selection selection, Instant from, Instant to,
                           Instant observedAt, Instant expiresAt, String populationFingerprint,
                           Coverage coverage, Calls calls, Tokens tokens, Cost cost,
                           List<ReasonCount> reasons, List<String> assumptions,
                           boolean modelInvoked, boolean budgetReserved, boolean releaseEvidenceCreated) {
        public Forecast { reasons = List.copyOf(reasons); assumptions = List.copyOf(assumptions); }
    }
}
