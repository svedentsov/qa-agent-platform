package com.svedentsov.qa.orchestration.runtime.postrun;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Persisted package identity plus the verified in-memory evidence view used by the review. */
public record FrozenPostRunEvidencePackage(
        UUID packageId,
        UUID reviewId,
        UUID trajectoryId,
        String schemaVersion,
        String provenance,
        String integrityStatus,
        String completenessStatus,
        boolean productionEligible,
        String snapshotHash,
        String itemSetHash,
        Instant createdAt,
        List<PostRunEvidenceItem> items,
        PostRunEvidencePackage evidence,
        boolean usableNow
) {
    public FrozenPostRunEvidencePackage {
        if (packageId == null || reviewId == null || trajectoryId == null) {
            throw new IllegalArgumentException("Пакет доказательств должен быть полностью привязан");
        }
        items = List.copyOf(items == null ? List.of() : items);
        if (evidence == null) {
            throw new IllegalArgumentException("Снимок доказательств обязателен");
        }
    }

    public boolean allowsProductionLearning() {
        return productionEligible && usableNow;
    }

    public List<UUID> itemIds() {
        return items.stream().map(PostRunEvidenceItem::id).toList();
    }
}
