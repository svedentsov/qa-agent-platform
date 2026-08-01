package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .ContentVisibility;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .RowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .SourceState;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .ContentProjection;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .DetailContentVisibility;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Privacy-safe bulk projection contracts for a source-row page. */
public final class PushSourceRowSummaryContracts {

    private PushSourceRowSummaryContracts() {
    }

    public enum ContentField {
        TITLE,
        DESCRIPTION
    }

    /** Exact row/evaluation identity selected by the enclosing rows page. */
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

    /** Private persistence result; raw recipient/content never leave it. */
    public record StoredSourceRowSummary(
            UUID rowId,
            UUID rowEvaluationId,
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
            requireHash(userIdHmac, "userIdHmac");
            Objects.requireNonNull(sourceState, "sourceState");
            Objects.requireNonNull(
                    contentVisibility,
                    "contentVisibility"
            );
            sensitiveFields = Set.copyOf(
                    sensitiveFields == null ? Set.of() : sensitiveFields
            );
            if (rowEvaluationId == null) {
                if (contentArtifactRunId != null
                        || contentArtifactId != null
                        || contentHash != null
                        || hasSensitiveFinding
                        || !sensitiveFields.isEmpty()) {
                    throw new IllegalArgumentException(
                            "unprocessed row must not expose revision data"
                    );
                }
            } else {
                Objects.requireNonNull(
                        contentArtifactRunId,
                        "contentArtifactRunId"
                );
                Objects.requireNonNull(
                        contentArtifactId,
                        "contentArtifactId"
                );
                requireHash(contentHash, "contentHash");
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

    /** Public, already-masked values embedded into one rows response. */
    public record SourceRowSummary(
            UUID rowId,
            UUID rowEvaluationId,
            String maskedUserId,
            SourceState sourceState,
            DetailContentVisibility contentVisibility,
            ContentProjection content
    ) {

        public SourceRowSummary {
            Objects.requireNonNull(rowId, "rowId");
            if (maskedUserId == null
                    || !maskedUserId.matches("u-\\*\\*\\*-[0-9a-f]{4}")) {
                throw new IllegalArgumentException(
                        "maskedUserId must use the public masked format"
                );
            }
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
            if (rowEvaluationId == null && content != null) {
                throw new IllegalArgumentException(
                        "unprocessed row must not project content"
                );
            }
        }
    }

    /** Rows metadata plus summaries in the exact same stable order. */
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
}
