package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.annotation.JsonInclude;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ClaimCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.LanguageDimensionSignal;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ToneCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts.ReferenceKind;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.DictionaryEntry;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorExample;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Typed, allowlisted inputs for the server-authored semantic prompt boundary.
 */
public final class PushSemanticPromptContracts {

    public static final String ENVELOPE_VERSION = "push-semantic-untrusted-data-v7";
    private static final int MAX_SOURCE_FIELD_BYTES = 32_768;
    private static final int MAX_REFERENCE_MATERIALS = 16;
    private static final int MAX_REFERENCE_ENTRIES_PER_REQUEST =
        MAX_REFERENCE_MATERIALS * PushProjectDictionaryContracts.MAX_ENTRIES;

    private PushSemanticPromptContracts() {
    }

    public sealed interface SemanticTaskInput
        permits ContentTaskInput, ConfigurableEvaluatorTaskInput,
        FindingVerifyTaskInput {

        SemanticTaskType taskType();
    }

    public record SemanticContentItem(
        String itemRef,
        String contentHash,
        String title,
        String description,
        List<String> deterministicSignals,
        List<ReferenceEvidence> referenceEvidence,
        String campaignContext,
        String insightTitle,
        String insightDescription
    ) {

        public SemanticContentItem {
            itemRef = reference(itemRef, "itemRef");
            contentHash = hash(contentHash, "contentHash");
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
            campaignContext = nullableSourceText(
                campaignContext,
                "campaignContext",
                2_000
            );
            insightTitle = nullableSourceText(
                insightTitle,
                "insightTitle",
                160
            );
            insightDescription = nullableSourceText(
                insightDescription,
                "insightDescription",
                2_000
            );
            if ((insightTitle == null) != (insightDescription == null)) {
                throw new IllegalArgumentException(
                    "Insight title and description must be present together"
                );
            }
        }

        public SemanticContentItem(
            String itemRef,
            String contentHash,
            String title,
            String description,
            List<String> deterministicSignals,
            List<ReferenceEvidence> referenceEvidence,
            String campaignContext
        ) {
            this(
                itemRef,
                contentHash,
                title,
                description,
                deterministicSignals,
                referenceEvidence,
                campaignContext,
                null,
                null
            );
        }

        public SemanticContentItem(
            String itemRef,
            String contentHash,
            String title,
            String description,
            List<String> deterministicSignals,
            List<ReferenceEvidence> referenceEvidence
        ) {
            this(
                itemRef,
                contentHash,
                title,
                description,
                deterministicSignals,
                referenceEvidence,
                null,
                null,
                null
            );
        }

        public SemanticContentItem(
            String itemRef,
            String contentHash,
            String title,
            String description,
            List<String> deterministicSignals
        ) {
            this(
                itemRef,
                contentHash,
                title,
                description,
                deterministicSignals,
                List.of(),
                null,
                null,
                null
            );
        }

        @Override
        public String toString() {
            return "SemanticContentItem[itemRef=" + itemRef
                + ", contentHash=" + contentHash
                + ", deterministicSignals="
                + deterministicSignals
                + ", referenceEvidenceCount="
                + referenceEvidence.size()
                + ", campaignContextPresent="
                + (campaignContext != null)
                + ", insightPresent="
                + (insightTitle != null)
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

    public record ConfigurableEvaluatorItem(
        String itemRef,
        String contentHash,
        EvaluatorRuleCode ruleCode,
        SemanticContentItem content,
        List<EvidenceSpan> evidenceWindows,
        List<EvaluatorReferenceMaterial> referenceMaterials,
        List<GlobalEvaluatorExample> exactDecisionBoundaries
    ) {

        public ConfigurableEvaluatorItem {
            itemRef = reference(itemRef, "itemRef");
            contentHash = hash(contentHash, "contentHash");
            ruleCode = Objects.requireNonNull(ruleCode, "ruleCode");
            content = Objects.requireNonNull(content, "content");
            if (!content.contentHash().equals(contentHash)) {
                throw new IllegalArgumentException(
                    "Configurable evaluator item is not bound to content"
                );
            }
            evidenceWindows = boundedEvidenceWindows(
                content,
                evidenceWindows
            );
            referenceMaterials = boundedEvaluatorReferenceMaterials(
                referenceMaterials
            );
            exactDecisionBoundaries = List.copyOf(
                exactDecisionBoundaries == null
                    ? List.of()
                    : exactDecisionBoundaries
            );
            if (exactDecisionBoundaries.size() > 16
                || exactDecisionBoundaries.stream().anyMatch(example ->
                example == null
                    || !example.exactDecisionBoundary()
                    || example.expectedScore() == null)) {
                throw new IllegalArgumentException(
                    "Exact evaluator decision boundaries are invalid"
                );
            }
        }

        public ConfigurableEvaluatorItem(
            String itemRef,
            String contentHash,
            EvaluatorRuleCode ruleCode,
            SemanticContentItem content,
            List<EvidenceSpan> evidenceWindows,
            List<EvaluatorReferenceMaterial> referenceMaterials
        ) {
            this(
                itemRef,
                contentHash,
                ruleCode,
                content,
                evidenceWindows,
                referenceMaterials,
                List.of()
            );
        }

        public ConfigurableEvaluatorItem(
            String itemRef,
            String contentHash,
            EvaluatorRuleCode ruleCode,
            SemanticContentItem content,
            List<EvidenceSpan> evidenceWindows
        ) {
            this(
                itemRef,
                contentHash,
                ruleCode,
                content,
                evidenceWindows,
                List.of(),
                List.of()
            );
        }

        @Override
        public String toString() {
            return "ConfigurableEvaluatorItem[itemRef=" + itemRef
                + ", contentHash=" + contentHash
                + ", ruleCode=" + ruleCode
                + ", evidenceWindowCount=" + evidenceWindows.size()
                + ", referenceMaterialCount="
                + referenceMaterials.size()
                + ", exactDecisionBoundaryCount="
                + exactDecisionBoundaries.size()
                + ", privateContent=[REDACTED]]";
        }
    }

    public enum EvaluatorReferenceSource {
        CENTRAL,
        PROJECT
    }

    public enum EvaluatorReferenceContentState {
        AVAILABLE,
        UNAVAILABLE
    }

    /**
     * Exact contents of one immutable reference version visible to the judge.
     * New executions must expose the complete pinned version. The historical
     * {@code truncated} fields remain readable so previously stored attempts
     * can still be rendered truthfully.
     */
    public record EvaluatorReferenceMaterial(
        ReferenceType type,
        String displayName,
        String description,
        EvaluatorReferenceSource source,
        String versionRef,
        String referenceDigest,
        EvaluatorReferenceContentState contentState,
        int sourceEntryCount,
        int matchedEntryCount,
        boolean truncated,
        List<DictionaryEntry> entries
    ) {

        public static final int MAX_VISIBLE_ENTRIES =
            PushProjectDictionaryContracts.MAX_ENTRIES;

        public EvaluatorReferenceMaterial {
            type = Objects.requireNonNull(type, "type");
            displayName = displayName == null
                ? type.name()
                : PushProjectDictionaryContracts.dictionaryDisplayName(
                    displayName
                );
            description = description == null
                ? "Опубликованная версия справочника недоступна."
                : PushProjectDictionaryContracts.dictionaryDescription(
                    description
                );
            source = Objects.requireNonNull(source, "source");
            versionRef = version(versionRef, "versionRef");
            referenceDigest = hash(referenceDigest, "referenceDigest");
            contentState = Objects.requireNonNull(
                contentState,
                "contentState"
            );
            entries = List.copyOf(entries == null ? List.of() : entries);
            if (sourceEntryCount < 0 || sourceEntryCount > 2_000
                || matchedEntryCount < 0
                || matchedEntryCount > sourceEntryCount
                || entries.size() > MAX_VISIBLE_ENTRIES
                || entries.stream().anyMatch(Objects::isNull)
                || entries.stream().map(DictionaryEntry::entryId)
                .distinct().count() != entries.size()) {
                throw new IllegalArgumentException(
                    "Evaluator reference material exceeds its bound"
                );
            }
            if (contentState == EvaluatorReferenceContentState.UNAVAILABLE
                && (sourceEntryCount != 0
                || matchedEntryCount != 0
                || truncated
                || !entries.isEmpty())) {
                throw new IllegalArgumentException(
                    "Unavailable reference cannot expose contents"
                );
            }
            if (contentState == EvaluatorReferenceContentState.AVAILABLE
                && (entries.size() > matchedEntryCount
                || truncated != (matchedEntryCount > entries.size()))) {
                throw new IllegalArgumentException(
                    "Visible reference selection is inconsistent"
                );
            }
        }

        public boolean matchPresent() {
            return matchedEntryCount > 0;
        }

        @Override
        public String toString() {
            return "EvaluatorReferenceMaterial[type=" + type
                + ", displayName=" + displayName
                + ", source=" + source
                + ", versionRef=" + versionRef
                + ", referenceDigest=[HASH]"
                + ", contentState=" + contentState
                + ", sourceEntryCount=" + sourceEntryCount
                + ", matchedEntryCount=" + matchedEntryCount
                + ", truncated=" + truncated
                + ", entries=[REDACTED_REFERENCE_CONTENT]]";
        }
    }

    public record ConfigurableEvaluatorTaskInput(
        EvaluatorRuleGroup evaluatorGroup,
        String evaluatorVersion,
        List<ConfigurableEvaluatorItem> items,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String promptSelectionDigest,
        com.svedentsov.qa.pushquality.domain
            .PushEvaluatorPromptContracts.RuntimeConfiguration
        runtimeConfiguration
    ) implements SemanticTaskInput {

        public ConfigurableEvaluatorTaskInput {
            EvaluatorRuleGroup requiredFamily = Objects.requireNonNull(
                evaluatorGroup,
                "evaluatorGroup"
            );
            evaluatorGroup = requiredFamily;
            evaluatorVersion = version(evaluatorVersion, "evaluatorVersion");
            items = boundedConfigurableEvaluatorItems(items, requiredFamily);
            if (promptSelectionDigest != null
                && !promptSelectionDigest.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                    "promptSelectionDigest must be SHA-256"
                );
            }
            runtimeConfiguration = runtimeConfiguration == null
                ? com.svedentsov.qa.pushquality.domain
                  .PushEvaluatorPromptContracts.RuntimeConfiguration
                  .DEFAULT_LLM
                : runtimeConfiguration;
        }

        public ConfigurableEvaluatorTaskInput(
            EvaluatorRuleGroup evaluatorGroup,
            String evaluatorVersion,
            List<ConfigurableEvaluatorItem> items,
            String promptSelectionDigest
        ) {
            this(
                evaluatorGroup, evaluatorVersion, items,
                promptSelectionDigest, null
            );
        }

        @Override
        public SemanticTaskType taskType() {
            return SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;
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

    private static List<ConfigurableEvaluatorItem> boundedConfigurableEvaluatorItems(
        List<ConfigurableEvaluatorItem> values,
        EvaluatorRuleGroup family
    ) {
        List<ConfigurableEvaluatorItem> items = List.copyOf(values);
        if (items.isEmpty()
            || items.size() > 8
            || items.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(
                "Evaluator items exceed the task bound"
            );
        }
        Set<String> references = new HashSet<>();
        for (ConfigurableEvaluatorItem item : items) {
            if (!item.ruleCode().family().equals(
                EvaluatorRuleGroup.GENERAL
            ) && !item.ruleCode().family().equals(family)) {
                throw new IllegalArgumentException(
                    "Configurable evaluator item is outside the declared rule family"
                );
            }
            if (!references.add(item.itemRef())) {
                throw new IllegalArgumentException(
                    "Evaluator item references must be unique"
                );
            }
        }
        return items;
    }

    private static List<EvaluatorReferenceMaterial>
    boundedEvaluatorReferenceMaterials(
        List<EvaluatorReferenceMaterial> values
    ) {
        List<EvaluatorReferenceMaterial> materials = List.copyOf(
            values == null ? List.of() : values
        );
        if (materials.size() > MAX_REFERENCE_MATERIALS
            || materials.stream().anyMatch(Objects::isNull)
            || materials.stream().map(material ->
                material.source().name() + ':' + material.type().name()
                    + ':' + material.versionRef())
            .distinct().count() != materials.size()
            || materials.stream().mapToInt(material ->
            material.entries().size()).sum()
            > MAX_REFERENCE_ENTRIES_PER_REQUEST) {
            throw new IllegalArgumentException(
                "Evaluator reference materials exceed the request bound"
            );
        }
        return materials;
    }

    private static List<EvidenceSpan> boundedEvidenceWindows(
        SemanticContentItem content,
        List<EvidenceSpan> values
    ) {
        List<EvidenceSpan> windows = List.copyOf(values);
        if (windows.isEmpty()
            || windows.size() > 96
            || windows.stream().anyMatch(Objects::isNull)
            || windows.stream().distinct().count() != windows.size()) {
            throw new IllegalArgumentException(
                "Evaluator evidence windows exceed the task bound"
            );
        }
        windows.forEach(window -> requireExactWindow(content, window));
        return windows;
    }

    private static void requireExactWindow(
        SemanticContentItem content,
        EvidenceSpan window
    ) {
        String source = switch (window.field()) {
            case TITLE -> content.title();
            case DESCRIPTION -> content.description();
            case INSIGHT_TITLE -> content.insightTitle();
            case INSIGHT_DESCRIPTION -> content.insightDescription();
        };
        if (source == null) {
            throw new IllegalArgumentException(
                "Evaluator evidence window source is unavailable"
            );
        }
        int codePoints = source.codePointCount(0, source.length());
        if (window.endCodePoint() > codePoints) {
            throw new IllegalArgumentException(
                "Evaluator evidence window is outside content"
            );
        }
        int start = source.offsetByCodePoints(0, window.startCodePoint());
        int end = source.offsetByCodePoints(0, window.endCodePoint());
        if (!source.substring(start, end).equals(window.excerpt())) {
            throw new IllegalArgumentException(
                "Evaluator evidence window is not exact"
            );
        }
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

    private static String nullableSourceText(
        String value,
        String field,
        int maxCodePoints
    ) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim();
        if (!hasWellFormedUtf16(normalized)
            || normalized.codePointCount(0, normalized.length())
            > maxCodePoints
            || normalized.codePoints().anyMatch(
                PushSemanticPromptContracts::forbiddenControl
            )) {
            throw new IllegalArgumentException(
                field + " violates the bounded source boundary"
            );
        }
        return normalized;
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
