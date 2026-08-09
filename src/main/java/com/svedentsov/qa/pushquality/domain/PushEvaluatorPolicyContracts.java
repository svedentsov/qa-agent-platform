package com.svedentsov.qa.pushquality.domain;

import java.time.Instant;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Immutable bootstrap-policy contracts for configurable evaluators.
 *
 * <p>The first rollout intentionally gives no LLM-authored rule scoring or
 * hard-gate authority. A future decision policy must use a new version and
 * digest instead of changing this snapshot in place.</p>
 */
public final class PushEvaluatorPolicyContracts {

    public static final String FIRST_ROLLOUT_LOCALE = "ru-RU";
    public static final int FIRST_ROLLOUT_RULE_COUNT = 51;

    private PushEvaluatorPolicyContracts() {
    }

    public enum PolicyStatus {
        PUBLISHED_ADVISORY_ROLLOUT
    }

    public enum SourceClauseStatus {
        RULE_MAPPED,
        ADVISORY_ONLY,
        DEFERRED,
        CONFLICT,
        SOURCE_GAP
    }

    public enum RuleAuthorityStatus {
        DECISION_ELIGIBLE,
        ADVISORY_ONLY,
        DEFERRED
    }

    public enum RuleMechanism {
        DETERMINISTIC,
        SEMANTIC,
        HYBRID,
        REFERENCE_CONTEXT
    }

    public enum RuleGroup {
        LENGTH,
        FORMAT,
        COMPOSITION,
        ADDRESS,
        STYLE,
        ETHICS,
        PUNCTUATION,
        REPETITION,
        INDEPENDENCE,
        PROMO,
        LEXICON,
        CALL_TO_ACTION,
        NUMBERS,
        BRAND,
        EMOJI,
        COUNTRY,
        CALENDAR,
        HEALTH,
        ALCOHOL,
        CULTURE
    }

    public enum Applicability {
        ALWAYS,
        BOTH_PARTS_PRESENT,
        CAMPAIGN_TYPE_KNOWN,
        ADDRESS_PRESENT,
        UNFAMILIAR_TERM_PRESENT,
        CLAIM_PRESENT,
        PROMOTION_CONTEXT,
        DISCOUNT_PRESENT,
        NUMBER_PRESENT,
        BRAND_PRESENT,
        EMOJI_PRESENT,
        COUNTRY_POLICY_AVAILABLE,
        HOLIDAY_REFERENCE_PRESENT,
        HEALTH_CLAIM_PRESENT,
        ALCOHOL_REFERENCE_PRESENT,
        CULTURAL_REFERENCE_PRESENT,
        REFERENCE_MATCH_PRESENT
    }

    public enum MissingContextOutcome {
        NO_CONTEXT_REQUIRED,
        NOT_APPLICABLE,
        REVIEW,
        REVIEW_FACT_CHECK,
        DEFERRED
    }

    public enum OutcomeMapping {
        BINARY_DETERMINISTIC_100_0,
        ADVISORY_NO_SCORE,
        DEFERRED_NO_SCORE
    }

    public enum PenaltySeverity {
        LOW,
        MEDIUM,
        HIGH
    }

    public enum ReferenceVersionField {
        EDITORIAL_LEXICON_VERSION,
        PAIN_WORD_LIST_VERSION,
        BRAND_DICTIONARY_VERSION,
        EMOJI_POLICY_VERSION,
        HOLIDAY_POLICY_VERSION,
        COUNTRY_POLICY_VERSION,
        LEGAL_REFERENCE_VERSION,
        PRODUCT_CATALOG_SNAPSHOT_ID
    }

    public record SourceExampleRefs(
            String sourceClauseId,
            String positiveRef,
            String negativeRef,
            String exceptionRef
    ) {

        public SourceExampleRefs {
            sourceClauseId = identifier(
                    sourceClauseId,
                    "sourceClauseId"
            );
            positiveRef = required(positiveRef, "positiveRef");
            negativeRef = required(negativeRef, "negativeRef");
            exceptionRef = required(exceptionRef, "exceptionRef");
        }
    }

    /**
     * A single assignment per responsibility makes two competing penalty
     * owners unrepresentable in a valid policy rule.
     */
    public record RuleOwnership(
            String sourceDecisionOwner,
            String findingOwner,
            String penaltyOwner
    ) {

        public RuleOwnership {
            sourceDecisionOwner = owner(
                    sourceDecisionOwner,
                    "sourceDecisionOwner"
            );
            findingOwner = owner(findingOwner, "findingOwner");
            penaltyOwner = owner(penaltyOwner, "penaltyOwner");
        }
    }

    public record RuleDefinition(
            String ruleCode,
            RuleGroup group,
            RuleAuthorityStatus authorityStatus,
            SourceClauseStatus sourceStatus,
            List<RuleMechanism> mechanisms,
            Applicability applicability,
            MissingContextOutcome missingContextOutcome,
            OutcomeMapping outcomeMapping,
            int weight,
            int maximumPenalty,
            PenaltySeverity severity,
            boolean hardGateAuthority,
            RuleOwnership ownership,
            List<String> sourceClauseIds,
            List<SourceExampleRefs> sourceExamples,
            List<ReferenceVersionField> referenceVersionFields
    ) {

        public RuleDefinition {
            ruleCode = normalizeRuleCode(ruleCode);
            group = Objects.requireNonNull(group, "group");
            authorityStatus = Objects.requireNonNull(
                    authorityStatus,
                    "authorityStatus"
            );
            sourceStatus = Objects.requireNonNull(
                    sourceStatus,
                    "sourceStatus"
            );
            mechanisms = immutableDistinct(
                    mechanisms,
                    "mechanisms"
            );
            applicability = Objects.requireNonNull(
                    applicability,
                    "applicability"
            );
            missingContextOutcome = Objects.requireNonNull(
                    missingContextOutcome,
                    "missingContextOutcome"
            );
            outcomeMapping = Objects.requireNonNull(
                    outcomeMapping,
                    "outcomeMapping"
            );
            if (weight < 1 || weight > 100) {
                throw new IllegalArgumentException(
                        "weight must be between 1 and 100"
                );
            }
            if (maximumPenalty < 0 || maximumPenalty > 100) {
                throw new IllegalArgumentException(
                        "maximumPenalty must be between 0 and 100"
                );
            }
            severity = Objects.requireNonNull(severity, "severity");
            ownership = Objects.requireNonNull(ownership, "ownership");
            sourceClauseIds = immutableIdentifiers(
                    sourceClauseIds,
                    "sourceClauseIds"
            );
            sourceExamples = List.copyOf(
                    Objects.requireNonNull(
                            sourceExamples,
                            "sourceExamples"
                    )
            );
            referenceVersionFields = immutableDistinctAllowEmpty(
                    referenceVersionFields == null
                            ? List.of()
                            : referenceVersionFields,
                    "referenceVersionFields"
            );

            Set<String> exampleClauseIds = sourceExamples.stream()
                    .map(SourceExampleRefs::sourceClauseId)
                    .collect(Collectors.toSet());
            if (!exampleClauseIds.equals(Set.copyOf(sourceClauseIds))
                    || sourceExamples.size() != sourceClauseIds.size()) {
                throw new IllegalArgumentException(
                        "every source clause requires exactly one example set"
                );
            }
            if (sourceStatus == SourceClauseStatus.CONFLICT
                    || sourceStatus == SourceClauseStatus.SOURCE_GAP) {
                throw new IllegalArgumentException(
                        "conflict and source-gap clauses cannot define a rule"
                );
            }
            if (sourceStatus == SourceClauseStatus.DEFERRED
                    && authorityStatus != RuleAuthorityStatus.DEFERRED) {
                throw new IllegalArgumentException(
                        "DEFERRED source cannot receive active authority"
                );
            }
            if (authorityStatus == RuleAuthorityStatus.DECISION_ELIGIBLE
                    && sourceStatus != SourceClauseStatus.RULE_MAPPED) {
                throw new IllegalArgumentException(
                        "decision authority requires RULE_MAPPED source"
                );
            }
            if (authorityStatus == RuleAuthorityStatus.DEFERRED
                    && sourceStatus != SourceClauseStatus.DEFERRED) {
                throw new IllegalArgumentException(
                        "only DEFERRED source can create a deferred rule"
                );
            }
            if (sourceStatus == SourceClauseStatus.ADVISORY_ONLY
                    && authorityStatus != RuleAuthorityStatus.ADVISORY_ONLY) {
                throw new IllegalArgumentException(
                        "ADVISORY_ONLY source cannot receive decision authority"
                );
            }
            switch (authorityStatus) {
                case DECISION_ELIGIBLE -> {
                    if (outcomeMapping
                            != OutcomeMapping.BINARY_DETERMINISTIC_100_0
                            || maximumPenalty != 100
                            || !mechanisms.equals(List.of(
                                    RuleMechanism.DETERMINISTIC
                            ))
                            || !referenceVersionFields.isEmpty()) {
                        throw new IllegalArgumentException(
                                "first-rollout decision rules must be binary "
                                        + "pure deterministic rules without "
                                        + "reference dependencies"
                        );
                    }
                }
                case ADVISORY_ONLY -> {
                    if (outcomeMapping != OutcomeMapping.ADVISORY_NO_SCORE
                            || maximumPenalty != 0) {
                        throw new IllegalArgumentException(
                                "advisory rules cannot contribute a penalty"
                        );
                    }
                }
                case DEFERRED -> {
                    if (outcomeMapping != OutcomeMapping.DEFERRED_NO_SCORE
                            || maximumPenalty != 0
                            || missingContextOutcome
                            != MissingContextOutcome.DEFERRED) {
                        throw new IllegalArgumentException(
                                "deferred rules must remain non-scoring"
                        );
                    }
                }
            }
            if (hardGateAuthority) {
                throw new IllegalArgumentException(
                        "bootstrap evaluator rules cannot hard gate"
                );
            }
        }

        public boolean decisionEligible() {
            return authorityStatus == RuleAuthorityStatus.DECISION_ELIGIBLE;
        }
    }

    public record ReferenceVersions(
            String editorialLexiconVersion,
            String painWordListVersion,
            String brandDictionaryVersion,
            String emojiPolicyVersion,
            String holidayPolicyVersion,
            String countryPolicyVersion,
            String legalReferenceVersion,
            String productCatalogSnapshotId
    ) {

        public ReferenceVersions {
            editorialLexiconVersion = normalizeVersion(
                    editorialLexiconVersion,
                    "editorialLexiconVersion"
            );
            painWordListVersion = normalizeVersion(
                    painWordListVersion,
                    "painWordListVersion"
            );
            brandDictionaryVersion = normalizeVersion(
                    brandDictionaryVersion,
                    "brandDictionaryVersion"
            );
            emojiPolicyVersion = normalizeVersion(
                    emojiPolicyVersion,
                    "emojiPolicyVersion"
            );
            holidayPolicyVersion = normalizeVersion(
                    holidayPolicyVersion,
                    "holidayPolicyVersion"
            );
            countryPolicyVersion = normalizeVersion(
                    countryPolicyVersion,
                    "countryPolicyVersion"
            );
            legalReferenceVersion = normalizeVersion(
                    legalReferenceVersion,
                    "legalReferenceVersion"
            );
            productCatalogSnapshotId = normalizeVersion(
                    productCatalogSnapshotId,
                    "productCatalogSnapshotId"
            );
        }

        public Map<ReferenceVersionField, String> asMap() {
            EnumMap<ReferenceVersionField, String> values =
                    new EnumMap<>(ReferenceVersionField.class);
            values.put(
                    ReferenceVersionField.EDITORIAL_LEXICON_VERSION,
                    editorialLexiconVersion
            );
            values.put(
                    ReferenceVersionField.PAIN_WORD_LIST_VERSION,
                    painWordListVersion
            );
            values.put(
                    ReferenceVersionField.BRAND_DICTIONARY_VERSION,
                    brandDictionaryVersion
            );
            values.put(
                    ReferenceVersionField.EMOJI_POLICY_VERSION,
                    emojiPolicyVersion
            );
            values.put(
                    ReferenceVersionField.HOLIDAY_POLICY_VERSION,
                    holidayPolicyVersion
            );
            values.put(
                    ReferenceVersionField.COUNTRY_POLICY_VERSION,
                    countryPolicyVersion
            );
            values.put(
                    ReferenceVersionField.LEGAL_REFERENCE_VERSION,
                    legalReferenceVersion
            );
            values.put(
                    ReferenceVersionField.PRODUCT_CATALOG_SNAPSHOT_ID,
                    productCatalogSnapshotId
            );
            return Map.copyOf(values);
        }
    }

    public record PolicyAudit(
            String createdBy,
            Instant createdAt,
            String publishedBy,
            Instant publishedAt
    ) {

        public PolicyAudit {
            createdBy = owner(createdBy, "createdBy");
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
            publishedBy = owner(publishedBy, "publishedBy");
            publishedAt = Objects.requireNonNull(
                    publishedAt,
                    "publishedAt"
            );
            if (publishedAt.isBefore(createdAt)) {
                throw new IllegalArgumentException(
                        "publishedAt cannot precede createdAt"
                );
            }
        }
    }

    public record EvaluatorPolicySnapshot(
            String policyId,
            String version,
            String locale,
            PolicyStatus status,
            String sourceDocumentUrl,
            String sourceRevisionLabel,
            String sourceDigest,
            String sourceCoverageDigest,
            String normalizedPolicyDigest,
            String normalizedPolicyDigestAlgorithm,
            ReferenceVersions referenceVersions,
            PolicyAudit audit,
            List<RuleDefinition> rules
    ) {

        public EvaluatorPolicySnapshot {
            policyId = identifier(policyId, "policyId");
            version = normalizeVersion(
                    version,
                    "version"
            );
            if (!FIRST_ROLLOUT_LOCALE.equals(locale)) {
                throw new IllegalArgumentException(
                        "bootstrap evaluator policy supports exact ru-RU only"
                );
            }
            status = Objects.requireNonNull(status, "status");
            sourceDocumentUrl = required(
                    sourceDocumentUrl,
                    "sourceDocumentUrl"
            );
            if (!sourceDocumentUrl.startsWith(
                    "https://docs.google.com/document/d/"
            )) {
                throw new IllegalArgumentException(
                        "sourceDocumentUrl must pin the Google document"
                );
            }
            sourceRevisionLabel = normalizeVersion(
                    sourceRevisionLabel,
                    "sourceRevisionLabel"
            );
            sourceDigest = sha256(sourceDigest, "sourceDigest");
            sourceCoverageDigest = sha256(
                    sourceCoverageDigest,
                    "sourceCoverageDigest"
            );
            normalizedPolicyDigest = sha256(
                    normalizedPolicyDigest,
                    "normalizedPolicyDigest"
            );
            normalizedPolicyDigestAlgorithm = required(
                    normalizedPolicyDigestAlgorithm,
                    "normalizedPolicyDigestAlgorithm"
            );
            referenceVersions = Objects.requireNonNull(
                    referenceVersions,
                    "referenceVersions"
            );
            audit = Objects.requireNonNull(audit, "audit");
            rules = List.copyOf(Objects.requireNonNull(rules, "rules"));

            if (rules.size() != FIRST_ROLLOUT_RULE_COUNT) {
                throw new IllegalArgumentException(
                        "first rollout must contain exactly 51 rules"
                );
            }
            Map<String, Long> ruleCounts = rules.stream()
                    .collect(Collectors.groupingBy(
                            RuleDefinition::ruleCode,
                            Collectors.counting()
                    ));
            if (ruleCounts.values().stream().anyMatch(count -> count != 1)) {
                throw new IllegalArgumentException(
                        "rule codes must be unique"
                );
            }
            Set<String> clauseIds = new HashSet<>();
            for (RuleDefinition rule : rules) {
                for (String clauseId : rule.sourceClauseIds()) {
                    if (!clauseIds.add(clauseId)) {
                        throw new IllegalArgumentException(
                                "source clause has more than one rule owner: "
                                        + clauseId
                        );
                    }
                }
            }
            if (rules.stream().anyMatch(RuleDefinition::hardGateAuthority)) {
                throw new IllegalArgumentException(
                        "first rollout cannot contain hard gates"
                );
            }
            Set<ReferenceVersionField> availableReferenceFields =
                    referenceVersions.asMap().keySet();
            for (RuleDefinition rule : rules) {
                if (!availableReferenceFields.containsAll(
                        rule.referenceVersionFields()
                )) {
                    throw new IllegalArgumentException(
                            "rule refers to an unknown reference version field"
                    );
                }
            }
        }

        public Map<String, RuleDefinition> rulesByCode() {
            return rules.stream().collect(Collectors.toUnmodifiableMap(
                    RuleDefinition::ruleCode,
                    Function.identity()
            ));
        }
    }

    private static String normalizeRuleCode(String value) {
        String result = identifier(value, "ruleCode");
        if (!result.matches("[A-Z][A-Z0-9_]{2,95}")) {
            throw new IllegalArgumentException("invalid evaluator ruleCode");
        }
        return result;
    }

    private static String owner(String value, String field) {
        String result = identifier(value, field);
        if (!result.matches("[A-Z][A-Z0-9_]{2,95}")) {
            throw new IllegalArgumentException(field + " must be an owner code");
        }
        return result;
    }

    private static String identifier(String value, String field) {
        String result = required(value, field);
        if (result.length() > 160 || !result.matches("[A-Za-z0-9._-]+")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return result;
    }

    private static String normalizeVersion(String value, String field) {
        String result = required(value, field);
        if (result.length() > 200 || result.contains("\n")
                || result.contains("\r")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return result;
    }

    private static String sha256(String value, String field) {
        String result = required(value, field);
        if (!result.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " must be SHA-256");
        }
        return result;
    }

    private static String required(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value;
    }

    private static List<String> immutableIdentifiers(
            List<String> values,
            String field
    ) {
        Objects.requireNonNull(values, field);
        if (values.isEmpty()) {
            throw new IllegalArgumentException(field + " must not be empty");
        }
        List<String> copy = values.stream()
                .map(value -> identifier(value, field))
                .toList();
        if (new HashSet<>(copy).size() != copy.size()) {
            throw new IllegalArgumentException(field + " contains duplicates");
        }
        return List.copyOf(copy);
    }

    private static <T> List<T> immutableDistinct(
            List<T> values,
            String field
    ) {
        Objects.requireNonNull(values, field);
        if (values.isEmpty()) {
            throw new IllegalArgumentException(field + " must not be empty");
        }
        List<T> copy = List.copyOf(values);
        if (new HashSet<>(copy).size() != copy.size()) {
            throw new IllegalArgumentException(field + " contains duplicates");
        }
        if (copy.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(field + " contains null");
        }
        return copy;
    }

    private static <T> List<T> immutableDistinctAllowEmpty(
            List<T> values,
            String field
    ) {
        Objects.requireNonNull(values, field);
        List<T> copy = List.copyOf(values);
        if (new HashSet<>(copy).size() != copy.size()) {
            throw new IllegalArgumentException(field + " contains duplicates");
        }
        if (copy.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(field + " contains null");
        }
        return copy;
    }
}
