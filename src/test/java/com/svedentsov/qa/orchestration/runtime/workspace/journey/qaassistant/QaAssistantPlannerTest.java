package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QaAssistantPlannerTest {

    private final QaAssistantPlanner planner = new QaAssistantPlanner(new QaIntentCatalog());

    @Test
    void missingVerifiedContextProducesBlockingQuestionsInsteadOfAReadyPlan() {
        AssistantPlan plan = planner.plan(
            UUID.randomUUID(), QaAssistantTestFixtures.scope(),
            QaIntent.J5_API_ACCESS_SECURITY, "Проверить права доступа",
            List.of(), List.of(), QaAssistantTestFixtures.NOW
        );

        assertEquals(PlanStatus.NEEDS_CLARIFICATION, plan.status());
        assertEquals(ActionRisk.DANGEROUS, plan.risk());
        assertEquals(4, plan.questions().size());
        assertTrue(plan.questions().stream().allMatch(ClarificationQuestion::blocksExecution));
        assertFalse(plan.steps().isEmpty());
        QaAssistantIntegrity.requirePlan(
            QaAssistantTestFixtures.scope(), QaIntent.J5_API_ACCESS_SECURITY, plan
        );
    }

    @Test
    void exactVerifiedContextMakesThePlanReadyWithoutExecutingAnything() {
        QaIntent intent = QaIntent.J5_API_ACCESS_SECURITY;
        List<VerifiedContext> context = new QaIntentCatalog().definition(intent)
            .requiredContext().stream()
            .map(kind -> QaAssistantTestFixtures.context(kind, QaAssistantTestFixtures.NOW))
            .toList();

        AssistantPlan plan = planner.plan(
            UUID.randomUUID(), QaAssistantTestFixtures.scope(), intent,
            "Проверить права доступа", context, List.of(),
            QaAssistantTestFixtures.NOW.plusSeconds(1)
        );

        assertEquals(PlanStatus.READY, plan.status());
        assertTrue(plan.questions().isEmpty());
        assertTrue(plan.steps().stream().anyMatch(step ->
            step.effect() == StepEffect.ATTACK_LIKE && step.requiresApproval()));
    }
}
