package com.svedentsov.qa.orchestration.retirement;

import org.junit.jupiter.api.Test;

import static com.svedentsov.qa.orchestration.retirement.LegacyRetirementContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LegacyEntrypointRegistryTest {

    @Test
    void currentCatalogIsCompleteAndConnectsEveryRuntimeProbe() {
        RegistrySnapshot registry = LegacyEntrypointRegistry.current();

        assertEquals(RegistryCompleteness.COMPLETE, registry.completeness());
        assertTrue(registry.blockers().isEmpty());
        assertEquals(8, registry.entries().size());
        assertEquals(4, registry.entries().stream()
            .filter(LegacyEntrypoint::requiresTraffic)
            .count());
        assertTrue(registry.entries().stream()
            .filter(LegacyEntrypoint::requiresTraffic)
            .allMatch(entry -> entry.probeStatus() == ProbeStatus.CONNECTED
                && entry.requiredProbeIds().size() == 1));
        assertTrue(registry.entries().stream()
            .filter(entry -> !entry.requiresTraffic())
            .allMatch(entry -> entry.probeStatus() == ProbeStatus.NOT_REQUIRED
                && entry.requiredProbeIds().isEmpty()));
        assertFalse(registry.orch603EntrypointIds().isEmpty());
    }

    @Test
    void manifestHashCoversEveryEntryAndRequiredScanRoot() {
        RegistrySnapshot registry = LegacyEntrypointRegistry.current();
        String calculated = new LegacyRetirementHashing().registryManifest(
            registry.version(), registry.completeness(), registry.blockers(),
            registry.requiredScanRoots(), registry.entries());

        assertEquals(registry.manifestHash(), calculated);
        assertEquals(registry.entries().size(), registry.entries().stream()
            .map(LegacyEntrypoint::id).distinct().count());
        assertTrue(registry.orch603EntrypointIds().contains("legacy.http.universal.stream"));
        assertFalse(registry.orch603EntrypointIds().contains("legacy.handler.agent-workflow"));
        assertFalse(registry.orch603EntrypointIds().contains(
            "legacy.constructor.capability-execution-engine"));
        assertFalse(registry.orch603EntrypointIds().contains(
            "legacy.support.capability-execution"));
        assertFalse(registry.entries().stream().anyMatch(entry ->
            entry.id().equals("legacy.support.command-grammar")));
        assertFalse(registry.entries().stream().anyMatch(entry ->
            entry.id().equals("legacy.support.decision-rules")));
        assertEquals(RetirementStage.ORCH_604,
            registry.requireEntry("legacy.source-backfill-program").stage());
    }
}
