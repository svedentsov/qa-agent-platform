package com.svedentsov.qa.orchestration.retirement;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.retirement.LegacyRetirementContracts.ProbeStatus;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LegacyRuntimeProbeCatalogTest {

    @Test
    void everyConnectedRuntimeEntryHasOneExecutableExactBinding() throws Exception {
        LegacyRetirementContracts.RegistrySnapshot registry = LegacyEntrypointRegistry.current();
        LegacyRuntimeProbeCatalog catalog = LegacyRuntimeProbeCatalog.current();
        Set<String> runtimeIds = registry.entries().stream()
            .filter(LegacyRetirementContracts.LegacyEntrypoint::requiresTraffic)
            .map(LegacyRetirementContracts.LegacyEntrypoint::id)
            .collect(java.util.stream.Collectors.toUnmodifiableSet());

        assertEquals(runtimeIds, catalog.entrypointIds());
        for (LegacyRuntimeProbeCatalog.ProbeBinding binding : catalog.bindings()) {
            LegacyRetirementContracts.LegacyEntrypoint entry = registry.requireEntry(
                binding.entrypointId());
            assertEquals(ProbeStatus.CONNECTED, entry.probeStatus());
            assertEquals(Set.of(binding.probeId()), entry.requiredProbeIds());
            if (binding.mechanism()
                == LegacyRuntimeProbeCatalog.ProbeMechanism.SPRING_AOP) {
                Class<?> targetType = Class.forName(binding.targetTypeName());
                for (LegacyRuntimeProbeCatalog.JavaMethodRule rule : binding.javaMethodRules()) {
                    Method matched = Arrays.stream(targetType.getMethods())
                        .filter(rule::matches)
                        .findFirst()
                        .orElseThrow(() -> new AssertionError(
                            "Missing bound method " + binding.targetTypeName()
                                + "#" + rule.methodName()));
                    assertEquals(binding,
                        catalog.matchJava(targetType, matched).orElseThrow());
                }
            }
        }
    }

    @Test
    void httpBindingsMatchOnlyTheRealLegacyTransport() {
        LegacyRuntimeProbeCatalog catalog = LegacyRuntimeProbeCatalog.current();

        assertEquals("legacy.http.universal.ask", catalog.matchHttp(
            "POST", "/api/v1/orchestrator/ask", ignored -> null)
            .orElseThrow().entrypointId());
        assertEquals("legacy.http.universal.stream", catalog.matchHttp(
            "POST", "/api/v1/orchestrator/ask-stream",
            name -> "X-Assistant-Event-Version".equalsIgnoreCase(name) ? "legacy" : null)
            .orElseThrow().entrypointId());
        assertFalse(catalog.matchHttp(
            "POST", "/api/v1/orchestrator/ask-stream", ignored -> "1").isPresent());
        assertFalse(catalog.matchHttp(
            "GET", "/api/v1/orchestrator/ask", ignored -> null).isPresent());
        assertTrue(catalog.bindings().stream()
            .filter(binding -> binding.mechanism()
                == LegacyRuntimeProbeCatalog.ProbeMechanism.HTTP_FILTER)
            .allMatch(binding -> !binding.httpRule().path().isBlank()));
    }

    @Test
    void contextPacketBindingExcludesCurrentApprovalContracts() throws Exception {
        LegacyRuntimeProbeCatalog catalog = LegacyRuntimeProbeCatalog.current();

        Method legacyIssuer = AgentContextPacketService.class.getMethod(
            "issueForApproval", AgentRuntimeDecision.class, AgentRuntimeState.class, UUID.class);
        Method currentIssuer = AgentContextPacketService.class.getMethod(
            "issueForApproval", AgentRuntimeDecision.class, AgentRuntimeState.class,
            UUID.class, UUID.class, String.class);
        Method legacyVerifier = AgentContextPacketService.class.getMethod(
            "verifyApproval", Object.class, AgentRuntimeDecision.class,
            UUID.class, UUID.class, String.class, String.class);
        Method currentVerifier = AgentContextPacketService.class.getMethod(
            "verifyApproval", Object.class, AgentRuntimeDecision.class,
            UUID.class, UUID.class, String.class, String.class, UUID.class);

        assertEquals("legacy.runtime.context-packet-readers",
            catalog.matchJava(AgentContextPacketService.class, legacyIssuer)
                .orElseThrow().entrypointId());
        assertEquals("legacy.runtime.context-packet-readers",
            catalog.matchJava(AgentContextPacketService.class, legacyVerifier)
                .orElseThrow().entrypointId());
        assertFalse(catalog.matchJava(AgentContextPacketService.class, currentIssuer).isPresent());
        assertFalse(catalog.matchJava(AgentContextPacketService.class, currentVerifier).isPresent());
    }

    @Test
    void everyRequiredObservationComponentIsARealSpringBean() throws Exception {
        assertTrue(LegacyHttpTrafficObservationFilter.class.isAnnotationPresent(Component.class));
        assertTrue(LegacyJavaTrafficObservationAdvisor.class.isAnnotationPresent(Component.class));
        assertTrue(LegacyFinalAdapterObservationPostProcessor.class
            .isAnnotationPresent(Component.class));
        assertTrue(LegacyProbeWiringVerifier.class.isAnnotationPresent(Component.class));
        assertTrue(LegacyProbeCoverageScheduler.class.isAnnotationPresent(Component.class));
        assertTrue(LegacyProbeCoverageScheduler.class
            .getMethod("persistCoverageIntervals")
            .isAnnotationPresent(Scheduled.class));
    }
}
