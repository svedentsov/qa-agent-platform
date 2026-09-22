package com.svedentsov.qa.pushquality.dataset.domain;

import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.Decision;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.LabelStatus;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * One normalized, bounded selection contract shared by every dataset-item
 * read. Pagination is intentionally excluded from {@link #fingerprint(long)}:
 * list, count, facets, neighbours and export therefore identify the same
 * logical selection at one resolved revision.
 */
public record PushDatasetItemsQuery(
    UUID projectId,
    UUID datasetId,
    Long revision,
    String search,
    Set<LifecycleStatus> lifecycleStatuses,
    Set<LabelStatus> labelStatuses,
    Set<Decision> expectedVerdicts,
    Set<String> evaluatorCodes,
    Set<String> slices,
    Set<SourceType> sourceTypes,
    Instant updatedFrom,
    Instant updatedTo,
    SortField sortField,
    SortDirection sortDirection,
    Pagination pagination,
    Selection selection
) {

    public static final int DEFAULT_PAGE_SIZE = 25;
    public static final int MAX_PAGE_SIZE = 100;
    public static final int MAX_PAGE_NUMBER = 10_000;
    public static final int MAX_FILTER_VALUES = 50;
    public static final int MAX_SELECTION_IDS = 1_000;
    public static final int MAX_SEARCH_CODE_POINTS = 512;
    public static final int MAX_CURSOR_CHARS = 1_024;
    public static final int MAX_SLICE_CODE_POINTS = 120;

    private static final Pattern EVALUATOR_CODE = Pattern.compile(
        "[A-Z][A-Z0-9_]{1,119}"
    );
    private static final Pattern SLICE_CODE = Pattern.compile(
        "[A-Za-z][A-Za-z0-9_.:-]{0,119}"
    );

    public PushDatasetItemsQuery {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(datasetId, "datasetId");
        if (revision != null && revision < 1) {
            throw invalid("PUSH_DATASET_QUERY_REVISION_INVALID");
        }
        search = canonicalSearch(search);
        lifecycleStatuses = canonicalEnums(
            lifecycleStatuses,
            LifecycleStatus.class,
            "PUSH_DATASET_QUERY_LIFECYCLE_FILTER_INVALID"
        );
        labelStatuses = canonicalEnums(
            labelStatuses,
            LabelStatus.class,
            "PUSH_DATASET_QUERY_LABEL_FILTER_INVALID"
        );
        expectedVerdicts = canonicalEnums(
            expectedVerdicts,
            Decision.class,
            "PUSH_DATASET_QUERY_VERDICT_FILTER_INVALID"
        );
        if (expectedVerdicts.contains(Decision.ABSTAIN)) {
            throw invalid("PUSH_DATASET_QUERY_VERDICT_FILTER_INVALID");
        }
        evaluatorCodes = canonicalEvaluatorCodes(evaluatorCodes);
        slices = canonicalSlices(slices);
        sourceTypes = canonicalEnums(
            sourceTypes,
            SourceType.class,
            "PUSH_DATASET_QUERY_SOURCE_FILTER_INVALID"
        );
        if (updatedFrom != null && updatedTo != null
            && updatedFrom.isAfter(updatedTo)) {
            throw invalid("PUSH_DATASET_QUERY_UPDATED_RANGE_INVALID");
        }
        sortField = sortField == null ? SortField.UPDATED_AT : sortField;
        sortDirection = sortDirection == null ? SortDirection.DESC : sortDirection;
        pagination = pagination == null
            ? new OffsetPage(0, DEFAULT_PAGE_SIZE)
            : pagination;
        selection = selection == null ? Selection.matching() : selection;
    }

    public static PushDatasetItemsQuery defaults(
        UUID projectId,
        UUID datasetId
    ) {
        return new PushDatasetItemsQuery(
            projectId,
            datasetId,
            null,
            null,
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            null,
            null,
            SortField.UPDATED_AT,
            SortDirection.DESC,
            new OffsetPage(0, DEFAULT_PAGE_SIZE),
            Selection.matching()
        );
    }

    /**
     * Keeps one logical selection while removing only transport pagination.
     * Count, facets and neighbours must never inherit a cursor continuation.
     */
    public PushDatasetItemsQuery withoutPagination() {
        return new PushDatasetItemsQuery(
            projectId,
            datasetId,
            revision,
            search,
            lifecycleStatuses,
            labelStatuses,
            expectedVerdicts,
            evaluatorCodes,
            slices,
            sourceTypes,
            updatedFrom,
            updatedTo,
            sortField,
            sortDirection,
            new OffsetPage(0, pagination.pageSize()),
            selection
        );
    }

    /**
     * Rebinds only the transport page while preserving the one logical,
     * revision-bound selection.  Export uses this to traverse the same
     * selection in bounded database pages without smuggling a second query
     * contract into the dataset module.
     */
    public PushDatasetItemsQuery withPagination(Pagination replacement) {
        return new PushDatasetItemsQuery(
            projectId,
            datasetId,
            revision,
            search,
            lifecycleStatuses,
            labelStatuses,
            expectedVerdicts,
            evaluatorCodes,
            slices,
            sourceTypes,
            updatedFrom,
            updatedTo,
            sortField,
            sortDirection,
            Objects.requireNonNull(replacement, "replacement"),
            selection
        );
    }

    /**
     * Stable SHA-256 identity of the logical selection at one immutable
     * revision. It contains no item input, oracle, actor or cursor data.
     */
    public String fingerprint(long resolvedRevision) {
        if (resolvedRevision < 1) {
            throw invalid("PUSH_DATASET_QUERY_RESOLVED_REVISION_INVALID");
        }
        StringBuilder canonical = new StringBuilder("push-dataset-items-query-v1\n");
        append(canonical, "projectId", projectId.toString());
        append(canonical, "datasetId", datasetId.toString());
        append(canonical, "resolvedRevision", Long.toString(resolvedRevision));
        append(canonical, "search", search == null ? "" : search);
        appendEnums(canonical, "lifecycleStatuses", lifecycleStatuses);
        appendEnums(canonical, "labelStatuses", labelStatuses);
        appendEnums(canonical, "expectedVerdicts", expectedVerdicts);
        appendStrings(canonical, "evaluatorCodes", evaluatorCodes);
        appendStrings(canonical, "slices", slices);
        appendEnums(canonical, "sourceTypes", sourceTypes);
        append(canonical, "updatedFrom", updatedFrom == null ? "" : updatedFrom.toString());
        append(canonical, "updatedTo", updatedTo == null ? "" : updatedTo.toString());
        append(canonical, "sortField", sortField.name());
        append(canonical, "sortDirection", sortDirection.name());
        append(canonical, "selectionMode", selection.mode().name());
        appendUuids(canonical, "includedIds", selection.includedIds());
        appendUuids(canonical, "excludedIds", selection.excludedIds());
        return sha256(canonical.toString());
    }

    public enum LifecycleStatus {
        ACTIVE,
        ARCHIVED,
        DELETED
    }

    public enum SourceType {
        MANUAL,
        CSV,
        AUDIT_ROW_COPY,
        API
    }

    public enum SortField {
        UPDATED_AT,
        ITEM_KEY,
        LABEL_STATUS,
        LIFECYCLE,
        EXPECTED_VERDICT,
        SOURCE_TYPE
    }

    public enum SortDirection {
        ASC,
        DESC
    }

    public enum SelectionMode {
        MATCHING,
        EXPLICIT
    }

    public sealed interface Pagination permits OffsetPage, CursorPage {
        int pageSize();
    }

    public record OffsetPage(int page, int pageSize) implements Pagination {
        public OffsetPage {
            if (page < 0 || page > MAX_PAGE_NUMBER) {
                throw invalid("PUSH_DATASET_QUERY_PAGE_INVALID");
            }
            requirePageSize(pageSize);
        }
    }

    public record CursorPage(String cursor, int pageSize) implements Pagination {
        public CursorPage {
            if (cursor == null || cursor.isBlank()
                || cursor.length() > MAX_CURSOR_CHARS
                || cursor.codePoints().anyMatch(Character::isISOControl)) {
                throw invalid("PUSH_DATASET_QUERY_CURSOR_INVALID");
            }
            requirePageSize(pageSize);
        }
    }

    public record Selection(
        SelectionMode mode,
        Set<UUID> includedIds,
        Set<UUID> excludedIds
    ) {
        public Selection {
            Objects.requireNonNull(mode, "mode");
            includedIds = canonicalIds(
                includedIds,
                "PUSH_DATASET_QUERY_INCLUDED_IDS_INVALID"
            );
            excludedIds = canonicalIds(
                excludedIds,
                "PUSH_DATASET_QUERY_EXCLUDED_IDS_INVALID"
            );
            if (mode == SelectionMode.MATCHING && !includedIds.isEmpty()) {
                throw invalid("PUSH_DATASET_QUERY_SELECTION_MODE_INVALID");
            }
            if (mode == SelectionMode.EXPLICIT && !excludedIds.isEmpty()) {
                throw invalid("PUSH_DATASET_QUERY_SELECTION_MODE_INVALID");
            }
        }

        public static Selection matching() {
            return new Selection(SelectionMode.MATCHING, Set.of(), Set.of());
        }
    }

    public static final class ValidationException extends IllegalArgumentException {
        private final String code;

        public ValidationException(String code) {
            super(code);
            this.code = code;
        }

        public String code() {
            return code;
        }
    }

    private static String canonicalSearch(String value) {
        if (value == null) {
            return null;
        }
        String normalized = Normalizer.normalize(value.trim(), Normalizer.Form.NFC);
        if (normalized.isEmpty()) {
            return null;
        }
        if (normalized.codePointCount(0, normalized.length())
                > MAX_SEARCH_CODE_POINTS
            || normalized.codePoints().anyMatch(Character::isISOControl)) {
            throw invalid("PUSH_DATASET_QUERY_SEARCH_INVALID");
        }
        return normalized;
    }

    private static Set<String> canonicalEvaluatorCodes(Collection<String> values) {
        Set<String> result = new java.util.TreeSet<>();
        for (String value : bounded(values, "PUSH_DATASET_QUERY_EVALUATOR_FILTER_INVALID")) {
            String normalized = value == null ? "" : value.trim().toUpperCase(java.util.Locale.ROOT);
            if (!EVALUATOR_CODE.matcher(normalized).matches()) {
                throw invalid("PUSH_DATASET_QUERY_EVALUATOR_FILTER_INVALID");
            }
            result.add(normalized);
        }
        return Set.copyOf(result);
    }

    private static Set<String> canonicalSlices(Collection<String> values) {
        Set<String> result = new java.util.TreeSet<>();
        for (String value : bounded(values, "PUSH_DATASET_QUERY_SLICE_FILTER_INVALID")) {
            String normalized = value == null ? "" : value.trim();
            if (!SLICE_CODE.matcher(normalized).matches()
                || normalized.codePointCount(0, normalized.length())
                    > MAX_SLICE_CODE_POINTS) {
                throw invalid("PUSH_DATASET_QUERY_SLICE_FILTER_INVALID");
            }
            result.add(normalized);
        }
        return Set.copyOf(result);
    }

    private static <E extends Enum<E>> Set<E> canonicalEnums(
        Collection<E> values,
        Class<E> type,
        String failureCode
    ) {
        EnumSet<E> result = EnumSet.noneOf(type);
        for (E value : bounded(values, failureCode)) {
            if (value == null) {
                throw invalid(failureCode);
            }
            result.add(value);
        }
        return Set.copyOf(result);
    }

    private static Set<UUID> canonicalIds(
        Collection<UUID> values,
        String failureCode
    ) {
        Set<UUID> result = new java.util.TreeSet<>();
        Collection<UUID> safe = values == null ? List.of() : values;
        if (safe.size() > MAX_SELECTION_IDS) {
            throw invalid(failureCode);
        }
        for (UUID value : safe) {
            if (value == null) {
                throw invalid(failureCode);
            }
            result.add(value);
        }
        return Set.copyOf(result);
    }

    private static <T> Collection<T> bounded(
        Collection<T> values,
        String failureCode
    ) {
        Collection<T> safe = values == null ? List.of() : values;
        if (safe.size() > MAX_FILTER_VALUES) {
            throw invalid(failureCode);
        }
        return safe;
    }

    private static void requirePageSize(int pageSize) {
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw invalid("PUSH_DATASET_QUERY_PAGE_SIZE_INVALID");
        }
    }

    private static void appendEnums(
        StringBuilder target,
        String name,
        Collection<? extends Enum<?>> values
    ) {
        List<String> canonical = values.stream()
            .map(Enum::name)
            .sorted()
            .toList();
        appendStrings(target, name, canonical);
    }

    private static void appendStrings(
        StringBuilder target,
        String name,
        Collection<String> values
    ) {
        List<String> canonical = values.stream().sorted().toList();
        append(target, name + ".count", Integer.toString(canonical.size()));
        canonical.forEach(value -> append(target, name, value));
    }

    private static void appendUuids(
        StringBuilder target,
        String name,
        Collection<UUID> values
    ) {
        List<String> canonical = values.stream()
            .map(UUID::toString)
            .sorted()
            .toList();
        appendStrings(target, name, canonical);
    }

    private static void append(StringBuilder target, String name, String value) {
        target.append(name)
            .append('=')
            .append(value.length())
            .append(':')
            .append(value)
            .append('\n');
    }

    private static String sha256(String source) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(source.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(
                "PUSH_DATASET_QUERY_FINGERPRINT_UNAVAILABLE",
                error
            );
        }
    }

    private static ValidationException invalid(String code) {
        return new ValidationException(code);
    }
}
