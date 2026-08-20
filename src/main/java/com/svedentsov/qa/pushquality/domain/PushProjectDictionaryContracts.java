package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceEditor;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.LifecycleState;

import java.time.Instant;
import java.util.HashSet;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Typed, project-owned and versioned Push dictionaries.
 */
public final class PushProjectDictionaryContracts {

    public static final int MAX_ENTRIES = 2_000;
    public static final int MAX_DISPLAY_NAME_LENGTH = 160;
    public static final int MAX_DESCRIPTION_LENGTH = 1_000;
    public static final int MAX_TERM_LENGTH = 160;
    public static final int MAX_VALUE_LENGTH = 500;
    private static final Set<ReferenceType> DICTIONARY_TYPES =
        Set.copyOf(EnumSet.of(
            ReferenceType.COUNTRY_POLICY,
            ReferenceType.HOLIDAY_POLICY,
            ReferenceType.LEGAL_REFERENCE,
            ReferenceType.EMOJI_COMPATIBILITY_POLICY,
            ReferenceType.PRODUCT_CATALOG,
            ReferenceType.EDITORIAL_LEXICON,
            ReferenceType.PAIN_WORD_LIST,
            ReferenceType.BRAND_DICTIONARY,
            ReferenceType.WORD_REPLACEMENTS,
            ReferenceType.EXCEPTIONS,
            ReferenceType.EMOJI_ALLOWLIST
        ));

    private PushProjectDictionaryContracts() {
    }

    public enum DraftStatus {
        DRAFT,
        PUBLISHED,
        ABANDONED
    }

    public enum VersionStatus {
        PUBLISHED,
        RETIRED
    }

    /**
     * One UI row. For chip editors {@code value} is null; two-column editors
     * use {@code term} as the input spelling and {@code value} as the approved
     * spelling/replacement.
     */
    public record DictionaryEntry(
        UUID entryId,
        String term,
        String value,
        String note
    ) implements StrictJsonInput {

        public DictionaryEntry {
            entryId = Objects.requireNonNull(entryId, "entryId");
            term = required(term, "term", MAX_TERM_LENGTH);
            value = optional(value, "value", MAX_VALUE_LENGTH);
            note = optional(note, "note", MAX_VALUE_LENGTH);
        }
    }

    public record ProjectDictionaryDraft(
        UUID id,
        UUID projectId,
        ReferenceType type,
        String displayName,
        String description,
        UUID baseVersionId,
        DraftStatus status,
        long revision,
        List<DictionaryEntry> entries,
        String contentDigest,
        String createdBy,
        Instant createdAt,
        String updatedBy,
        Instant updatedAt
    ) {

        public ProjectDictionaryDraft {
            id = Objects.requireNonNull(id, "id");
            projectId = Objects.requireNonNull(projectId, "projectId");
            type = Objects.requireNonNull(type, "type");
            displayName = dictionaryDisplayName(displayName);
            description = dictionaryDescription(description);
            status = Objects.requireNonNull(status, "status");
            if (!isDictionaryType(type)) {
                throw new IllegalArgumentException(
                    "Dictionary type is not project-owned"
                );
            }
            if (revision < 1) {
                throw new IllegalArgumentException(
                    "Dictionary draft revision must be positive"
                );
            }
            entries = normalizedEntries(entries);
            contentDigest = digest(contentDigest, "contentDigest");
            createdBy = required(createdBy, "createdBy", 255);
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
            updatedBy = required(updatedBy, "updatedBy", 255);
            updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
            if (updatedAt.isBefore(createdAt)) {
                throw new IllegalArgumentException(
                    "Dictionary draft timestamps are invalid"
                );
            }
        }

        public String etag() {
            return "\"push-project-dictionary-draft-" + revision + "\"";
        }
    }

    /**
     * Immutable published dictionary resolved by profile publication/runtime.
     */
    public record PublishedProjectDictionaryVersion(
        UUID id,
        UUID projectId,
        ReferenceType type,
        String displayName,
        String description,
        int version,
        VersionStatus status,
        List<DictionaryEntry> entries,
        String contentDigest,
        String publishedBy,
        Instant publishedAt
    ) {

        public PublishedProjectDictionaryVersion {
            id = Objects.requireNonNull(id, "id");
            projectId = Objects.requireNonNull(projectId, "projectId");
            type = Objects.requireNonNull(type, "type");
            displayName = dictionaryDisplayName(displayName);
            description = dictionaryDescription(description);
            if (!isDictionaryType(type)) {
                throw new IllegalArgumentException(
                    "Dictionary type is not project-owned"
                );
            }
            if (version < 1) {
                throw new IllegalArgumentException(
                    "Dictionary version must be positive"
                );
            }
            status = Objects.requireNonNull(status, "status");
            entries = normalizedEntries(entries);
            contentDigest = digest(contentDigest, "contentDigest");
            publishedBy = required(publishedBy, "publishedBy", 255);
            publishedAt = Objects.requireNonNull(publishedAt, "publishedAt");
        }
    }

    public record DictionaryTypeState(
        ReferenceType type,
        ReferenceEditor editor,
        ProjectDictionaryDraft draft,
        PublishedProjectDictionaryVersion latestPublished,
        List<DictionaryEvaluatorUsage> evaluatorUsages
    ) {

        public DictionaryTypeState {
            type = Objects.requireNonNull(type, "type");
            editor = Objects.requireNonNull(editor, "editor");
            if (!isDictionaryType(type)) {
                throw new IllegalArgumentException(
                    "Dictionary type is not project-owned"
                );
            }
            if (draft != null && draft.type() != type) {
                throw new IllegalArgumentException(
                    "Draft type does not match state type"
                );
            }
            if (latestPublished != null
                && latestPublished.type() != type) {
                throw new IllegalArgumentException(
                    "Published version type does not match state type"
                );
            }
            evaluatorUsages = List.copyOf(Objects.requireNonNull(
                evaluatorUsages,
                "evaluatorUsages"
            ));
            ReferenceType stateType = type;
            if (evaluatorUsages.stream().anyMatch(usage ->
                usage.type() != stateType)) {
                throw new IllegalArgumentException(
                    "Evaluator usage type does not match state type"
                );
            }
        }

        public DictionaryTypeState(
            ReferenceType type,
            ReferenceEditor editor,
            ProjectDictionaryDraft draft,
            PublishedProjectDictionaryVersion latestPublished
        ) {
            this(type, editor, draft, latestPublished, List.of());
        }
    }

    public record DictionaryEvaluatorUsage(
        ReferenceType type,
        String evaluatorCode,
        String evaluatorLabel,
        LifecycleState lifecycleState,
        UUID versionId,
        int version,
        boolean current,
        boolean production
    ) {

        public DictionaryEvaluatorUsage {
            type = Objects.requireNonNull(type, "type");
            if (!isDictionaryType(type)) {
                throw new IllegalArgumentException(
                    "Dictionary type is not project-owned"
                );
            }
            evaluatorCode = PushGlobalEvaluatorContracts.evaluatorCode(
                evaluatorCode
            );
            evaluatorLabel = required(
                evaluatorLabel,
                "evaluatorLabel",
                200
            );
            lifecycleState = Objects.requireNonNull(
                lifecycleState,
                "lifecycleState"
            );
            versionId = Objects.requireNonNull(versionId, "versionId");
            if (version < 1) {
                throw new IllegalArgumentException(
                    "Evaluator version must be positive"
                );
            }
            if (!current && !production) {
                throw new IllegalArgumentException(
                    "Dictionary usage must point to a labeled version"
                );
            }
        }
    }

    public record CreateDictionaryDraftCommand(
        UUID draftId,
        UUID projectId,
        ReferenceType type,
        String displayName,
        String description,
        UUID baseVersionId,
        List<DictionaryEntry> entries,
        String contentDigest,
        String idempotencyKeyHash,
        String requestFingerprint,
        String actorId,
        Instant occurredAt
    ) {

        public CreateDictionaryDraftCommand {
            draftId = Objects.requireNonNull(draftId, "draftId");
            projectId = Objects.requireNonNull(projectId, "projectId");
            type = Objects.requireNonNull(type, "type");
            displayName = dictionaryDisplayName(displayName);
            description = dictionaryDescription(description);
            entries = normalizedEntries(entries);
            contentDigest = digest(contentDigest, "contentDigest");
            idempotencyKeyHash = digest(
                idempotencyKeyHash,
                "idempotencyKeyHash"
            );
            requestFingerprint = digest(
                requestFingerprint,
                "requestFingerprint"
            );
            actorId = required(actorId, "actorId", 255);
            occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    public record UpdateDictionaryDraftCommand(
        UUID projectId,
        UUID draftId,
        long expectedRevision,
        String displayName,
        String description,
        List<DictionaryEntry> entries,
        String contentDigest,
        String actorId,
        Instant occurredAt
    ) {

        public UpdateDictionaryDraftCommand {
            projectId = Objects.requireNonNull(projectId, "projectId");
            draftId = Objects.requireNonNull(draftId, "draftId");
            if (expectedRevision < 1) {
                throw new IllegalArgumentException(
                    "Expected revision must be positive"
                );
            }
            displayName = dictionaryDisplayName(displayName);
            description = dictionaryDescription(description);
            entries = normalizedEntries(entries);
            contentDigest = digest(contentDigest, "contentDigest");
            actorId = required(actorId, "actorId", 255);
            occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    public record AbandonDictionaryDraftCommand(
        UUID projectId,
        UUID draftId,
        long expectedRevision,
        String actorId,
        Instant occurredAt
    ) {

        public AbandonDictionaryDraftCommand {
            projectId = Objects.requireNonNull(projectId, "projectId");
            draftId = Objects.requireNonNull(draftId, "draftId");
            if (expectedRevision < 1) {
                throw new IllegalArgumentException(
                    "Expected revision must be positive"
                );
            }
            actorId = required(actorId, "actorId", 255);
            occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    public record PublishDictionaryDraftCommand(
        UUID projectId,
        UUID draftId,
        UUID versionId,
        long expectedRevision,
        String idempotencyKeyHash,
        String requestFingerprint,
        String actorId,
        Instant occurredAt
    ) {

        public PublishDictionaryDraftCommand {
            projectId = Objects.requireNonNull(projectId, "projectId");
            draftId = Objects.requireNonNull(draftId, "draftId");
            versionId = Objects.requireNonNull(versionId, "versionId");
            if (expectedRevision < 1) {
                throw new IllegalArgumentException(
                    "Expected revision must be positive"
                );
            }
            idempotencyKeyHash = digest(
                idempotencyKeyHash,
                "idempotencyKeyHash"
            );
            requestFingerprint = digest(
                requestFingerprint,
                "requestFingerprint"
            );
            actorId = required(actorId, "actorId", 255);
            occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    public static List<DictionaryEntry> normalizedEntries(
        List<DictionaryEntry> values
    ) {
        if (values == null || values.size() > MAX_ENTRIES
            || values.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(
                "Dictionary entries are invalid or exceed the limit"
            );
        }
        List<DictionaryEntry> copy = List.copyOf(values);
        Set<UUID> ids = new HashSet<>();
        Set<String> terms = new HashSet<>();
        for (DictionaryEntry entry : copy) {
            if (!ids.add(entry.entryId())
                || !terms.add(entry.term().toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException(
                    "Dictionary entries must have unique ids and terms"
                );
            }
        }
        return copy;
    }

    public static boolean isDictionaryType(ReferenceType type) {
        return DICTIONARY_TYPES.contains(type);
    }

    public static String dictionaryDisplayName(String value) {
        return required(
            value,
            "displayName",
            MAX_DISPLAY_NAME_LENGTH
        );
    }

    public static String dictionaryDescription(String value) {
        return required(
            value,
            "description",
            MAX_DESCRIPTION_LENGTH
        );
    }

    private static String required(
        String value,
        String field,
        int maximum
    ) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        String normalized = value.trim();
        if (normalized.length() > maximum) {
            throw new IllegalArgumentException(field + " is too long");
        }
        return normalized;
    }

    private static String optional(
        String value,
        String field,
        int maximum
    ) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim();
        if (normalized.length() > maximum) {
            throw new IllegalArgumentException(field + " is too long");
        }
        return normalized;
    }

    private static String digest(String value, String field) {
        String normalized = required(value, field, 64)
            .toLowerCase(Locale.ROOT);
        if (!normalized.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " must be sha256");
        }
        return normalized;
    }
}
