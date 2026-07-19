package com.svedentsov.qa.orchestration.retirement;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static com.svedentsov.qa.orchestration.retirement.LegacyRetirementContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LegacyConsumerInventoryScannerTest {

    @Test
    void currentTreeHasKnownConsumersAndNoUnregisteredCompatibilityMarker() {
        RegistrySnapshot registry = LegacyEntrypointRegistry.current();
        ConsumerInventorySnapshot inventory = new LegacyConsumerInventoryScanner().scan(
            Path.of("."),
            registry,
            "working-tree",
            Instant.parse("2026-07-11T12:00:00Z"));
        assertEquals(InventoryStatus.COMPLETE, inventory.status());
        assertTrue(inventory.scanErrors().isEmpty());
        assertTrue(inventory.unregisteredLegacySymbols().isEmpty(),
            () -> "Unregistered legacy markers: " + inventory.unregisteredLegacySymbols());
        assertTrue(inventory.coveredEntrypointIds().containsAll(registry.orch603EntrypointIds()));
        assertFalse(inventory.consumers().isEmpty());
        assertTrue(inventory.hasConsumers("legacy.contract.universal-dto"));
        assertFalse(inventory.hasConsumers("legacy.constructor.capability-execution-engine"));
    }

    @Test
    void missingDeclarationMakesInventoryIncompleteAndEntryUncovered() {
        RegistrySnapshot registry = registryWithDeclarationPath(
            "src/main/java/com/svedentsov/qa/orchestration/MissingLegacyService.java");
        LegacyEntrypoint original = registry.requireEntry("legacy.contract.universal-dto");

        ConsumerInventorySnapshot inventory = new LegacyConsumerInventoryScanner().scan(
            Path.of("."),
            registry,
            "working-tree",
            Instant.parse("2026-07-11T12:00:00Z"));

        assertEquals(InventoryStatus.INCOMPLETE, inventory.status());
        assertFalse(inventory.coveredEntrypointIds().contains(original.id()));
        assertTrue(inventory.scanErrors().stream().anyMatch(error ->
            error.contains("Missing declaration for " + original.id())));
    }

    @Test
    void normalizedDeclarationMustRemainInsideRequestedScanRoot() {
        RegistrySnapshot registry = registryWithDeclarationPath(
            "src/main/java/../../../AGENTS.md");
        LegacyEntrypoint original = registry.requireEntry("legacy.contract.universal-dto");

        ConsumerInventorySnapshot inventory = new LegacyConsumerInventoryScanner().scan(
            Path.of("."),
            registry,
            "working-tree",
            Instant.parse("2026-07-11T12:00:00Z"));

        assertEquals(InventoryStatus.INCOMPLETE, inventory.status());
        assertFalse(inventory.coveredEntrypointIds().contains(original.id()));
        assertTrue(inventory.scanErrors().stream().anyMatch(error ->
            error.contains("Declaration outside requested scan roots for " + original.id())));
    }

    private RegistrySnapshot registryWithDeclarationPath(String declarationPath) {
        RegistrySnapshot current = LegacyEntrypointRegistry.current();
        LegacyEntrypoint original = current.requireEntry("legacy.contract.universal-dto");
        LegacyEntrypoint altered = new LegacyEntrypoint(
            original.id(),
            original.kind(),
            original.stage(),
            original.symbol(),
            original.routeOrSignature(),
            original.replacement(),
            original.evidenceRequirement(),
            original.probeStatus(),
            original.requiredProbeIds(),
            Set.of(declarationPath),
            original.consumerTokens(),
            original.frameworkWired(),
            original.owner());
        List<LegacyEntrypoint> entries = new ArrayList<>(current.entries());
        entries.set(entries.indexOf(original), altered);
        LegacyRetirementHashing hashing = new LegacyRetirementHashing();
        String manifestHash = hashing.registryManifest(
            current.version(), current.completeness(), current.blockers(),
            current.requiredScanRoots(), entries);
        return new RegistrySnapshot(
            current.version(), manifestHash, current.completeness(), current.blockers(),
            current.requiredScanRoots(), entries, current.createdAt());
    }
}
