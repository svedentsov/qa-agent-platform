package com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ExploratorySafetyPolicyTest {

    private final ExploratorySafetyPolicy policy = new ExploratorySafetyPolicy(ExploratoryTestFixtures.HASHING);

    @Test
    void allowsOnlyAnExplicitReadOnlyActionInsideTheOrigin() {
        ExplorationPlan plan = ExploratoryTestFixtures.plan(ExploratorySafetyPolicy.POLICY_VERSION);

        PolicyDecision decision = policy.evaluate(plan, ExploratoryTestFixtures.action(1));

        assertEquals(PolicyDecisionType.ALLOW, decision.decision());
        assertEquals(ExploratoryTestFixtures.HASHING.policyDecisionHash(decision), decision.decisionHash());
    }

    @Test
    void blocksForeignOriginPersonalDataAndRemoteMutation() {
        ExplorationPlan plan = ExploratoryTestFixtures.plan(ExploratorySafetyPolicy.POLICY_VERSION);

        assertEquals(StopCode.DOMAIN_NOT_ALLOWED, policy.evaluate(plan, ExploratoryTestFixtures.action(
            1, BrowserActionKind.READ_PAGE, ActionEffect.READ_ONLY,
            "https://evil.example/collect", InputDataClass.NONE)).reason());
        assertEquals(StopCode.PERSONAL_DATA_INPUT, policy.evaluate(plan, ExploratoryTestFixtures.action(
            1, BrowserActionKind.TYPE, ActionEffect.EPHEMERAL_UI,
            "https://shop.test.example/form", InputDataClass.PERSONAL)).reason());
        assertEquals(StopCode.REMOTE_MUTATION, policy.evaluate(plan, ExploratoryTestFixtures.action(
            1, BrowserActionKind.CLICK, ActionEffect.REMOTE_MUTATION,
            "https://shop.test.example/order", InputDataClass.NONE)).reason());
    }

    @Test
    void unknownPolicyOrActionStopsClosed() {
        ExplorationPlan unknownVersion = ExploratoryTestFixtures.plan("future-policy");
        ExplorationPlan current = ExploratoryTestFixtures.plan(ExploratorySafetyPolicy.POLICY_VERSION);

        assertEquals(PolicyDecisionType.UNKNOWN,
            policy.evaluate(unknownVersion, ExploratoryTestFixtures.action(1)).decision());
        assertEquals(PolicyDecisionType.UNKNOWN, policy.evaluate(current, ExploratoryTestFixtures.action(
            1, BrowserActionKind.CUSTOM, ActionEffect.UNKNOWN,
            "https://shop.test.example/", InputDataClass.UNKNOWN)).decision());
    }

    @Test
    void dangerousPermissionCannotEnterThePlan() {
        PrepareCommand source = ExploratoryTestFixtures.prepareCommand(ExploratorySafetyPolicy.POLICY_VERSION);
        ArrayList<BrowserActionKind> actions = new ArrayList<>(source.allowedActions());
        actions.add(BrowserActionKind.DELETE_RESOURCE);

        assertThrows(IllegalArgumentException.class, () -> new PrepareCommand(
            source.journeyId(), source.planId(), source.scope(), source.mission(), source.environment(),
            source.startUri(), source.allowedOrigins(), actions, source.allowedInputData(),
            source.objectives(), source.stopConditions(), source.timebox(), source.policyVersion(),
            source.requestedAt()));
    }
}
