package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushGoldenPerEvaluatorInputManifestMigrationContractTest {

    private static final UUID DATED_LIVE_PROGRAM_ID = UUID.fromString(
        "d0c1c330-7fef-4db9-81a5-982804c456fa"
    );
    private static final int DATED_LIVE_EVALUATOR_COUNT = 60;
    private static final String DATED_LIVE_PROFILE_VERSION = "83";
    private static final String BLOCKERS = String.join(",",
        "FIVE_DISTINCT_HUMANS_REQUIRED",
        "SOURCE_NOT_PROVIDED",
        "REGISTRY_NOT_FROZEN"
    );

    @Test
    void datedLiveHandoffHasOneIndependentInputPerEvaluator()
        throws Exception {
        List<InputManifestRow> rows = inMemoryManifest();
        assertThat(rows).hasSize(DATED_LIVE_EVALUATOR_COUNT);

        Set<UUID> programIds = new HashSet<>();
        Set<UUID> datasetIds = new HashSet<>();
        Set<UUID> evaluatorPlanIds = new HashSet<>();
        Set<String> evaluatorCodes = new HashSet<>();
        Set<UUID> datasetAnchorVersionIds = new HashSet<>();
        Set<UUID> currentVersionIds = new HashSet<>();
        Set<UUID> productionVersionIds = new HashSet<>();
        Set<UUID> profileBindingVersionIds = new HashSet<>();
        Set<UUID> publishedPolicyIds = new HashSet<>();
        Set<String> sourceFileNames = new HashSet<>();

        for (InputManifestRow row : rows) {
            String evaluatorCode = row.evaluatorCode();
            assertThat(row.programId()).isEqualTo(DATED_LIVE_PROGRAM_ID);
            programIds.add(row.programId());
            assertThat(datasetIds.add(row.goldenDatasetId()))
                .as(evaluatorCode + " unique Golden dataset")
                .isTrue();
            assertThat(evaluatorPlanIds.add(row.evaluatorPlanId()))
                .as(evaluatorCode + " unique evaluator plan")
                .isTrue();
            assertThat(evaluatorCodes.add(evaluatorCode))
                .as("unique evaluator_code")
                .isTrue();
            assertThat(datasetAnchorVersionIds.add(
                row.datasetAnchorVersionId()
            )).as(evaluatorCode + " unique dataset anchor").isTrue();
            assertThat(currentVersionIds.add(row.currentVersionId()))
                .as(evaluatorCode + " unique current version")
                .isTrue();
            assertThat(productionVersionIds.add(row.productionVersionId()))
                .as(evaluatorCode + " unique production version")
                .isTrue();
            assertThat(profileBindingVersionIds.add(
                row.profileBindingVersionId()
            )).as(evaluatorCode + " unique profile binding").isTrue();
            assertThat(publishedPolicyIds.add(row.publishedPolicyId()))
                .as(evaluatorCode + " unique published policy")
                .isTrue();
            assertThat(sourceFileNames.add(row.sourceFileName()))
                .as(evaluatorCode + " independent source file")
                .isTrue();
            assertThat(row.sourceFileName())
                .isEqualTo(evaluatorCode + ".csv");

            assertThat(row.familyCode()).isNotBlank();
            assertThat(row.profileVersion())
                .isEqualTo(DATED_LIVE_PROFILE_VERSION);
            assertThat(row.profileBindingVersionId())
                .isEqualTo(row.currentVersionId())
                .isEqualTo(row.productionVersionId())
                .isEqualTo(row.datasetAnchorVersionId());
            assertThat(row.currentVersion())
                .isPositive()
                .isEqualTo(row.productionVersion())
                .isEqualTo(row.profileBindingVersion());
            assertThat(row.profileBindingExact()).isEqualTo("t");
            assertThat(row.contentDigest()).hasSize(64);
            assertThat(row.promptDigest()).hasSize(64);
            assertThat(row.datasetStatus()).isEqualTo("DRAFT");
            assertThat(row.datasetAggregateRevision()).isOne();
            assertThat(row.sourceCutoffAt()).isEmpty();
            assertThat(row.blockers())
                .contains("FIVE_DISTINCT_HUMANS_REQUIRED")
                .contains("SOURCE_NOT_PROVIDED")
                .contains("REGISTRY_NOT_FROZEN")
                .doesNotContain("PROFILE_EVALUATOR_VERSION_DRIFT")
                .doesNotContain("GOLDEN_QUALITY_POLICY_MISSING");
            assertThat(row.publishedPolicyVersion()).isPositive();
        }

        int liveRowCount = rows.size();
        assertThat(programIds).containsOnly(DATED_LIVE_PROGRAM_ID);
        assertThat(datasetIds).hasSize(liveRowCount);
        assertThat(evaluatorPlanIds).hasSize(liveRowCount);
        assertThat(evaluatorCodes).hasSize(liveRowCount);
        assertThat(datasetAnchorVersionIds).hasSize(liveRowCount);
        assertThat(currentVersionIds).hasSize(liveRowCount);
        assertThat(productionVersionIds).hasSize(liveRowCount);
        assertThat(profileBindingVersionIds).hasSize(liveRowCount);
        assertThat(publishedPolicyIds).hasSize(liveRowCount);
        assertThat(sourceFileNames).hasSize(liveRowCount);
    }

    private static List<InputManifestRow> inMemoryManifest() {
        List<InputManifestRow> rows = new ArrayList<>();
        for (int index = 0; index < DATED_LIVE_EVALUATOR_COUNT; index++) {
            long version = index + 1L;
            UUID versionId = uuid("version", index);
            String evaluatorCode = "EVALUATOR_" + String.format(
                "%02d", index + 1
            );
            rows.add(new InputManifestRow(
                DATED_LIVE_PROGRAM_ID,
                uuid("dataset", index),
                uuid("plan", index),
                versionId,
                1L,
                evaluatorCode,
                "FAMILY_" + ((index % 5) + 1),
                version,
                versionId,
                version,
                versionId,
                DATED_LIVE_PROFILE_VERSION,
                version,
                versionId,
                "t",
                String.format("%064d", index + 1),
                "b".repeat(64),
                version,
                uuid("policy", index),
                evaluatorCode + ".csv",
                "DRAFT",
                "",
                BLOCKERS
            ));
        }
        return rows;
    }

    private static UUID uuid(String prefix, int index) {
        return UUID.nameUUIDFromBytes(
            (prefix + ":" + index).getBytes(StandardCharsets.UTF_8)
        );
    }

    private record InputManifestRow(
        UUID programId,
        UUID goldenDatasetId,
        UUID evaluatorPlanId,
        UUID datasetAnchorVersionId,
        long datasetAggregateRevision,
        String evaluatorCode,
        String familyCode,
        long currentVersion,
        UUID currentVersionId,
        long productionVersion,
        UUID productionVersionId,
        String profileVersion,
        long profileBindingVersion,
        UUID profileBindingVersionId,
        String profileBindingExact,
        String contentDigest,
        String promptDigest,
        long publishedPolicyVersion,
        UUID publishedPolicyId,
        String sourceFileName,
        String datasetStatus,
        String sourceCutoffAt,
        String blockers
    ) {
    }
}
