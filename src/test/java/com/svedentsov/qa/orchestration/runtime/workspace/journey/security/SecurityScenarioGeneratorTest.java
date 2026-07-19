package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Collectors;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecurityScenarioGeneratorTest {

    @Test
    void createsContractNegativeAndIdorScenariosWithAnExactDangerSet() {
        SecurityTestPlan plan = SecurityJourneyTestFixtures.plan(false);
        Set<ScenarioKind> kinds = plan.scenarios().stream()
            .map(SecurityScenario::kind)
            .collect(Collectors.toSet());

        assertEquals(PlanStatus.READY, plan.status());
        assertTrue(kinds.contains(ScenarioKind.CONTRACT_RESPONSE_SCHEMA));
        assertTrue(kinds.contains(ScenarioKind.CONTRACT_INVALID_REQUEST));
        assertTrue(kinds.contains(ScenarioKind.UNAUTHENTICATED_NEGATIVE));
        assertTrue(kinds.contains(ScenarioKind.WRONG_ROLE_NEGATIVE));
        assertTrue(kinds.contains(ScenarioKind.CROSS_OWNER_IDOR));
        assertFalse(plan.dangerousScenarioIds().isEmpty());
        assertEquals(
            SecurityJourneyHashing.scenarioSetHash(plan.dangerousScenarioIds()),
            plan.dangerousScenarioSetHash()
        );
    }

    @Test
    void scenarioLimitProducesAnHonestNotEvaluatedPlanAndKeepsTheRuleDenominator() {
        SecurityJourneyProperties properties = new SecurityJourneyProperties();
        properties.setMaximumScenarios(1);

        SecurityTestPlan plan = new SecurityScenarioGenerator(properties).generate(
            SecurityJourneyTestFixtures.sources(), SecurityJourneyTestFixtures.ruleModel(true)
        );

        assertEquals(PlanStatus.NOT_EVALUATED, plan.status());
        assertEquals("SCENARIO_LIMIT_EXCEEDED", plan.reasonCode());
        assertTrue(plan.scenarios().isEmpty());
        assertEquals(Set.of("orders-own-resource"), Set.copyOf(plan.confirmedRuleIds()));
        assertEquals(Set.of("orders-create-role"), Set.copyOf(plan.hypothesisRuleIds()));
    }
}
