package com.svedentsov.qa.orchestration.runtime.workspace.route;

import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkspaceRouteContractGoldenTest {
    private static final Map<WorkspaceJourney, String> EXPECTED_HASHES = new EnumMap<>(Map.of(
        WorkspaceJourney.J1_REQUIREMENTS_TO_TESTS, "ddef7396ccd6b5a6cee036796ca9a38060524c0bbd5dd71e4c78cb77804e5fab",
        WorkspaceJourney.J2_IMPACT_REGRESSION, "fd550a1600d28f36084985f76fdf59ef1393aebc62f42041b029e2406825a5f2",
        WorkspaceJourney.J3_FAILURE_TRIAGE, "7c2ae382bb37cbbe6726ca3ceb759871ea543daa55a07aba7a193125d24bd8ee",
        WorkspaceJourney.J4_EXPLORATORY_UI, "f939af9862f49f5c2fc81b8f8c9e74ae4385ba8af3b69ac0bc10cbed97b87005",
        WorkspaceJourney.J5_SECURITY_REVIEW, "1b0794ed52155397c3bd07e2117ee63a837700da5717c24b3e9457ba78d57376",
        WorkspaceJourney.J6_TEST_DATA, "85634d84eb48f13c2e447817364601d83f4714d2c4485c5c01f02af5298fa5de",
        WorkspaceJourney.J7_RELEASE_GATE, "0965bd6e358175c2c60f260d92b0986dfb8d45f1d42f6e37afa2637e9fe5ec51"
    ));

    private final WorkspaceRouteCatalog catalog = new WorkspaceRouteCatalog();
    private final WorkspaceRouteDefinitionValidator validator = new WorkspaceRouteDefinitionValidator();
    private final RouteDefinitionHasher hasher = new RouteDefinitionHasher();

    @Test
    void definitionsMatchReviewedGoldenHashes() {
        assertThat(catalog.definitions()).hasSize(7);
        for (WorkspaceJourney journey : WorkspaceJourney.values()) {
            RouteDefinition definition = catalog.required(journey);
            assertThat(definition.schemaVersion()).isEqualTo(1);
            int expectedVersion = journey == WorkspaceJourney.J6_TEST_DATA ? 2 : 1;
            assertThat(definition.definitionVersion()).isEqualTo(expectedVersion);
            assertThat(definition.definitionId()).startsWith("workspace." + journey.id().toLowerCase() + ".");
            assertThat(hasher.hash(definition)).isEqualTo(EXPECTED_HASHES.get(journey));
        }
    }

    @Test
    void everyCapabilityHasStableIdAndVersion() {
        assertThat(WorkspaceRouteCapabilities.all())
            .allSatisfy(capability -> {
                assertThat(capability.id()).matches("qa\\.[a-z0-9.-]+");
                assertThat(capability.version()).isEqualTo(1);
                assertThat(capability.versionedId()).endsWith("@1");
            });
    }

    @Test
    void definitionVersionChangeChangesHashAndInvalidatesFrozenSnapshot() {
        RouteDefinition current = catalog.required(WorkspaceJourney.J7_RELEASE_GATE);
        RouteDefinitionSnapshot snapshot = RouteDefinitionSnapshot.verified(current, hasher);
        RouteDefinition next = new RouteDefinition(
            current.schemaVersion(), current.definitionId(), current.definitionVersion() + 1,
            current.journey(), current.title(), current.summary(), current.confidence(), current.steps(),
            current.completionGate(), current.alternatives(), current.outcome()
        );

        assertThat(hasher.hash(next)).isNotEqualTo(snapshot.definitionHash());
        assertThatThrownBy(() -> validator.validateForExecution(snapshot, next, hasher))
            .isInstanceOf(WorkspaceRouteValidationException.class)
            .satisfies(error -> assertThat(((WorkspaceRouteValidationException) error).reasonCode())
                .isEqualTo("ROUTE_SNAPSHOT_MISMATCH"));
    }
}
