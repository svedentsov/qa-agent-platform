package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationAction;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationConstraint;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationReason;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

public final class PushSemanticOutputContracts {

    private PushSemanticOutputContracts() {
    }

    public sealed interface PushSemanticTaskOutput
            permits ClaimExtractOutput, LanguageRelationOutput,
            ToneSafetyOutput, ConfigurableEvaluatorOutput, FindingVerifyOutput,
            RemediationPlanOutput {

        String schemaVersion();

        SemanticTaskType taskType();
    }

    public enum ItemResultStatus {
        COMPLETED,
        NO_FINDINGS,
        ABSTAIN
    }

    public enum AbstainReason {
        INSUFFICIENT_CONTEXT,
        AMBIGUOUS_INPUT,
        OUT_OF_DOMAIN
    }

    public enum SemanticContentField {
        TITLE("title"),
        DESCRIPTION("description");

        private final String wireValue;

        SemanticContentField(String wireValue) {
            this.wireValue = wireValue;
        }

        @JsonValue
        public String wireValue() {
            return wireValue;
        }

        @JsonCreator
        public static SemanticContentField fromWireValue(String value) {
            for (SemanticContentField field : values()) {
                if (field.wireValue.equals(value)) {
                    return field;
                }
            }
            throw new IllegalArgumentException(
                    "unknown semantic content field"
            );
        }

        @Override
        public String toString() {
            return wireValue;
        }
    }

    public enum ClaimType {
        PRICE,
        DISCOUNT,
        PROMO_PERIOD,
        PROMO_CONDITION,
        GEOGRAPHIC_RESTRICTION,
        DELIVERY_SPEED,
        FREE_DELIVERY,
        AVAILABILITY,
        ABSOLUTE_CLAIM,
        URGENCY
    }

    public enum LanguageDimension {
        CLARITY,
        LANGUAGE_NATURALNESS,
        AMBIGUITY,
        TITLE_BODY_CONSISTENCY,
        TITLE_BODY_COMPLEMENTARITY
    }

    public enum LanguageRuleCode {
        UNCLEAR_MESSAGE,
        UNNATURAL_LANGUAGE,
        AMBIGUOUS_MESSAGE,
        TITLE_BODY_CONTRADICTION,
        TITLE_BODY_REDUNDANCY
    }

    public enum ToneCategory {
        ARTIFICIAL_URGENCY,
        MANIPULATIVE_PRESSURE,
        INTRUSIVE_PERSONALIZATION,
        AMBIGUOUS_SEMANTIC_SAFETY_RISK
    }

    /**
     * Data value rather than an enum: adding a group through API or stored
     * configuration must not require rebuilding the backend.
     */
    public static final class EvaluatorRuleGroup
            implements Comparable<EvaluatorRuleGroup> {
        public static final EvaluatorRuleGroup GENERAL = known("GENERAL");

        private static final ConcurrentMap<String, EvaluatorRuleGroup> VALUES =
                new ConcurrentHashMap<>();

        static {
            VALUES.put(GENERAL.name, GENERAL);
        }

        private final String name;

        private EvaluatorRuleGroup(String name) {
            this.name = dynamicCode(name, "evaluatorGroup");
        }

        private static EvaluatorRuleGroup known(String name) {
            return new EvaluatorRuleGroup(name);
        }

        @JsonCreator
        public static EvaluatorRuleGroup valueOf(String name) {
            String normalized = dynamicCode(name, "evaluatorGroup");
            return VALUES.computeIfAbsent(
                    normalized,
                    EvaluatorRuleGroup::new
            );
        }

        @JsonValue
        public String name() {
            return name;
        }

        @Override
        public int compareTo(EvaluatorRuleGroup other) {
            return name.compareTo(Objects.requireNonNull(other, "other").name);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof EvaluatorRuleGroup value
                    && name.equals(value.name);
        }

        @Override
        public int hashCode() {
            return name.hashCode();
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /** Open evaluator identifier supplied by stored evaluator metadata. */
    public static final class EvaluatorRuleCode
            implements Comparable<EvaluatorRuleCode> {
        private static final ConcurrentMap<String, EvaluatorRuleCode> VALUES =
                new ConcurrentHashMap<>();

        private final String name;
        private final EvaluatorRuleGroup family;

        private EvaluatorRuleCode(String name, EvaluatorRuleGroup family) {
            this.name = dynamicCode(name, "evaluatorCode");
            this.family = Objects.requireNonNull(family, "family");
        }

        @JsonCreator
        public static EvaluatorRuleCode valueOf(String name) {
            String normalized = dynamicCode(name, "evaluatorCode");
            return VALUES.computeIfAbsent(
                    normalized,
                    key -> new EvaluatorRuleCode(key, EvaluatorRuleGroup.GENERAL)
            );
        }

        public static EvaluatorRuleCode of(
                String name,
                EvaluatorRuleGroup family
        ) {
            String normalized = dynamicCode(name, "evaluatorCode");
            EvaluatorRuleGroup requiredFamily = Objects.requireNonNull(
                    family,
                    "family"
            );
            return new EvaluatorRuleCode(normalized, requiredFamily);
        }

        @JsonValue
        public String name() {
            return name;
        }

        public EvaluatorRuleGroup family() {
            return family;
        }

        @Override
        public int compareTo(EvaluatorRuleCode other) {
            return name.compareTo(Objects.requireNonNull(other, "other").name);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof EvaluatorRuleCode value
                    && name.equals(value.name);
        }

        @Override
        public int hashCode() {
            return name.hashCode();
        }

        @Override
        public String toString() {
            return name;
        }
    }

    public enum EvaluatorOutcome {
        COMPLIANT,
        MINOR_DEVIATION,
        MAJOR_DEVIATION,
        VIOLATION,
        REVIEW,
        ABSTAIN
    }

    public enum EvaluatorReasonCode {
        RULE_COMPLIANT,
        MINOR_DEVIATION_OBSERVED,
        MAJOR_DEVIATION_OBSERVED,
        RULE_VIOLATION_OBSERVED,
        MANUAL_REVIEW_REQUIRED
    }

    public enum EvaluatorRationaleCode {
        DIRECT_RULE_EVIDENCE,
        CROSS_FIELD_RULE_EVIDENCE,
        REFERENCE_BOUND_RULE_EVIDENCE,
        CONTEXT_BOUND_RULE_EVIDENCE
    }

    public enum RationaleCode {
        EXPLICIT_LITERAL,
        LOCAL_LANGUAGE_DEFECT,
        AMBIGUOUS_MEANING,
        TITLE_BODY_RELATION,
        PRESSURE_OR_URGENCY,
        PERSONALIZATION_BOUNDARY,
        SEMANTIC_SAFETY_AMBIGUITY
    }

    public enum VerificationDecision {
        ACCEPT,
        REJECT,
        ABSTAIN
    }

    public enum VerificationReason {
        EVIDENCE_SUPPORTS_RULE,
        EVIDENCE_DOES_NOT_SUPPORT_RULE,
        INSUFFICIENT_CONTEXT,
        CANDIDATE_OUT_OF_SCOPE
    }

    public record EvidenceSpan(
            SemanticContentField field,
            int startCodePoint,
            int endCodePoint,
            String excerpt
    ) {

        public EvidenceSpan {
            field = Objects.requireNonNull(field, "field");
            if (startCodePoint < 0
                    || endCodePoint < 1
                    || startCodePoint >= endCodePoint
                    || endCodePoint > 32_768) {
                throw new IllegalArgumentException(
                        "semantic evidence offsets are invalid"
                );
            }
            excerpt = exactText(excerpt, "excerpt", 512);
        }
    }

    public record ClaimCandidate(
            ClaimType claimType,
            EvidenceSpan evidence,
            String normalizedLiteral,
            RationaleCode rationaleCode
    ) {

        public ClaimCandidate {
            claimType = Objects.requireNonNull(claimType, "claimType");
            evidence = Objects.requireNonNull(evidence, "evidence");
            normalizedLiteral = nullableText(
                    normalizedLiteral,
                    "normalizedLiteral",
                    160
            );
            rationaleCode = Objects.requireNonNull(
                    rationaleCode,
                    "rationaleCode"
            );
            if (rationaleCode != RationaleCode.EXPLICIT_LITERAL) {
                throw new IllegalArgumentException(
                        "claim rationale is outside the task taxonomy"
                );
            }
        }
    }

    public record ClaimItemResult(
            String itemRef,
            String contentHash,
            ItemResultStatus status,
            List<ClaimCandidate> claimCandidates,
            AbstainReason abstainReason
    ) {

        public ClaimItemResult {
            itemRef = reference(itemRef, "itemRef");
            contentHash = hash(contentHash, "contentHash");
            status = Objects.requireNonNull(status, "status");
            claimCandidates = boundedList(
                    claimCandidates,
                    5,
                    "claim candidates"
            );
            unique(claimCandidates, "claim candidates");
            validateResultState(
                    status,
                    claimCandidates,
                    abstainReason
            );
        }
    }

    public record ClaimExtractOutput(
            String schemaVersion,
            List<ClaimItemResult> results
    ) implements PushSemanticTaskOutput {

        public ClaimExtractOutput {
            requireVersion(schemaVersion, "claim-extract-v1");
            results = PushSemanticOutputContracts.results(results, 8);
        }

        @Override
        public SemanticTaskType taskType() {
            return SemanticTaskType.CLAIM_EXTRACT;
        }
    }

    public record LanguageDimensionSignal(
            LanguageDimension dimension,
            int ordinalValue,
            LanguageRuleCode ruleCode,
            EvidenceSpan evidence,
            RationaleCode rationaleCode
    ) {

        public LanguageDimensionSignal {
            dimension = Objects.requireNonNull(dimension, "dimension");
            if (ordinalValue < 0 || ordinalValue > 2) {
                throw new IllegalArgumentException(
                        "language ordinal value must be 0, 1, or 2"
                );
            }
            if (ordinalValue == 0) {
                if (ruleCode != null
                        || evidence != null
                        || rationaleCode != null) {
                    throw new IllegalArgumentException(
                            "zero language signal cannot carry a problem"
                    );
                }
            } else {
                Objects.requireNonNull(ruleCode, "ruleCode");
                Objects.requireNonNull(evidence, "evidence");
                Objects.requireNonNull(rationaleCode, "rationaleCode");
                if (ruleCode != expectedRule(dimension)
                        || !allowedLanguageRationale(
                        dimension,
                        rationaleCode
                )) {
                    throw new IllegalArgumentException(
                            "language signal taxonomy is inconsistent"
                    );
                }
            }
        }
    }

    public record LanguageItemResult(
            String itemRef,
            String contentHash,
            ItemResultStatus status,
            List<LanguageDimensionSignal> signals,
            AbstainReason abstainReason
    ) {

        public LanguageItemResult {
            itemRef = reference(itemRef, "itemRef");
            contentHash = hash(contentHash, "contentHash");
            status = Objects.requireNonNull(status, "status");
            signals = boundedList(signals, 5, "language signals");
            validateResultState(status, signals, abstainReason);
            if (signals.stream()
                    .map(LanguageDimensionSignal::dimension)
                    .distinct()
                    .count() != signals.size()) {
                throw new IllegalArgumentException(
                        "language dimensions must be unique"
                );
            }
        }
    }

    public record LanguageRelationOutput(
            String schemaVersion,
            List<LanguageItemResult> results
    ) implements PushSemanticTaskOutput {

        public LanguageRelationOutput {
            requireVersion(schemaVersion, "language-relation-v1");
            results = PushSemanticOutputContracts.results(results, 8);
        }

        @Override
        public SemanticTaskType taskType() {
            return SemanticTaskType.LANGUAGE_RELATION_EVALUATE;
        }
    }

    public record ToneCandidate(
            ToneCategory category,
            EvidenceSpan evidence,
            RationaleCode rationaleCode
    ) {

        public ToneCandidate {
            category = Objects.requireNonNull(category, "category");
            evidence = Objects.requireNonNull(evidence, "evidence");
            rationaleCode = Objects.requireNonNull(
                    rationaleCode,
                    "rationaleCode"
            );
            RationaleCode expected = switch (category) {
                case ARTIFICIAL_URGENCY, MANIPULATIVE_PRESSURE ->
                        RationaleCode.PRESSURE_OR_URGENCY;
                case INTRUSIVE_PERSONALIZATION ->
                        RationaleCode.PERSONALIZATION_BOUNDARY;
                case AMBIGUOUS_SEMANTIC_SAFETY_RISK ->
                        RationaleCode.SEMANTIC_SAFETY_AMBIGUITY;
            };
            if (rationaleCode != expected) {
                throw new IllegalArgumentException(
                        "tone rationale is outside the task taxonomy"
                );
            }
        }
    }

    public record ToneItemResult(
            String itemRef,
            String contentHash,
            ItemResultStatus status,
            List<ToneCandidate> candidates,
            AbstainReason abstainReason
    ) {

        public ToneItemResult {
            itemRef = reference(itemRef, "itemRef");
            contentHash = hash(contentHash, "contentHash");
            status = Objects.requireNonNull(status, "status");
            candidates = boundedList(candidates, 3, "tone candidates");
            validateResultState(status, candidates, abstainReason);
            if (candidates.stream()
                    .map(ToneCandidate::category)
                    .distinct()
                    .count() != candidates.size()) {
                throw new IllegalArgumentException(
                        "tone categories must be unique"
                );
            }
        }
    }

    public record ToneSafetyOutput(
            String schemaVersion,
            List<ToneItemResult> results
    ) implements PushSemanticTaskOutput {

        public ToneSafetyOutput {
            requireVersion(schemaVersion, "tone-safety-v1");
            results = PushSemanticOutputContracts.results(results, 8);
        }

        @Override
        public SemanticTaskType taskType() {
            return SemanticTaskType.TONE_SAFETY_CLASSIFY;
        }
    }

    public record ConfigurableEvaluatorResult(
            String itemRef,
            String contentHash,
            EvaluatorRuleCode ruleCode,
            EvaluatorOutcome outcome,
            EvaluatorReasonCode reasonCode,
            EvidenceSpan evidence,
            EvaluatorRationaleCode rationaleCode,
            AbstainReason abstainReason
    ) {

        public ConfigurableEvaluatorResult {
            itemRef = reference(itemRef, "itemRef");
            contentHash = hash(contentHash, "contentHash");
            ruleCode = Objects.requireNonNull(ruleCode, "ruleCode");
            outcome = Objects.requireNonNull(outcome, "outcome");
            validateConfigurableEvaluatorResult(
                    outcome,
                    reasonCode,
                    evidence,
                    rationaleCode,
                    abstainReason
            );
        }
    }

    public record ConfigurableEvaluatorOutput(
            String schemaVersion,
            EvaluatorRuleGroup evaluatorGroup,
            String evaluatorVersion,
            List<ConfigurableEvaluatorResult> results
    ) implements PushSemanticTaskOutput {

        public ConfigurableEvaluatorOutput {
            requireVersion(schemaVersion, "configurable-evaluator-v1");
            EvaluatorRuleGroup requiredFamily = Objects.requireNonNull(
                    evaluatorGroup,
                    "evaluatorGroup"
            );
            evaluatorGroup = requiredFamily;
            evaluatorVersion = version(evaluatorVersion, "evaluatorVersion");
            results = PushSemanticOutputContracts.results(results, 8);
            if (results.stream().anyMatch(result ->
                    !result.ruleCode().family().equals(
                            EvaluatorRuleGroup.GENERAL
                    ) && !result.ruleCode().family().equals(requiredFamily))) {
                throw new IllegalArgumentException(
                        "Configurable evaluator result is outside the declared rule family"
                );
            }
        }

        @Override
        public SemanticTaskType taskType() {
            return SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;
        }
    }

    public record FindingVerifyOutput(
            String schemaVersion,
            String candidateRef,
            ItemResultStatus status,
            VerificationDecision decision,
            VerificationReason reasonCode
    ) implements PushSemanticTaskOutput {

        public FindingVerifyOutput {
            requireVersion(schemaVersion, "finding-verify-v1");
            candidateRef = reference(candidateRef, "candidateRef");
            status = Objects.requireNonNull(status, "status");
            decision = Objects.requireNonNull(decision, "decision");
            reasonCode = Objects.requireNonNull(reasonCode, "reasonCode");
            boolean accepted = status == ItemResultStatus.COMPLETED
                    && decision == VerificationDecision.ACCEPT
                    && reasonCode
                    == VerificationReason.EVIDENCE_SUPPORTS_RULE;
            boolean rejected = status == ItemResultStatus.COMPLETED
                    && decision == VerificationDecision.REJECT
                    && (reasonCode
                    == VerificationReason.EVIDENCE_DOES_NOT_SUPPORT_RULE
                    || reasonCode
                    == VerificationReason.CANDIDATE_OUT_OF_SCOPE);
            boolean abstained = status == ItemResultStatus.ABSTAIN
                    && decision == VerificationDecision.ABSTAIN
                    && reasonCode == VerificationReason.INSUFFICIENT_CONTEXT;
            if (!accepted && !rejected && !abstained) {
                throw new IllegalArgumentException(
                        "finding verification state is inconsistent"
                );
            }
        }

        @Override
        public SemanticTaskType taskType() {
            return SemanticTaskType.FINDING_VERIFY;
        }
    }

    public record RemediationSelection(
            RemediationStatus status,
            RemediationReason reasonCode,
            RemediationAction actionCode,
            List<SemanticContentField> targetFields,
            List<RemediationConstraint> constraintCodes
    ) {

        public RemediationSelection {
            status = Objects.requireNonNull(status, "status");
            targetFields = boundedList(
                    targetFields,
                    2,
                    "remediation target fields"
            );
            constraintCodes = boundedList(
                    constraintCodes,
                    8,
                    "remediation constraint codes"
            );
            unique(targetFields, "remediation target fields");
            unique(constraintCodes, "remediation constraint codes");
            validateRemediationState(
                    status,
                    reasonCode,
                    actionCode,
                    targetFields,
                    constraintCodes
            );
        }
    }

    public record RemediationItemResult(
            String candidateRef,
            ItemResultStatus status,
            RemediationSelection selection,
            AbstainReason abstainReason
    ) {

        public RemediationItemResult {
            candidateRef = reference(candidateRef, "candidateRef");
            status = Objects.requireNonNull(status, "status");
            if (status == ItemResultStatus.COMPLETED) {
                Objects.requireNonNull(selection, "selection");
                if (abstainReason != null) {
                    throw new IllegalArgumentException(
                            "completed remediation cannot abstain"
                    );
                }
            } else if (status == ItemResultStatus.ABSTAIN) {
                Objects.requireNonNull(abstainReason, "abstainReason");
                if (selection != null) {
                    throw new IllegalArgumentException(
                            "abstained remediation cannot select an action"
                    );
                }
            } else {
                throw new IllegalArgumentException(
                        "remediation result cannot be NO_FINDINGS"
                );
            }
        }
    }

    public record RemediationPlanOutput(
            String schemaVersion,
            List<RemediationItemResult> results
    ) implements PushSemanticTaskOutput {

        public RemediationPlanOutput {
            requireVersion(schemaVersion, "remediation-plan-v1");
            results = PushSemanticOutputContracts.results(results, 1);
        }

        @Override
        public SemanticTaskType taskType() {
            return SemanticTaskType.REMEDIATION_PLAN;
        }
    }

    private static void validateRemediationState(
            RemediationStatus status,
            RemediationReason reasonCode,
            RemediationAction actionCode,
            List<SemanticContentField> targetFields,
            List<RemediationConstraint> constraintCodes
    ) {
        if (status == RemediationStatus.AVAILABLE) {
            if (reasonCode != null
                    || actionCode == null
                    || targetFields.isEmpty()
                    || constraintCodes.isEmpty()) {
                throw new IllegalArgumentException(
                        "available remediation selection is incomplete"
                );
            }
            return;
        }
        if (status == RemediationStatus.NEEDS_CONTEXT) {
            if ((reasonCode
                    != RemediationReason.REFERENCE_SOURCE_MISSING
                    && reasonCode
                    != RemediationReason.SENSITIVE_CONTEXT_REQUIRED)
                    || actionCode == null
                    || targetFields.isEmpty()
                    || constraintCodes.isEmpty()) {
                throw new IllegalArgumentException(
                        "context-dependent remediation selection is incomplete"
                );
            }
            return;
        }
        boolean approvedUnavailableReason =
                reasonCode == RemediationReason.SAFE_TEMPLATE_UNAVAILABLE
                        || reasonCode
                        == RemediationReason.SEMANTIC_EVALUATION_INCOMPLETE
                        || reasonCode == RemediationReason.SOURCE_EXPIRED
                        || reasonCode
                        == RemediationReason.CONFLICTING_REMEDIATIONS;
        boolean approvedNotApplicable =
                reasonCode == RemediationReason.NO_ACTION_REQUIRED;
        if ((status == RemediationStatus.NOT_AVAILABLE
                && !approvedUnavailableReason)
                || (status == RemediationStatus.NOT_APPLICABLE
                && !approvedNotApplicable)
                || actionCode != null
                || !targetFields.isEmpty()
                || !constraintCodes.isEmpty()) {
            throw new IllegalArgumentException(
                    "unavailable remediation cannot select an action"
            );
        }
    }

    private static void validateConfigurableEvaluatorResult(
            EvaluatorOutcome outcome,
            EvaluatorReasonCode reasonCode,
            EvidenceSpan evidence,
            EvaluatorRationaleCode rationaleCode,
            AbstainReason abstainReason
    ) {
        EvaluatorReasonCode expectedReason = switch (outcome) {
            case COMPLIANT -> EvaluatorReasonCode.RULE_COMPLIANT;
            case MINOR_DEVIATION ->
                    EvaluatorReasonCode.MINOR_DEVIATION_OBSERVED;
            case MAJOR_DEVIATION ->
                    EvaluatorReasonCode.MAJOR_DEVIATION_OBSERVED;
            case VIOLATION ->
                    EvaluatorReasonCode.RULE_VIOLATION_OBSERVED;
            case REVIEW ->
                    EvaluatorReasonCode.MANUAL_REVIEW_REQUIRED;
            case ABSTAIN -> null;
        };
        boolean negative = outcome == EvaluatorOutcome.MINOR_DEVIATION
                || outcome == EvaluatorOutcome.MAJOR_DEVIATION
                || outcome == EvaluatorOutcome.VIOLATION;
        boolean validAbstain = outcome == EvaluatorOutcome.ABSTAIN
                && reasonCode == null
                && evidence == null
                && rationaleCode == null
                && abstainReason != null;
        boolean validNegative = negative
                && reasonCode == expectedReason
                && ((evidence != null && rationaleCode != null)
                || (evidence == null && rationaleCode == null))
                && abstainReason == null;
        boolean validNonNegative = !negative
                && outcome != EvaluatorOutcome.ABSTAIN
                && reasonCode == expectedReason
                && evidence == null
                && rationaleCode == null
                && abstainReason == null;
        if (!validAbstain && !validNegative && !validNonNegative) {
            throw new IllegalArgumentException(
                    "Evaluator outcome payload is inconsistent"
            );
        }
    }

    private static LanguageRuleCode expectedRule(
            LanguageDimension dimension
    ) {
        return switch (dimension) {
            case CLARITY -> LanguageRuleCode.UNCLEAR_MESSAGE;
            case LANGUAGE_NATURALNESS ->
                    LanguageRuleCode.UNNATURAL_LANGUAGE;
            case AMBIGUITY -> LanguageRuleCode.AMBIGUOUS_MESSAGE;
            case TITLE_BODY_CONSISTENCY ->
                    LanguageRuleCode.TITLE_BODY_CONTRADICTION;
            case TITLE_BODY_COMPLEMENTARITY ->
                    LanguageRuleCode.TITLE_BODY_REDUNDANCY;
        };
    }

    private static boolean allowedLanguageRationale(
            LanguageDimension dimension,
            RationaleCode rationaleCode
    ) {
        return switch (dimension) {
            case CLARITY, LANGUAGE_NATURALNESS ->
                    rationaleCode == RationaleCode.LOCAL_LANGUAGE_DEFECT;
            case AMBIGUITY ->
                    rationaleCode == RationaleCode.AMBIGUOUS_MEANING;
            case TITLE_BODY_CONSISTENCY,
                 TITLE_BODY_COMPLEMENTARITY ->
                    rationaleCode == RationaleCode.TITLE_BODY_RELATION;
        };
    }

    private static void validateResultState(
            ItemResultStatus status,
            List<?> values,
            AbstainReason abstainReason
    ) {
        if (status == ItemResultStatus.COMPLETED) {
            if (values.isEmpty() || abstainReason != null) {
                throw new IllegalArgumentException(
                        "completed semantic result requires candidates"
                );
            }
        } else if (status == ItemResultStatus.NO_FINDINGS) {
            if (!values.isEmpty() || abstainReason != null) {
                throw new IllegalArgumentException(
                        "NO_FINDINGS result cannot carry candidates"
                );
            }
        } else if (!values.isEmpty() || abstainReason == null) {
            throw new IllegalArgumentException(
                    "ABSTAIN result requires a reason and no candidates"
            );
        }
    }

    private static void requireVersion(
            String actualVersion,
            String expectedVersion
    ) {
        if (!expectedVersion.equals(actualVersion)) {
            throw new IllegalArgumentException(
                    "semantic output schema version does not match task contract"
            );
        }
    }

    private static <T> List<T> results(List<T> values, int maximum) {
        List<T> result = boundedList(values, maximum, "semantic results");
        if (result.isEmpty()) {
            throw new IllegalArgumentException(
                    "semantic results require explicit item coverage"
            );
        }
        Set<String> references = new HashSet<>();
        for (T value : result) {
            String reference = switch (value) {
                case ClaimItemResult item -> item.itemRef();
                case LanguageItemResult item -> item.itemRef();
                case ToneItemResult item -> item.itemRef();
                case ConfigurableEvaluatorResult item -> item.itemRef();
                case RemediationItemResult item -> item.candidateRef();
                default -> throw new IllegalArgumentException(
                        "unsupported semantic result type"
                );
            };
            if (!references.add(reference)) {
                throw new IllegalArgumentException(
                        "semantic result references must be unique"
                );
            }
        }
        Set<String> contentHashes = new HashSet<>();
        for (T value : result) {
            String contentHash = switch (value) {
                case ClaimItemResult item -> item.contentHash();
                case LanguageItemResult item -> item.contentHash();
                case ToneItemResult item -> item.contentHash();
                // A family batch may evaluate several rules for the same
                // immutable content hash. itemRef remains the unique binding.
                case ConfigurableEvaluatorResult ignored -> null;
                default -> null;
            };
            if (contentHash != null && !contentHashes.add(contentHash)) {
                throw new IllegalArgumentException(
                        "semantic result content hashes must be unique"
                );
            }
        }
        return result;
    }

    private static <T> List<T> boundedList(
            List<T> values,
            int maximum,
            String field
    ) {
        List<T> result = List.copyOf(values);
        if (result.size() > maximum
                || result.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(
                    field + " exceeds its bounded contract"
            );
        }
        return result;
    }

    private static <T> void unique(List<T> values, String field) {
        if (values.stream().distinct().count() != values.size()) {
            throw new IllegalArgumentException(field + " must be unique");
        }
    }

    private static String reference(String value, String field) {
        if (value == null
                || !value.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}")) {
            throw new IllegalArgumentException(
                    field + " must be a bounded server reference"
            );
        }
        return value;
    }

    private static String dynamicCode(String value, String field) {
        if (value == null) {
            throw new IllegalArgumentException(field + " is required");
        }
        String normalized = value.trim().toUpperCase(java.util.Locale.ROOT);
        if (!normalized.matches("[A-Z][A-Z0-9_]{1,79}")) {
            throw new IllegalArgumentException(
                    field + " must be a bounded uppercase code"
            );
        }
        return normalized;
    }

    private static String hash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                    field + " must be a lowercase SHA-256 hash"
            );
        }
        return value;
    }

    private static String version(String value, String field) {
        if (value == null
                || !value.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}")) {
            throw new IllegalArgumentException(
                    field + " must be a bounded version"
            );
        }
        return value;
    }

    private static String exactText(
            String value,
            String field,
            int maximum
    ) {
        if (value == null
                || value.isEmpty()
                || value.codePointCount(0, value.length()) > maximum
                || hasForbiddenControl(value)) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value;
    }

    private static String nullableText(
            String value,
            String field,
            int maximum
    ) {
        if (value == null) {
            return null;
        }
        if (value.isBlank()
                || value.codePointCount(0, value.length()) > maximum
                || hasForbiddenControl(value)) {
            throw new IllegalArgumentException(
                    field + " must be bounded plain text"
            );
        }
        return value;
    }

    private static boolean hasForbiddenControl(String value) {
        return value.chars().anyMatch(character ->
                character == 0 || character == 0x7F);
    }
}
