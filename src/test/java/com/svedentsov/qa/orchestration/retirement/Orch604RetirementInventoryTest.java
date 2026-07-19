package com.svedentsov.qa.orchestration.retirement;

import com.svedentsov.qa.orchestration.config.OrchestrationFeatureFlagLifecycle;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static com.svedentsov.qa.orchestration.retirement.Orch604RetirementContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Orch604RetirementInventoryTest {

    private static final Set<String> SWITCH_PROPERTY_SOURCES = Set.of(
        "src/main/java/com/svedentsov/qa/orchestration/config/AgentWorkflowProperties.java",
        "src/main/java/com/svedentsov/qa/orchestration/runtime/postrun/PostRunReviewProperties.java",
        "src/main/java/com/svedentsov/qa/orchestration/runtime/learning/AgentLearningProperties.java",
        "src/main/java/com/svedentsov/qa/orchestration/doctor/AgentDoctorProperties.java",
        "src/main/java/com/svedentsov/qa/orchestration/memory/AgentExperienceMemoryProperties.java",
        "src/main/java/com/svedentsov/qa/orchestration/skillcurator/AgentSkillCuratorProperties.java",
        "src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion/worker/"
            + "SourceIngestionWorkerProperties.java",
        "src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion/backfill/"
            + "LegacySourceBackfillProperties.java");
    private static final Pattern BOOLEAN_FIELD = Pattern.compile(
        "\\bprivate\\s+boolean\\s+([A-Za-z][A-Za-z0-9]*)\\b");

    @Test
    void everyLifecycleFlagIsBoundToOwnerReplacementAndSource() {
        RetirementCatalog catalog = Orch604RetirementInventory.current();
        Map<String, RetirementAsset> flags = catalog.assets().stream()
            .filter(asset -> asset.kind() == AssetKind.FEATURE_FLAG)
            .collect(Collectors.toMap(asset -> asset.id().substring("flag.".length()), asset -> asset));

        assertEquals(OrchestrationFeatureFlagLifecycle.catalog().keySet(), flags.keySet());
        OrchestrationFeatureFlagLifecycle.catalog().forEach((key, lifecycle) -> {
            RetirementAsset asset = flags.get(key);
            assertEquals(lifecycle.owner(), asset.owner());
            assertEquals(lifecycle.replacement(), asset.replacement());
            assertEquals(Set.of(lifecycle.sourcePath()), asset.sourcePaths());
            assertTrue(asset.referenceTokens().contains(lifecycle.propertyPath()));
            assertEquals(lifecycle.backfillProofRequired(), asset.requiresBackfillProof());
        });
    }

    @Test
    void everyValidatedBooleanSwitchIsClassifiedAsTransitionalOrPermanent() throws IOException {
        Set<String> declared = new HashSet<>();
        for (String source : SWITCH_PROPERTY_SOURCES) {
            for (String line : Files.readAllLines(Path.of(source))) {
                var matcher = BOOLEAN_FIELD.matcher(line);
                if (matcher.find()) {
                    declared.add(source + "#" + matcher.group(1));
                }
            }
        }
        Set<String> classified = OrchestrationFeatureFlagLifecycle.switchClassifications().values()
            .stream()
            .map(value -> value.sourcePath() + "#" + value.fieldName())
            .collect(Collectors.toUnmodifiableSet());

        assertEquals(declared, classified);
        assertEquals(60, classified.size());
        assertEquals(20, OrchestrationFeatureFlagLifecycle.switchClassifications().values().stream()
            .filter(value -> value.disposition()
                == OrchestrationFeatureFlagLifecycle.SwitchDisposition.TRANSITIONAL)
            .count());
        assertEquals(40, OrchestrationFeatureFlagLifecycle.switchClassifications().values().stream()
            .filter(value -> value.disposition()
                == OrchestrationFeatureFlagLifecycle.SwitchDisposition.PERMANENT_POLICY)
            .count());
    }

    @Test
    void everySourceBackfillJavaItemHasAnExplicitInventoryEntry() throws IOException {
        RetirementCatalog catalog = Orch604RetirementInventory.current();
        Set<String> inventoried = catalog.assets().stream()
            .filter(asset -> asset.kind() == AssetKind.SOURCE_BACKFILL_ITEM)
            .flatMap(asset -> asset.sourcePaths().stream())
            .collect(Collectors.toUnmodifiableSet());

        Path implementation = Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion/backfill");
        Set<String> expected;
        try (var paths = Files.walk(implementation)) {
            expected = paths.filter(Files::isRegularFile)
                .filter(path -> path.getFileName().toString().endsWith(".java"))
                .map(path -> normalize(path.toString()))
                .collect(Collectors.toSet());
        }
        Path boundary = Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion");
        try (var paths = Files.list(boundary)) {
            paths.filter(Files::isRegularFile)
                .filter(path -> path.getFileName().toString().matches(
                    "(?:LegacySourceBackfill|SourceBackfill).+\\.java"))
                .map(path -> normalize(path.toString()))
                .forEach(expected::add);
        }
        expected.add(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/api/LegacySourceBackfillAdminController.java");

        assertEquals(expected, inventoried);
    }

    @Test
    void catalogContainsExplicitSchemaAndHelperInventoryAndValidManifest() {
        RetirementCatalog catalog = Orch604RetirementInventory.current();
        Map<AssetKind, Long> counts = catalog.assets().stream()
            .collect(Collectors.groupingBy(RetirementAsset::kind, Collectors.counting()));

        assertEquals(20L, counts.get(AssetKind.FEATURE_FLAG));
        assertEquals(5L, counts.get(AssetKind.LEGACY_SCHEMA));
        assertEquals(7L, counts.get(AssetKind.LEGACY_HELPER));
        assertEquals(26L, counts.get(AssetKind.SOURCE_BACKFILL_ITEM));
        assertEquals(CatalogCompleteness.COMPLETE, catalog.completeness());
        assertTrue(catalog.blockers().isEmpty());
        assertEquals(catalog.manifestHash(), new Orch604RetirementHashing().catalogManifest(
            catalog.version(), catalog.completeness(), catalog.blockers(),
            catalog.requiredScanRoots(), catalog.assets()));

        catalog.assets().forEach(asset -> {
            assertFalse(asset.owner().isBlank());
            assertFalse(asset.replacement().isBlank());
            assertFalse(asset.exitCondition().isBlank());
            asset.sourcePaths().forEach(path -> assertTrue(Files.exists(Path.of(path)),
                () -> "Missing inventory source path: " + path));
        });
    }

    private String normalize(String path) {
        return path.replace('\\', '/');
    }
}
