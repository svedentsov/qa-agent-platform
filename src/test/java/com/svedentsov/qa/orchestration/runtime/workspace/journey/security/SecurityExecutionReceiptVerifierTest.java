package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SecurityExecutionReceiptVerifierTest {

    private final SecurityExecutionReceiptVerifier verifier = new SecurityExecutionReceiptVerifier();

    @Test
    void acceptsAnOfficialExecutionBoundToTheExactPlanEnvironmentAndApproval() {
        SecurityJourneySnapshot snapshot = SecurityJourneyTestFixtures.approved(false);
        SecurityExecutionRequest request = SecurityJourneyTestFixtures.executionRequest(snapshot);
        SecurityExecutionHandle handle = SecurityJourneyTestFixtures.handle(request);

        VerifiedSecurityExecutionReceipt receipt = verifier.verify(
            java.util.UUID.fromString("41500000-0000-0000-0000-000000000006"),
            snapshot, request, handle,
            SecurityJourneyTestFixtures.authoritative(
                snapshot, request, handle, "", false, List.of()
            )
        );

        assertEquals(snapshot.plan().scenarios().size(), receipt.scenarioResults().size());
        assertEquals(ExecutionOutcome.COMPLETE, receipt.outcome());
    }

    @Test
    void rejectsAResultMarkedFailedWhenTheObservedResponseActuallyMatchesTheExpectation() {
        SecurityJourneySnapshot snapshot = SecurityJourneyTestFixtures.approved(false);
        SecurityExecutionRequest request = SecurityJourneyTestFixtures.executionRequest(snapshot);
        SecurityExecutionHandle handle = SecurityJourneyTestFixtures.handle(request);
        AuthoritativeSecurityExecution valid = SecurityJourneyTestFixtures.authoritative(
            snapshot, request, handle, "", false, List.of()
        );
        List<ScenarioResult> changed = new ArrayList<>(valid.scenarioResults());
        ScenarioResult first = changed.getFirst();
        ScenarioResult falseStatusDraft = new ScenarioResult(
            first.scenarioId(), ScenarioStatus.FAILED, first.observedOutcome(), first.httpStatus(),
            first.responseDigest(), first.evidence(), NO_HASH
        );
        ScenarioResult falseStatus = new ScenarioResult(
            falseStatusDraft.scenarioId(), falseStatusDraft.status(),
            falseStatusDraft.observedOutcome(), falseStatusDraft.httpStatus(),
            falseStatusDraft.responseDigest(), falseStatusDraft.evidence(),
            SecurityJourneyHashing.scenarioResultHash(falseStatusDraft)
        );
        changed.set(0, falseStatus);
        AuthoritativeSecurityExecution tampered = new AuthoritativeSecurityExecution(
            valid.handle(), valid.binding(), valid.executedScenarioIds(), changed,
            valid.sastReport(), valid.outcome(), valid.resultDigest(), valid.evidence(),
            valid.startedAt(), valid.finishedAt(), valid.fetchedAt()
        );

        IllegalStateException error = assertThrows(IllegalStateException.class, () -> verifier.verify(
            java.util.UUID.randomUUID(), snapshot, request, handle, tampered
        ));

        assertEquals("SECURITY_SCENARIO_FALSE_STATUS", error.getMessage());
    }
}
