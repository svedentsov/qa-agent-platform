package com.svedentsov.qa.orchestration.runtime.workspace;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

@SuppressWarnings("deprecation")
class AgentTaskWorkspaceRouteCatalogTest {

    private final AgentTaskWorkspaceRouteCatalog catalog = new AgentTaskWorkspaceRouteCatalog();

    @ParameterizedTest(name = "{0}")
    @MethodSource("legacyRoutes")
    void describesEveryLegacyRoute(String routeKey, AgentRuntimeTaskDomain domain) {
        AgentRuntimeIntentClassification intent = new AgentRuntimeIntentClassification(
            AgentRuntimeIntentType.ROUTE_REQUIRED, domain, "HIGH", routeKey, "test reason"
        );

        AgentTaskWorkspaceRouteDescriptor descriptor = catalog.describe(intent, null);

        assertThat(descriptor.title()).isNotBlank();
        assertThat(descriptor.summary()).isNotBlank();
        assertThat(descriptor.confidence()).isBetween(0.8, 1.0);
        assertThat(descriptor.steps()).isNotEmpty();
        assertThat(descriptor.steps()).allSatisfy(step -> {
            assertThat(step.stepId()).isNotBlank();
            assertThat(step.agentId()).isNotBlank();
            assertThat(step.displayName()).isNotBlank();
            assertThat(step.reason()).isNotBlank();
            assertThat(step.expectedArtifacts()).isNotEmpty();
            assertThat(step.requiredChecks()).isNotEmpty();
        });
        assertThat(descriptor.steps()).extracting(RouteStepSpec::stepId)
            .doesNotHaveDuplicates();
        assertThat(descriptor.alternatives()).isNotEmpty();
        assertThat(descriptor.outcome().resultItems()).isNotEmpty();
        assertThat(descriptor.outcome().safetyNotice()).isNotBlank();
        assertThat(descriptor.outcome().evidenceRequirements()).isNotEmpty();
    }

    @Test
    void nullIntentUsesDirectAnswerFallbackAndDefaultAgents() {
        AgentTaskWorkspaceRouteDescriptor descriptor = catalog.describe(null, null);

        assertThat(descriptor.confidence()).isEqualTo(0.64);
        assertThat(descriptor.steps()).extracting(RouteStepSpec::agentId)
            .containsExactly("autonomous-developer", "test-quality-gate");
        assertThat(descriptor.alternatives()).hasSize(1);
    }

    @Test
    void defaultRouteUsesFrozenProfileAndFindsExplicitGate() {
        AgentTaskRuntimeProfileSnapshot profile = profile(List.of(
            "custom-orchestrator", "worker", "policy-guardian", "last-agent"
        ));

        AgentTaskWorkspaceRouteDescriptor descriptor = catalog.describe(generalIntent(), profile);

        assertThat(descriptor.confidence()).isEqualTo(0.82);
        assertThat(descriptor.steps()).extracting(RouteStepSpec::agentId)
            .containsExactly("custom-orchestrator", "policy-guardian");
    }

    @Test
    void defaultRouteUsesLastProfileAgentWhenNoGateExists() {
        AgentTaskWorkspaceRouteDescriptor descriptor = catalog.describe(
            generalIntent(), profile(List.of("custom-orchestrator", "worker", "reviewer"))
        );

        assertThat(descriptor.steps()).extracting(RouteStepSpec::agentId)
            .containsExactly("custom-orchestrator", "reviewer");
    }

    @Test
    void emptyProfileFallsBackToSafeDefaultAgents() {
        AgentTaskWorkspaceRouteDescriptor descriptor = catalog.describe(generalIntent(), profile(List.of()));

        assertThat(descriptor.steps()).extracting(RouteStepSpec::agentId)
            .containsExactly("autonomous-developer", "test-quality-gate");
    }

    private AgentRuntimeIntentClassification generalIntent() {
        return new AgentRuntimeIntentClassification(
            AgentRuntimeIntentType.ROUTE_REQUIRED,
            AgentRuntimeTaskDomain.GENERAL,
            "MEDIUM",
            "GENERAL_TASK",
            "general action"
        );
    }

    private AgentTaskRuntimeProfileSnapshot profile(List<String> agents) {
        return new AgentTaskRuntimeProfileSnapshot(
            "TEST", "fingerprint", "test", "Test", agents, List.of(),
            Map.of(), Map.of(), Map.of(), Map.of()
        );
    }

    private static Stream<Arguments> legacyRoutes() {
        return Stream.of(
            route("UNIT_TESTS", AgentRuntimeTaskDomain.CODE),
            route("CODE_GENERATION", AgentRuntimeTaskDomain.CODE),
            route("UI_UX_AUDIT", AgentRuntimeTaskDomain.QA_ANALYTICS),
            route("BUG_TRIAGE", AgentRuntimeTaskDomain.QA_ANALYTICS),
            route("ARCHITECTURE_HEALTH", AgentRuntimeTaskDomain.QA_ANALYTICS),
            route("TEST_DATA_OPERATIONS", AgentRuntimeTaskDomain.QA_ANALYTICS),
            route("PORTFOLIO_STRATEGY", AgentRuntimeTaskDomain.QA_ANALYTICS),
            route("SECURITY_COMPLIANCE", AgentRuntimeTaskDomain.SECURITY),
            route("SECURITY_RBAC", AgentRuntimeTaskDomain.SECURITY),
            route("TEST_CASE_CREATION", AgentRuntimeTaskDomain.TMS),
            route("TEST_CASE_RECOMMENDATIONS", AgentRuntimeTaskDomain.TMS),
            route("TEST_CASE_BULK", AgentRuntimeTaskDomain.TMS),
            route("TEST_CASE_IMPACT", AgentRuntimeTaskDomain.TMS),
            route("TEST_CASE_INTEGRATION", AgentRuntimeTaskDomain.TMS),
            route("TEST_CASE_CICD", AgentRuntimeTaskDomain.TMS),
            route("TEST_CASE_PROJECT_HEALTH", AgentRuntimeTaskDomain.TMS),
            route("TEST_CASE_FULL", AgentRuntimeTaskDomain.TMS),
            route("TEST_CASES", AgentRuntimeTaskDomain.TMS)
        );
    }

    private static Arguments route(String key, AgentRuntimeTaskDomain domain) {
        return Arguments.of(key, domain);
    }
}
