package com.svedentsov.qa.orchestration.improvement.contract;

import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

/**
 * Reads an already verified immutable evidence package without exposing its runtime storage model.
 */
public interface ImmutableEvidencePackageQueryPort {

    Mono<Proof> findById(UUID packageId);

    record Proof(
            UUID packageId,
            UUID trajectoryId,
            String snapshotHash,
            String itemSetHash,
            List<UUID> itemIds,
            ImprovementScope scope,
            String runtimeModeId,
            String runtimeModeFingerprint,
            String provenance,
            String integrityStatus,
            String completenessStatus,
            boolean productionEligible,
            boolean usableNow
    ) {
        public Proof {
            snapshotHash = text(snapshotHash);
            itemSetHash = text(itemSetHash);
            itemIds = List.copyOf(itemIds == null ? List.of() : itemIds);
            runtimeModeId = text(runtimeModeId);
            runtimeModeFingerprint = text(runtimeModeFingerprint);
            provenance = text(provenance);
            integrityStatus = text(integrityStatus);
            completenessStatus = text(completenessStatus);
        }

        public boolean verified() {
            return packageId != null
                    && trajectoryId != null
                    && snapshotHash.matches("[0-9a-f]{64}")
                    && itemSetHash.matches("[0-9a-f]{64}")
                    && !itemIds.isEmpty()
                    && itemIds.stream().allMatch(java.util.Objects::nonNull)
                    && itemIds.stream().distinct().count() == itemIds.size()
                    && scope != null
                    && !runtimeModeId.isBlank()
                    && !runtimeModeFingerprint.isBlank()
                    && "VERIFIED".equals(integrityStatus)
                    && "COMPLETE".equals(completenessStatus);
        }

        private static String text(String value) {
            return value == null ? "" : value.trim();
        }
    }
}
