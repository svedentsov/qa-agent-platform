package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import org.junit.jupiter.api.Test;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.*;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SecuritySafetyPolicyTest {

    private final SecuritySafetyPolicy policy = new SecuritySafetyPolicy();

    @Test
    void idorAndMutatingScenariosRequireTheSandbox() {
        SecurityEnvironment sandbox = SecurityJourneyTestFixtures.environment();
        SecurityEnvironment draft = new SecurityEnvironment(
            sandbox.scopeHash(), sandbox.environmentId(), EnvironmentClass.NON_PRODUCTION,
            sandbox.baseUrlHash(), sandbox.allowedScenarioKinds(), sandbox.credentialProfileHash(),
            sandbox.expiresAt(), NO_HASH
        );
        SecurityEnvironment nonProduction = new SecurityEnvironment(
            draft.scopeHash(), draft.environmentId(), draft.environmentClass(),
            draft.baseUrlHash(), draft.allowedScenarioKinds(), draft.credentialProfileHash(),
            draft.expiresAt(), SecurityJourneyHashing.environmentHash(draft)
        );

        assertThrows(SecurityException.class, () -> policy.requireEnvironment(
            SecurityJourneyTestFixtures.scope(), nonProduction,
            SecurityJourneyTestFixtures.plan(false), SecurityJourneyTestFixtures.NOW.plusSeconds(6)
        ));
    }

    @Test
    void anExactApprovedDangerSetIsAcceptedAndAnUnapprovedPlanIsRejected() {
        assertDoesNotThrow(() -> policy.requireApproval(
            SecurityJourneyTestFixtures.approved(false),
            SecurityJourneyTestFixtures.NOW.plusSeconds(6)
        ));
        assertThrows(IllegalStateException.class, () -> policy.requireApproval(
            SecurityJourneyTestFixtures.planned(false),
            SecurityJourneyTestFixtures.NOW.plusSeconds(6)
        ));
    }
}
