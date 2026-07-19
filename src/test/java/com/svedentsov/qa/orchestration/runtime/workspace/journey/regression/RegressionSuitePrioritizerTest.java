package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RegressionSuitePrioritizerTest {

    @Test
    void producesTheSameBoundedPlanForAnyInputOrder() {
        RegressionJourneyProperties properties = new RegressionJourneyProperties();
        properties.setMaximumSelectedTests(2);
        RegressionSuitePrioritizer prioritizer = new RegressionSuitePrioritizer(properties);
        DiffSnapshot diff = RegressionTestFixtures.diff(true);
        ChangeImpact impact = RegressionTestFixtures.impact(diff, true, false);
        AffectedTest direct = RegressionTestFixtures.test(
            "test:direct", RiskLevel.HIGH, Set.of(SelectionReason.DIRECT_FILE_MAPPING), true
        );
        AffectedTest contract = RegressionTestFixtures.test(
            "test:contract", RiskLevel.CRITICAL, Set.of(SelectionReason.CONTRACT_MAPPING), true
        );
        AffectedTest fallback = RegressionTestFixtures.test(
            "test:fallback", RiskLevel.MEDIUM, Set.of(SelectionReason.RISK_FALLBACK), true
        );

        RegressionPlan first = prioritizer.prioritize(
            diff,
            impact,
            RegressionTestFixtures.affected(diff, impact, List.of(direct, contract, fallback), List.of())
        );
        RegressionPlan second = prioritizer.prioritize(
            diff,
            impact,
            RegressionTestFixtures.affected(diff, impact, List.of(fallback, contract, direct), List.of())
        );

        assertThat(first.status()).isEqualTo(PlanStatus.READY);
        assertThat(first.selectedTests()).hasSize(2);
        assertThat(first.selectedTests().stream().map(PrioritizedTest::testId))
            .containsExactlyElementsOf(second.selectedTests().stream().map(PrioritizedTest::testId).toList())
            .contains("test:fallback");
        assertThat(first.planHash()).isEqualTo(second.planHash());
        assertThat(first.selectedTestSetHash()).isEqualTo(second.selectedTestSetHash());
        assertThat(first.selectedTests()).extracting(PrioritizedTest::rank).containsExactly(1, 2);
    }

    @Test
    void refusesToGuessWhenAnUnknownAreaHasNoFallbackTest() {
        RegressionSuitePrioritizer prioritizer = new RegressionSuitePrioritizer(new RegressionJourneyProperties());
        DiffSnapshot diff = RegressionTestFixtures.diff(true);
        ChangeImpact impact = RegressionTestFixtures.impact(diff, true, true);
        AffectedTest direct = RegressionTestFixtures.test(
            "test:direct", RiskLevel.HIGH, Set.of(SelectionReason.DIRECT_FILE_MAPPING), true
        );
        RegressionPlan plan = prioritizer.prioritize(
            diff,
            impact,
            RegressionTestFixtures.affected(diff, impact, List.of(direct), impact.unknownAreas())
        );

        assertThat(plan.status()).isEqualTo(PlanStatus.NOT_EVALUATED);
        assertThat(plan.reasonCode()).isEqualTo("UNKNOWN_AREA_WITHOUT_FALLBACK");
        assertThat(plan.selectedTests()).isEmpty();
    }

    @Test
    void marksPlanNotEvaluatedWhenOnlyOneOfTwoUnknownAreasIsCovered() {
        RegressionSuitePrioritizer prioritizer = new RegressionSuitePrioritizer(new RegressionJourneyProperties());
        DiffSnapshot diff = RegressionTestFixtures.diff(true);
        ChangeImpact impact = withUnknownAreas(
            RegressionTestFixtures.impact(diff, true, false),
            List.of(
                new UnknownArea("DYNAMIC_DISPATCH", "Dynamic dispatch", List.of(
                    "src/main/java/example/OrderService.java")),
                new UnknownArea("OPENAPI_EXTENSION", "Unknown OpenAPI extension", List.of(
                    "src/main/resources/openapi.yaml"))
            )
        );
        AffectedTest fallback = RegressionTestFixtures.test(
            "test:fallback",
            RiskLevel.HIGH,
            Set.of(SelectionReason.RISK_FALLBACK),
            List.of("DYNAMIC_DISPATCH"),
            true
        );

        RegressionPlan plan = prioritizer.prioritize(
            diff,
            impact,
            RegressionTestFixtures.affected(diff, impact, List.of(fallback), impact.unknownAreas())
        );

        assertThat(plan.status()).isEqualTo(PlanStatus.NOT_EVALUATED);
        assertThat(plan.reasonCode()).isEqualTo("UNKNOWN_AREA_WITHOUT_FALLBACK");
    }

    @Test
    void acceptsOneMandatoryTestExplicitlyCoveringBothUnknownAreas() {
        RegressionSuitePrioritizer prioritizer = new RegressionSuitePrioritizer(new RegressionJourneyProperties());
        DiffSnapshot diff = RegressionTestFixtures.diff(true);
        ChangeImpact impact = withUnknownAreas(
            RegressionTestFixtures.impact(diff, true, false),
            List.of(
                new UnknownArea("DYNAMIC_DISPATCH", "Dynamic dispatch", List.of(
                    "src/main/java/example/OrderService.java")),
                new UnknownArea("OPENAPI_EXTENSION", "Unknown OpenAPI extension", List.of(
                    "src/main/resources/openapi.yaml"))
            )
        );
        AffectedTest fallback = RegressionTestFixtures.test(
            "test:fallback",
            RiskLevel.HIGH,
            Set.of(SelectionReason.RISK_FALLBACK),
            List.of("OPENAPI_EXTENSION", "DYNAMIC_DISPATCH"),
            true
        );

        RegressionPlan plan = prioritizer.prioritize(
            diff,
            impact,
            RegressionTestFixtures.affected(diff, impact, List.of(fallback), impact.unknownAreas())
        );

        assertThat(plan.status()).isEqualTo(PlanStatus.READY);
        assertThat(plan.selectedTests()).singleElement().satisfies(selected -> {
            assertThat(selected.testId()).isEqualTo("test:fallback");
            assertThat(selected.mandatory()).isTrue();
        });
    }

    @Test
    void rejectsEmptyDuplicateAndForeignUnknownAreaCodes() {
        assertThatThrownBy(() -> RegressionTestFixtures.test(
            "test:empty", RiskLevel.HIGH, Set.of(SelectionReason.RISK_FALLBACK),
            List.of(""), true
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RegressionTestFixtures.test(
            "test:duplicate", RiskLevel.HIGH, Set.of(SelectionReason.RISK_FALLBACK),
            List.of("DYNAMIC_DISPATCH", "DYNAMIC_DISPATCH"), true
        )).isInstanceOf(IllegalArgumentException.class);

        RegressionSuitePrioritizer prioritizer = new RegressionSuitePrioritizer(new RegressionJourneyProperties());
        DiffSnapshot diff = RegressionTestFixtures.diff(true);
        ChangeImpact impact = RegressionTestFixtures.impact(diff, true, true);
        AffectedTest foreign = RegressionTestFixtures.test(
            "test:foreign", RiskLevel.HIGH, Set.of(SelectionReason.RISK_FALLBACK),
            List.of("FOREIGN_AREA"), true
        );
        RegressionPlan plan = prioritizer.prioritize(
            diff,
            impact,
            RegressionTestFixtures.affected(diff, impact, List.of(foreign), impact.unknownAreas())
        );

        assertThat(plan.status()).isEqualTo(PlanStatus.NOT_EVALUATED);
        assertThat(plan.reasonCode()).isEqualTo("UNKNOWN_AREA_BINDING_INVALID");
    }

    @Test
    void hashesUnknownAreaCoverageIndependentlyOfCodeOrder() {
        DiffSnapshot diff = RegressionTestFixtures.diff(true);
        ChangeImpact impact = withUnknownAreas(
            RegressionTestFixtures.impact(diff, true, false),
            List.of(
                new UnknownArea("AREA_A", "Area A", List.of(
                    "src/main/java/example/OrderService.java")),
                new UnknownArea("AREA_B", "Area B", List.of(
                    "src/main/resources/openapi.yaml"))
            )
        );
        AffectedTest first = RegressionTestFixtures.test(
            "test:fallback", RiskLevel.HIGH, Set.of(SelectionReason.RISK_FALLBACK),
            List.of("AREA_A", "AREA_B"), true
        );
        AffectedTest second = RegressionTestFixtures.test(
            "test:fallback", RiskLevel.HIGH, Set.of(SelectionReason.RISK_FALLBACK),
            List.of("AREA_B", "AREA_A"), true
        );

        String firstHash = RegressionTestFixtures.affected(
            diff, impact, List.of(first), impact.unknownAreas()).testSetHash();
        String secondHash = RegressionTestFixtures.affected(
            diff, impact, List.of(second), impact.unknownAreas()).testSetHash();

        assertThat(firstHash).isEqualTo(secondHash);
    }

    @Test
    void marksThePlanNotEvaluatedWhenTheDiffHasNoVerifiedEvidence() {
        RegressionSuitePrioritizer prioritizer = new RegressionSuitePrioritizer(new RegressionJourneyProperties());
        DiffSnapshot diff = RegressionTestFixtures.diff(false);
        ChangeImpact impact = RegressionTestFixtures.impact(diff, true, false);
        AffectedTest test = RegressionTestFixtures.test(
            "test:direct", RiskLevel.HIGH, Set.of(SelectionReason.DIRECT_FILE_MAPPING), true
        );

        RegressionPlan plan = prioritizer.prioritize(
            diff,
            impact,
            RegressionTestFixtures.affected(diff, impact, List.of(test), List.of())
        );

        assertThat(plan.status()).isEqualTo(PlanStatus.NOT_EVALUATED);
        assertThat(plan.reasonCode()).isEqualTo("DIFF_EVIDENCE_MISSING");
    }

    private ChangeImpact withUnknownAreas(ChangeImpact impact, List<UnknownArea> unknownAreas) {
        ChangeImpact unhashed = new ChangeImpact(
            impact.diffSnapshotHash(), impact.targets(), unknownAreas, "0".repeat(64)
        );
        return new ChangeImpact(
            unhashed.diffSnapshotHash(), unhashed.targets(), unhashed.unknownAreas(),
            RegressionHashing.impactHash(unhashed)
        );
    }
}
