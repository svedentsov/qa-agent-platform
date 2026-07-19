package com.svedentsov.qa.orchestration.runtime.workspace.route;

import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRouteRole;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkspaceRouteStartupValidatorTest {
    private final WorkspaceRouteDefinitionValidator validator = new WorkspaceRouteDefinitionValidator();
    private final WorkspaceRouteCatalog catalog = new WorkspaceRouteCatalog();

    @Test
    void acceptsExactlyOneValidProviderForEveryJourney() {
        assertThatCode(() -> new WorkspaceRouteStartupValidator(catalog, validator).afterPropertiesSet())
            .doesNotThrowAnyException();
    }

    @Test
    void rejectsDuplicateJourneyProvider() {
        List<WorkspaceRouteProvider> providers = new ArrayList<>(catalog.providers());
        providers.add(new RequirementsToTestsRouteProvider());

        assertReason("DUPLICATE_JOURNEY_PROVIDER", () -> validator.validateCatalog(providers));
    }

    @Test
    void rejectsUnknownParent() {
        RouteDefinition base = catalog.required(WorkspaceJourney.J1_REQUIREMENTS_TO_TESTS);
        RouteStepDefinition first = base.steps().getFirst();
        RouteStepDefinition broken = new RouteStepDefinition(
            first.stepId(), "missing-parent", first.agentId(), first.role(), first.displayName(), first.reasonRu(),
            first.requiredCapabilities(), first.producedEvidence()
        );
        List<RouteStepDefinition> steps = new ArrayList<>(base.steps());
        steps.set(0, broken);

        assertReason("UNKNOWN_ROUTE_PARENT", () -> validator.validateDefinition(copy(base, steps, base.definitionVersion())));
    }

    @Test
    void rejectsCycle() {
        RouteDefinition base = catalog.required(WorkspaceJourney.J1_REQUIREMENTS_TO_TESTS);
        RouteStepDefinition first = base.steps().get(0);
        RouteStepDefinition second = base.steps().get(1);
        List<RouteStepDefinition> steps = new ArrayList<>(base.steps());
        steps.set(0, withParent(first, second.stepId()));
        steps.set(1, withParent(second, first.stepId()));

        assertReason("ROUTE_CYCLE", () -> validator.validateDefinition(copy(base, steps, base.definitionVersion())));
    }

    @Test
    void rejectsUnknownCapabilityAndKnownCapabilityWithWrongVersion() {
        RouteDefinition base = catalog.required(WorkspaceJourney.J1_REQUIREMENTS_TO_TESTS);
        RouteStepDefinition first = base.steps().getFirst();
        RequiredCapability unknown = new RequiredCapability("qa.unknown", 1, AgentCapabilityType.SYSTEM_AGENT, false, false);
        RequiredCapability wrongVersion = new RequiredCapability(
            WorkspaceRouteCapabilities.REQUIREMENT_ANALYSIS.id(),
            2,
            WorkspaceRouteCapabilities.REQUIREMENT_ANALYSIS.type(),
            false,
            false
        );

        assertReason("UNKNOWN_ROUTE_CAPABILITY", () -> validator.validateDefinition(
            replaceCapability(base, first, unknown)
        ));
        assertReason("ROUTE_CAPABILITY_VERSION_MISMATCH", () -> validator.validateDefinition(
            replaceCapability(base, first, wrongVersion)
        ));
    }

    @Test
    void rejectsDuplicateStepId() {
        RouteDefinition base = catalog.required(WorkspaceJourney.J1_REQUIREMENTS_TO_TESTS);
        List<RouteStepDefinition> steps = new ArrayList<>(base.steps());
        RouteStepDefinition second = steps.get(1);
        steps.set(1, new RouteStepDefinition(
            steps.getFirst().stepId(), second.parentStepId(), second.agentId(), AgentTaskWorkspaceRouteRole.WORKER,
            second.displayName(), second.reasonRu(), second.requiredCapabilities(), second.producedEvidence()
        ));

        assertReason("DUPLICATE_ROUTE_STEP", () -> validator.validateDefinition(copy(base, steps, base.definitionVersion())));
    }

    private RouteDefinition replaceCapability(
        RouteDefinition base,
        RouteStepDefinition first,
        RequiredCapability capability
    ) {
        List<RouteStepDefinition> steps = new ArrayList<>(base.steps());
        steps.set(0, new RouteStepDefinition(
            first.stepId(), first.parentStepId(), first.agentId(), first.role(), first.displayName(), first.reasonRu(),
            List.of(capability), first.producedEvidence()
        ));
        return copy(base, steps, base.definitionVersion());
    }

    private RouteStepDefinition withParent(RouteStepDefinition source, String parent) {
        return new RouteStepDefinition(
            source.stepId(), parent, source.agentId(), source.role(), source.displayName(), source.reasonRu(),
            source.requiredCapabilities(), source.producedEvidence()
        );
    }

    private RouteDefinition copy(RouteDefinition base, List<RouteStepDefinition> steps, int definitionVersion) {
        return new RouteDefinition(
            base.schemaVersion(), base.definitionId(), definitionVersion, base.journey(), base.title(), base.summary(),
            base.confidence(), steps, base.completionGate(), base.alternatives(), base.outcome()
        );
    }

    private void assertReason(String reasonCode, Runnable action) {
        assertThatThrownBy(action::run)
            .isInstanceOf(WorkspaceRouteValidationException.class)
            .satisfies(error -> org.assertj.core.api.Assertions.assertThat(
                ((WorkspaceRouteValidationException) error).reasonCode()
            ).isEqualTo(reasonCode));
    }
}
