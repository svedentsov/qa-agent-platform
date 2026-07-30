package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageDimensionSignal;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .ReferenceKind;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Typed, allowlisted inputs for the server-authored semantic prompt boundary.
 */
public final class PushSemanticPromptContracts {

    public static final String ENVELOPE_VERSION =
            "push-semantic-untrusted-data-v5";
    private static final int MAX_SOURCE_FIELD_BYTES = 32_768;

    private PushSemanticPromptContracts() {
    }

    public sealed interface SemanticTaskInput
            permits ContentTaskInput, FindingVerifyTaskInput,
            RemediationTaskInput {

        SemanticTaskType taskType();
    }

    public record SemanticContentItem(
            String itemRef,
            String contentHash,
            String locale,
            String campaignType,
            String platformProfileVersion,
            String title,
            String description,
            List<String> deterministicSignals,
            List<ReferenceEvidence> referenceEvidence
    ) {

        public SemanticContentItem {
            itemRef = reference(itemRef, "itemRef");
            contentHash = hash(contentHash, "contentHash");
            locale = languageTag(locale);
            campaignType = boundedCode(
                    campaignType,
                    "campaignType"
            );
            platformProfileVersion = version(
                    platformProfileVersion,
                    "platformProfileVersion"
            );
            title = sourceText(title, "title");
            description = sourceText(description, "description");
            deterministicSignals = machineCodes(
                    deterministicSignals,
                    32,
                    "deterministicSignals"
            );
            referenceEvidence = boundedReferenceEvidence(
                    referenceEvidence
            );
        }

        public SemanticContentItem(
                String itemRef,
                String contentHash,
                String locale,
                String campaignType,
                String platformProfileVersion,
                String title,
                String description,
                List<String> deterministicSignals
        ) {
            this(
                    itemRef,
                    contentHash,
                    locale,
                    campaignType,
                    platformProfileVersion,
                    title,
                    description,
                    deterministicSignals,
                    List.of()
            );
        }

        @Override
        public String toString() {
            return "SemanticContentItem[itemRef=" + itemRef
                    + ", contentHash=" + contentHash
                    + ", locale=" + locale
                    + ", campaignType=" + campaignType
                    + ", platformProfileVersion="
                    + platformProfileVersion
                    + ", deterministicSignals="
                    + deterministicSignals
                    + ", referenceEvidenceCount="
                    + referenceEvidence.size()
                    + ", privateContent=[REDACTED]]";
        }
    }

    public record ReferenceEvidence(
            String evidenceRef,
            String snapshotHash,
            ReferenceKind kind,
            String subjectRef,
            String factCode,
            String factValue
    ) {

        public ReferenceEvidence {
            evidenceRef = reference(evidenceRef, "evidenceRef");
            snapshotHash = hash(snapshotHash, "snapshotHash");
            kind = Objects.requireNonNull(kind, "kind");
            subjectRef = reference(subjectRef, "subjectRef");
            factCode = machineCode(factCode, "factCode");
            factValue = boundedFactValue(factValue);
        }

        @Override
        public String toString() {
            return "ReferenceEvidence[evidenceRef=" + evidenceRef
                    + ", snapshotHash=[HASH]"
                    + ", kind=" + kind
                    + ", subjectRef=" + subjectRef
                    + ", factCode=" + factCode
                    + ", factValue=[REDACTED_REFERENCE_FACT]]";
        }
    }

    public record ContentTaskInput(
            SemanticTaskType taskType,
            List<SemanticContentItem> items
    ) implements SemanticTaskInput {

        public ContentTaskInput {
            taskType = Objects.requireNonNull(taskType, "taskType");
            if (taskType != SemanticTaskType.CLAIM_EXTRACT
                    && taskType
                    != SemanticTaskType.LANGUAGE_RELATION_EVALUATE
                    && taskType != SemanticTaskType.TONE_SAFETY_CLASSIFY) {
                throw new IllegalArgumentException(
                        "content input is not valid for this semantic task"
                );
            }
            items = boundedItems(items);
        }
    }

    public sealed interface VerificationCandidate
            permits ClaimVerificationCandidate,
            LanguageVerificationCandidate,
            ToneVerificationCandidate {

        String candidateRef();

        String itemRef();

        String contentHash();

        EvidenceSpan evidence();
    }

    public record ClaimVerificationCandidate(
            String candidateRef,
            String itemRef,
            String contentHash,
            ClaimCandidate candidate
    ) implements VerificationCandidate {

        public ClaimVerificationCandidate {
            candidateRef = reference(candidateRef, "candidateRef");
            itemRef = reference(itemRef, "itemRef");
            contentHash = hash(contentHash, "contentHash");
            candidate = Objects.requireNonNull(candidate, "candidate");
        }

        @Override
        public EvidenceSpan evidence() {
            return candidate.evidence();
        }
    }

    public record LanguageVerificationCandidate(
            String candidateRef,
            String itemRef,
            String contentHash,
            LanguageDimensionSignal candidate
    ) implements VerificationCandidate {

        public LanguageVerificationCandidate {
            candidateRef = reference(candidateRef, "candidateRef");
            itemRef = reference(itemRef, "itemRef");
            contentHash = hash(contentHash, "contentHash");
            candidate = Objects.requireNonNull(candidate, "candidate");
            if (candidate.ordinalValue() == 0
                    || candidate.evidence() == null) {
                throw new IllegalArgumentException(
                        "verification requires a non-zero language candidate"
                );
            }
        }

        @Override
        public EvidenceSpan evidence() {
            return candidate.evidence();
        }
    }

    public record ToneVerificationCandidate(
            String candidateRef,
            String itemRef,
            String contentHash,
            ToneCandidate candidate
    ) implements VerificationCandidate {

        public ToneVerificationCandidate {
            candidateRef = reference(candidateRef, "candidateRef");
            itemRef = reference(itemRef, "itemRef");
            contentHash = hash(contentHash, "contentHash");
            candidate = Objects.requireNonNull(candidate, "candidate");
        }

        @Override
        public EvidenceSpan evidence() {
            return candidate.evidence();
        }
    }

    public record FindingVerifyTaskInput(
            SemanticContentItem item,
            VerificationCandidate candidate
    ) implements SemanticTaskInput {

        public FindingVerifyTaskInput {
            item = Objects.requireNonNull(item, "item");
            candidate = Objects.requireNonNull(candidate, "candidate");
            requireSameItem(
                    item,
                    candidate.itemRef(),
                    candidate.contentHash()
            );
        }

        @Override
        public SemanticTaskType taskType() {
            return SemanticTaskType.FINDING_VERIFY;
        }
    }

    public record ValidatedFindingInput(
            String findingRef,
            String candidateRef,
            String itemRef,
            String contentHash,
            String ruleCode,
            EvidenceSpan evidence,
            boolean referenceEvidenceAvailable
    ) {

        public ValidatedFindingInput {
            findingRef = reference(findingRef, "findingRef");
            candidateRef = reference(candidateRef, "candidateRef");
            itemRef = reference(itemRef, "itemRef");
            contentHash = hash(contentHash, "contentHash");
            ruleCode = machineCode(ruleCode, "ruleCode");
            evidence = Objects.requireNonNull(evidence, "evidence");
        }
    }

    public record RemediationTaskInput(
            SemanticContentItem item,
            ValidatedFindingInput validatedFinding
    ) implements SemanticTaskInput {

        public RemediationTaskInput {
            item = Objects.requireNonNull(item, "item");
            validatedFinding = Objects.requireNonNull(
                    validatedFinding,
                    "validatedFinding"
            );
            requireSameItem(
                    item,
                    validatedFinding.itemRef(),
                    validatedFinding.contentHash()
            );
        }

        @Override
        public SemanticTaskType taskType() {
            return SemanticTaskType.REMEDIATION_PLAN;
        }
    }

    private static List<SemanticContentItem> boundedItems(
            List<SemanticContentItem> values
    ) {
        List<SemanticContentItem> items = List.copyOf(values);
        if (items.isEmpty()
                || items.size() > 8
                || items.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(
                    "semantic content items exceed the task bound"
            );
        }
        Set<String> references = new HashSet<>();
        Set<String> hashes = new HashSet<>();
        for (SemanticContentItem item : items) {
            if (!references.add(item.itemRef())
                    || !hashes.add(item.contentHash())) {
                throw new IllegalArgumentException(
                        "semantic content item bindings must be unique"
                );
            }
        }
        return items;
    }

    private static List<ReferenceEvidence> boundedReferenceEvidence(
            List<ReferenceEvidence> values
    ) {
        List<ReferenceEvidence> evidence = List.copyOf(
                values == null ? List.of() : values
        );
        if (evidence.size()
                > PushReferenceContracts.MAX_REFERENCE_EVIDENCE
                || evidence.stream().anyMatch(Objects::isNull)
                || evidence.stream()
                .map(ReferenceEvidence::evidenceRef)
                .distinct()
                .count() != evidence.size()) {
            throw new IllegalArgumentException(
                    "referenceEvidence exceeds its bounded contract"
            );
        }
        return evidence;
    }

    private static void requireSameItem(
            SemanticContentItem item,
            String itemRef,
            String contentHash
    ) {
        if (!item.itemRef().equals(itemRef)
                || !item.contentHash().equals(contentHash)) {
            throw new IllegalArgumentException(
                    "semantic candidate is not bound to the content item"
            );
        }
    }

    private static List<String> machineCodes(
            List<String> values,
            int maximum,
            String field
    ) {
        List<String> result = List.copyOf(
                values == null ? List.of() : values
        );
        if (result.size() > maximum
                || result.stream().distinct().count() != result.size()) {
            throw new IllegalArgumentException(
                    field + " exceeds its bounded contract"
            );
        }
        result.forEach(value -> machineCode(value, field));
        return result;
    }

    private static String machineCode(String value, String field) {
        if (value == null
                || !value.matches("[A-Z][A-Z0-9_]{0,79}")) {
            throw new IllegalArgumentException(
                    field + " must contain bounded machine codes"
            );
        }
        return value;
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

    private static String hash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                    field + " must be a lowercase SHA-256 hash"
            );
        }
        return value;
    }

    private static String languageTag(String value) {
        if (value == null
                || !value.matches(
                "[A-Za-z]{2,3}(?:-[A-Za-z0-9]{2,8}){0,3}"
        )) {
            throw new IllegalArgumentException(
                    "locale must be a bounded language tag"
            );
        }
        return value;
    }

    private static String boundedCode(String value, String field) {
        if (value == null
                || !value.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,79}")) {
            throw new IllegalArgumentException(
                    field + " must be a bounded server code"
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

    private static String sourceText(String value, String field) {
        if (value == null
                || !hasWellFormedUtf16(value)
                || value.getBytes(StandardCharsets.UTF_8).length
                > MAX_SOURCE_FIELD_BYTES
                || value.codePoints().anyMatch(
                PushSemanticPromptContracts::forbiddenControl
        )) {
            throw new IllegalArgumentException(
                    field + " violates the sanitized source boundary"
            );
        }
        return value;
    }

    private static String boundedFactValue(String value) {
        if (value == null
                || value.isBlank()
                || value.length() > 512
                || !hasWellFormedUtf16(value)
                || value.codePoints().anyMatch(
                PushSemanticPromptContracts::forbiddenControl
        )) {
            throw new IllegalArgumentException(
                    "factValue violates the bounded reference boundary"
            );
        }
        return value.trim();
    }

    private static boolean forbiddenControl(int codePoint) {
        return Character.isISOControl(codePoint)
                && codePoint != '\n'
                && codePoint != '\r'
                && codePoint != '\t';
    }

    private static boolean hasWellFormedUtf16(String value) {
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (Character.isHighSurrogate(character)) {
                if (index + 1 >= value.length()
                        || !Character.isLowSurrogate(
                        value.charAt(index + 1)
                )) {
                    return false;
                }
                index++;
            } else if (Character.isLowSurrogate(character)) {
                return false;
            }
        }
        return true;
    }
}
