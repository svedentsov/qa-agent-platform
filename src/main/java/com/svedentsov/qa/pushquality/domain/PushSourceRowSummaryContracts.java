package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.ContentVisibility;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ContentProjection;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.DetailContentVisibility;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Authorized exact-value projection contracts for a source-row page.
 */
public final class PushSourceRowSummaryContracts {

    private PushSourceRowSummaryContracts() {
    }

    public enum ContentField {
        TITLE,
        DESCRIPTION,
        INSIGHT_TITLE,
        INSIGHT_DESCRIPTION
    }

    /**
     * Exact row/evaluation identity selected by the enclosing rows page.
     */
    public record RowSelection(
        int ordinal,
        UUID rowId,
        UUID rowEvaluationId
    ) {

        public RowSelection {
            if (ordinal < 0) {
                throw new IllegalArgumentException(
                    "ordinal must not be negative"
                );
            }
            Objects.requireNonNull(rowId, "rowId");
        }
    }

    /**
     * Project-scoped persistence result used to render a source row.
     */
    public record StoredSourceRowSummary(
        UUID rowId,
        UUID rowEvaluationId,
        String userId,
        String userIdHmac,
        SourceState sourceState,
        ContentVisibility contentVisibility,
        UUID contentArtifactRunId,
        UUID contentArtifactId,
        String contentHash,
        boolean hasSensitiveFinding,
        Set<ContentField> sensitiveFields
    ) {

        public StoredSourceRowSummary {
            Objects.requireNonNull(rowId, "rowId");
            userId = optionalUserId(userId);
            optionalHash(userIdHmac, "userIdHmac");
            if ((userId == null) != (userIdHmac == null)) {
                throw new IllegalArgumentException(
                    "userId and userIdHmac must both be present or absent"
                );
            }
            Objects.requireNonNull(sourceState, "sourceState");
            Objects.requireNonNull(
                contentVisibility,
                "contentVisibility"
            );
            sensitiveFields = Set.copyOf(
                sensitiveFields == null ? Set.of() : sensitiveFields
            );
            boolean hasAnyArtifactCoordinate = contentArtifactRunId != null
                || contentArtifactId != null
                || contentHash != null;
            if (hasAnyArtifactCoordinate) {
                if (contentArtifactRunId == null
                    || contentArtifactId == null) {
                    throw new IllegalArgumentException(
                        "source content artifact coordinate is incomplete"
                    );
                }
                requireHash(contentHash, "contentHash");
            }
            if (sourceState == SourceState.AVAILABLE
                && contentVisibility == ContentVisibility.AVAILABLE
                && !hasAnyArtifactCoordinate) {
                throw new IllegalArgumentException(
                    "available source content requires its artifact"
                );
            }
            if (rowEvaluationId == null
                && (hasSensitiveFinding || !sensitiveFields.isEmpty())) {
                throw new IllegalArgumentException(
                    "unprocessed source content has no evaluation findings"
                );
            }
            if (!hasSensitiveFinding && !sensitiveFields.isEmpty()) {
                throw new IllegalArgumentException(
                    "sensitive fields require a sensitive finding"
                );
            }
        }

        @Override
        public String toString() {
            return "StoredSourceRowSummary[rowId=" + rowId
                + ", rowEvaluationId=" + rowEvaluationId
                + ", userIdHmac=[REDACTED]"
                + ", content=[PRIVATE_ARTIFACT]]";
        }
    }

    /**
     * Public values embedded into one authorized rows response.
     */
    public record SourceRowSummary(
        UUID rowId,
        UUID rowEvaluationId,
        String id,
        SourceState sourceState,
        DetailContentVisibility contentVisibility,
        ContentProjection content
    ) {

        public SourceRowSummary {
            Objects.requireNonNull(rowId, "rowId");
            id = optionalUserId(id);
            Objects.requireNonNull(sourceState, "sourceState");
            Objects.requireNonNull(
                contentVisibility,
                "contentVisibility"
            );
            if (contentVisibility == DetailContentVisibility.EXPIRED
                && content != null) {
                throw new IllegalArgumentException(
                    "expired content must not be projected"
                );
            }
        }
    }

    /**
     * Rows metadata plus summaries in the exact same stable order.
     */
    public record PushSourceRowSummaryPage(
        RowsPage rows,
        List<SourceRowSummary> summaries
    ) {

        public PushSourceRowSummaryPage {
            Objects.requireNonNull(rows, "rows");
            summaries = List.copyOf(
                summaries == null ? List.of() : summaries
            );
            if (rows.items().size() != summaries.size()) {
                throw new IllegalArgumentException(
                    "row summary count does not match the rows page"
                );
            }
            for (int index = 0; index < summaries.size(); index++) {
                var row = rows.items().get(index);
                var summary = summaries.get(index);
                if (!row.rowId().equals(summary.rowId())
                    || !Objects.equals(
                    row.latestRowEvaluationId(),
                    summary.rowEvaluationId()
                )) {
                    throw new IllegalArgumentException(
                        "row summary identity does not match the rows page"
                    );
                }
            }
        }
    }

    private static void requireHash(String value, String name) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                name + " must be a lowercase SHA-256 hash"
            );
        }
    }

    private static void optionalHash(String value, String name) {
        if (value != null) {
            requireHash(value, name);
        }
    }

    private static String optionalUserId(String value) {
        if (value == null) {
            return null;
        }
        PushCandidateInputContract.validateId(value, 1);
        return value;
    }
}
