package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.JourneySnapshot;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;

/** Exact hashes reviewed by a human and verified again by J3 executors. */
public final class J3JourneyEvidenceHashing {

    private J3JourneyEvidenceHashing() {
    }

    public static String reproductionTarget(
            ObjectMapper mapper,
            JourneySnapshot snapshot,
            String configurationHash
    ) {
        var recipe = Objects.requireNonNull(snapshot, "snapshot").analysis().recipe().orElseThrow();
        return hash(mapper, Map.of(
                "schemaVersion", "j3-reproduction-target-v1",
                "snapshotHash", snapshot.snapshotHash(),
                "recipeHash", recipe.recipeHash(),
                "runnerProfile", recipe.runnerProfile(),
                "environmentHash", recipe.environmentHash(),
                "inputBundleHash", recipe.inputBundleHash(),
                "configurationHash", configurationHash));
    }

    public static String retestTarget(
            ObjectMapper mapper,
            JourneySnapshot snapshot,
            String fixedCommitHash,
            String configurationHash
    ) {
        return hash(mapper, Map.of(
                "schemaVersion", "j3-retest-target-v1",
                "snapshotHash", snapshot.snapshotHash(),
                "defectReceiptHash", snapshot.defectReceipt().orElseThrow().receiptHash(),
                "fixedCommitHash", fixedCommitHash,
                "configurationHash", configurationHash));
    }

    public static String hash(ObjectMapper source, Object value) {
        try {
            ObjectMapper mapper = Objects.requireNonNull(source, "mapper").copy()
                    .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
                    .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
            return sha256(mapper.writeValueAsBytes(value));
        } catch (Exception error) {
            throw new IllegalArgumentException("J3 evidence encoding failed", error);
        }
    }

    public static String sha256(String value) {
        return sha256(Objects.requireNonNull(value, "value").getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value));
        } catch (Exception error) {
            throw new IllegalStateException("SHA-256 unavailable", error);
        }
    }
}
