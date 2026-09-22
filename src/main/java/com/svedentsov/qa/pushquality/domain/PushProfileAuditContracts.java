package com.svedentsov.qa.pushquality.domain;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Read-only contract for the audits that used one profile family.
 */
public final class PushProfileAuditContracts {

    private PushProfileAuditContracts() {
    }

    public record PushProfileAuditPage(
        UUID projectId,
        UUID profileFamilyId,
        int page,
        int size,
        long totalItems,
        int totalPages,
        List<PushProfileAuditItem> items
    ) {

        public PushProfileAuditPage {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(profileFamilyId, "profileFamilyId");
            if (page < 0) {
                throw new IllegalArgumentException("page must not be negative");
            }
            if (size < 1 || size > 200) {
                throw new IllegalArgumentException(
                    "size must be between one and 200"
                );
            }
            if (totalItems < 0 || totalPages < 0) {
                throw new IllegalArgumentException(
                    "page totals must not be negative"
                );
            }
            items = List.copyOf(Objects.requireNonNull(items, "items"));
        }
    }

    public record PushProfileAuditItem(
        UUID runId,
        String sourceFilename,
        UUID profileId,
        int profileVersion,
        Instant createdAt
    ) {

        public PushProfileAuditItem {
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(profileId, "profileId");
            if (profileVersion < 1) {
                throw new IllegalArgumentException(
                    "profileVersion must be positive"
                );
            }
            Objects.requireNonNull(createdAt, "createdAt");
        }
    }
}
