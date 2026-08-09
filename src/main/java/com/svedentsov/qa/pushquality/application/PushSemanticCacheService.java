package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushSemanticCacheContracts
        .FingerprintComponent;
import com.svedentsov.qa.pushquality.domain.PushSemanticCacheContracts
        .FullEvaluationFingerprint;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimExtractOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .FindingVerifyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageRelationOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .PushSemanticTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationPlanOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneSafetyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorOutput;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Fail-closed semantic-cache admission and exact reuse policy.
 */
public final class PushSemanticCacheService {

    private final PushSemanticCachePort cache;
    private final Clock clock;

    public PushSemanticCacheService(
            PushSemanticCachePort cache,
            Clock clock
    ) {
        this.cache = Objects.requireNonNull(cache, "cache");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public CacheLookup lookup(
            SemanticCachePolicy policy,
            FullEvaluationFingerprint fingerprint
    ) {
        SemanticCachePolicy requiredPolicy = Objects.requireNonNull(
                policy,
                "policy"
        );
        FullEvaluationFingerprint requiredFingerprint =
                Objects.requireNonNull(fingerprint, "fingerprint");
        if (requiredPolicy == SemanticCachePolicy.BYPASS) {
            return CacheLookup.bypassed();
        }

        Optional<PushSemanticCacheEntry> candidate;
        try {
            candidate = cache.find(
                    requiredFingerprint.projectId(),
                    requiredFingerprint.digest()
            );
        } catch (RuntimeException cacheFailure) {
            return CacheLookup.miss();
        }
        if (candidate == null || candidate.isEmpty()) {
            return CacheLookup.miss();
        }

        PushSemanticCacheEntry entry = candidate.orElseThrow();
        if (!isReusable(
                requiredFingerprint,
                entry,
                clock.instant()
        )) {
            quarantine(requiredFingerprint, entry);
            return CacheLookup.miss();
        }
        return CacheLookup.reused(entry);
    }

    /**
     * Insert-only admission with the exact deadline already verified against
     * the private batch by the row-runtime validation boundary. BYPASS never
     * reads and can populate an absent key, but it cannot replace an immutable
     * entry.
     */
    public CacheAdmission admit(
            SemanticCachePolicy policy,
            FullEvaluationFingerprint fingerprint,
            PushSemanticTaskOutput output,
            PushSemanticValidationReceipt validationReceipt,
            Instant authoritativeRetentionDeadline
    ) {
        SemanticCachePolicy requiredPolicy = Objects.requireNonNull(
                policy,
                "policy"
        );
        FullEvaluationFingerprint requiredFingerprint =
                Objects.requireNonNull(fingerprint, "fingerprint");
        CacheStatus cacheStatus = requiredPolicy
                == SemanticCachePolicy.BYPASS
                ? CacheStatus.BYPASSED
                : CacheStatus.MISS;
        boolean admissible;
        try {
            admissible = isAdmissible(
                    requiredFingerprint,
                    output,
                    validationReceipt
            );
        } catch (RuntimeException invalidPayload) {
            admissible = false;
        }
        if (!admissible || authoritativeRetentionDeadline == null) {
            return CacheAdmission.rejectedUnsafe(cacheStatus);
        }
        return admitValidated(
                requiredFingerprint,
                output,
                validationReceipt,
                cacheStatus,
                authoritativeRetentionDeadline
        );
    }

    private CacheAdmission admitValidated(
            FullEvaluationFingerprint requiredFingerprint,
            PushSemanticTaskOutput output,
            PushSemanticValidationReceipt validationReceipt,
            CacheStatus cacheStatus,
            Instant retentionDeadline
    ) {
        Instant createdAt = clock.instant();
        PushSemanticCacheEntry entry;
        try {
            entry = new PushSemanticCacheEntry(
                    requiredFingerprint,
                    output,
                    validationReceipt,
                    createdAt,
                    retentionDeadline
            );
        } catch (RuntimeException invalidEntry) {
            return CacheAdmission.rejectedUnsafe(cacheStatus);
        }
        if (entry.isExpiredAt(createdAt)) {
            return CacheAdmission.rejectedUnsafe(cacheStatus);
        }

        PushSemanticCachePort.CacheWriteResult writeResult;
        try {
            writeResult = cache.putIfAbsent(entry);
        } catch (RuntimeException cacheFailure) {
            return CacheAdmission.storeUnavailable(
                    cacheStatus,
                    entry.outputFingerprint()
            );
        }
        if (writeResult == null) {
            return CacheAdmission.storeUnavailable(
                    cacheStatus,
                    entry.outputFingerprint()
            );
        }
        return switch (writeResult) {
            case STORED -> CacheAdmission.stored(
                    cacheStatus,
                    entry.outputFingerprint()
            );
            case EXISTING_SAME_OUTPUT -> CacheAdmission.alreadyPresent(
                    cacheStatus,
                    entry.outputFingerprint()
            );
            case CONFLICT -> CacheAdmission.conflict(
                    cacheStatus,
                    entry.outputFingerprint()
            );
        };
    }

    private boolean isReusable(
            FullEvaluationFingerprint requestedFingerprint,
            PushSemanticCacheEntry entry,
            Instant now
    ) {
        try {
            if (!requestedFingerprint.equals(entry.evaluationFingerprint())
                    || entry.isExpiredAt(now)
                    || !isAdmissible(
                    requestedFingerprint,
                    entry.output(),
                    entry.validationReceipt()
            )) {
                return false;
            }
            return entry.outputFingerprint().equals(
                    PushSemanticOutputFingerprint.digest(entry.output())
            );
        } catch (RuntimeException corruptPayload) {
            return false;
        }
    }

    static boolean isAdmissible(
            FullEvaluationFingerprint fingerprint,
            PushSemanticTaskOutput output,
            PushSemanticValidationReceipt receipt
    ) {
        if (output == null
                || receipt == null
                || output.taskType() != fingerprint.taskType()
                || !output.schemaVersion().equals(
                fingerprint.outputSchemaVersion()
        )
                || !receipt.evaluationFingerprint().equals(
                fingerprint.digest()
        )
                || !receipt.taskInputFingerprint().equals(
                fingerprint.components().get(
                        FingerprintComponent.TASK_INPUT_FINGERPRINT
                )
        )
                || !receipt.outputFingerprint().equals(
                PushSemanticOutputFingerprint.digest(output)
        )
                || !receipt.permitsCacheAdmission()) {
            return false;
        }

        OutputCoverage coverage = coverage(output);
        if (coverage.references().size() != 1
                || !coverage.references().equals(
                receipt.expectedReferences()
        )
                || coverage.hasAbstain()
                || (!coverage.contentHashes().isEmpty()
                && !coverage.contentHashes().equals(
                List.of(fingerprint.contentHash())
        ))) {
            return false;
        }
        return switch (receipt.outcome()) {
            case NO_FINDINGS -> coverage.allNoFindings();
            case COMPLETED -> coverage.hasCompleted();
            case ABSTAIN,
                 INVALID_OUTPUT,
                 RETRYABLE_FAILURE,
                 PARTIAL,
                 INCOMPLETE,
                 BUDGET_EXHAUSTED,
                 UNAVAILABLE,
                 REJECTED_BY_VALIDATOR,
                 FAILED -> false;
        };
    }

    private static OutputCoverage coverage(PushSemanticTaskOutput output) {
        return switch (output) {
            case ClaimExtractOutput value -> coverage(
                    value.results().stream()
                            .map(result -> new ReferenceStatus(
                                    result.itemRef(),
                                    result.contentHash(),
                                    result.status()
                            ))
                            .toList()
            );
            case LanguageRelationOutput value -> coverage(
                    value.results().stream()
                            .map(result -> new ReferenceStatus(
                                    result.itemRef(),
                                    result.contentHash(),
                                    result.status()
                            ))
                            .toList()
            );
            case ToneSafetyOutput value -> coverage(
                    value.results().stream()
                            .map(result -> new ReferenceStatus(
                                    result.itemRef(),
                                    result.contentHash(),
                                    result.status()
                            ))
                            .toList()
            );
            // Configurable evaluator outcomes do not share the legacy
            // ItemResultStatus reducer. Preserve exact coverage, but deny
            // cache admission until a versioned terminal policy exists.
            case ConfigurableEvaluatorOutput value -> new OutputCoverage(
                    value.results().stream()
                            .map(result -> result.itemRef())
                            .sorted()
                            .toList(),
                    value.results().stream()
                            .map(result -> result.contentHash())
                            .sorted()
                            .toList(),
                    true,
                    false,
                    false
            );
            case FindingVerifyOutput value -> coverage(List.of(
                    new ReferenceStatus(
                            value.candidateRef(),
                            null,
                            value.status()
                    )
            ));
            case RemediationPlanOutput value -> coverage(
                    value.results().stream()
                            .map(result -> new ReferenceStatus(
                                    result.candidateRef(),
                                    null,
                                    result.status()
                            ))
                            .toList()
            );
        };
    }

    private static OutputCoverage coverage(
            List<ReferenceStatus> statuses
    ) {
        List<String> references = statuses.stream()
                .map(ReferenceStatus::reference)
                .sorted()
                .toList();
        List<String> contentHashes = statuses.stream()
                .map(ReferenceStatus::contentHash)
                .filter(Objects::nonNull)
                .sorted()
                .toList();
        boolean hasAbstain = statuses.stream().anyMatch(
                value -> value.status() == ItemResultStatus.ABSTAIN
        );
        boolean allNoFindings = statuses.stream().allMatch(
                value -> value.status() == ItemResultStatus.NO_FINDINGS
        );
        boolean hasCompleted = statuses.stream().anyMatch(
                value -> value.status() == ItemResultStatus.COMPLETED
        );
        return new OutputCoverage(
                references,
                contentHashes,
                hasAbstain,
                allNoFindings,
                hasCompleted
        );
    }

    private void quarantine(
            FullEvaluationFingerprint requestedFingerprint,
            PushSemanticCacheEntry entry
    ) {
        try {
            cache.evictIfSame(
                    requestedFingerprint.projectId(),
                    requestedFingerprint.digest(),
                    entry
            );
        } catch (RuntimeException ignoredCacheFailure) {
            // Cache failure cannot change semantic correctness.
        }
    }

    private record ReferenceStatus(
            String reference,
            String contentHash,
            ItemResultStatus status
    ) {
    }

    private record OutputCoverage(
            List<String> references,
            List<String> contentHashes,
            boolean hasAbstain,
            boolean allNoFindings,
            boolean hasCompleted
    ) {
    }

    public enum AdmissionStatus {
        STORED,
        ALREADY_PRESENT,
        REJECTED_UNSAFE,
        REJECTED_CONFLICT,
        STORE_UNAVAILABLE
    }

    public record CacheAdmission(
            AdmissionStatus status,
            CacheStatus cacheStatus,
            String outputFingerprint
    ) {

        public CacheAdmission {
            status = Objects.requireNonNull(status, "status");
            cacheStatus = Objects.requireNonNull(
                    cacheStatus,
                    "cacheStatus"
            );
            if (outputFingerprint != null
                    && !outputFingerprint.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                        "outputFingerprint must be lowercase SHA-256"
                );
            }
        }

        private static CacheAdmission stored(
                CacheStatus cacheStatus,
                String outputFingerprint
        ) {
            return new CacheAdmission(
                    AdmissionStatus.STORED,
                    cacheStatus,
                    outputFingerprint
            );
        }

        private static CacheAdmission alreadyPresent(
                CacheStatus cacheStatus,
                String outputFingerprint
        ) {
            return new CacheAdmission(
                    AdmissionStatus.ALREADY_PRESENT,
                    cacheStatus,
                    outputFingerprint
            );
        }

        private static CacheAdmission rejectedUnsafe(
                CacheStatus cacheStatus
        ) {
            return new CacheAdmission(
                    AdmissionStatus.REJECTED_UNSAFE,
                    cacheStatus,
                    null
            );
        }

        private static CacheAdmission conflict(
                CacheStatus cacheStatus,
                String outputFingerprint
        ) {
            return new CacheAdmission(
                    AdmissionStatus.REJECTED_CONFLICT,
                    cacheStatus,
                    outputFingerprint
            );
        }

        private static CacheAdmission storeUnavailable(
                CacheStatus cacheStatus,
                String outputFingerprint
        ) {
            return new CacheAdmission(
                    AdmissionStatus.STORE_UNAVAILABLE,
                    cacheStatus,
                    outputFingerprint
            );
        }
    }

    public record CacheLookup(
            CacheStatus status,
            @JsonIgnore PushSemanticCacheEntry entry
    ) {

        public CacheLookup {
            status = Objects.requireNonNull(status, "status");
            boolean reused = status == CacheStatus.REUSED;
            if (reused != (entry != null)) {
                throw new IllegalArgumentException(
                        "only a reused lookup can carry a cache entry"
                );
            }
        }

        private static CacheLookup miss() {
            return new CacheLookup(CacheStatus.MISS, null);
        }

        private static CacheLookup bypassed() {
            return new CacheLookup(CacheStatus.BYPASSED, null);
        }

        private static CacheLookup reused(PushSemanticCacheEntry entry) {
            return new CacheLookup(
                    CacheStatus.REUSED,
                    Objects.requireNonNull(entry, "entry")
            );
        }

        @Override
        public String toString() {
            return "CacheLookup[status=" + status
                    + ", entry="
                    + (entry == null
                    ? "none"
                    : "[PRIVATE_SEMANTIC_CACHE_ENTRY]")
                    + "]";
        }
    }
}
