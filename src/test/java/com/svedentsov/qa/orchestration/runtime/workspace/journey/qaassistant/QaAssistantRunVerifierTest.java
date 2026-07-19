package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QaAssistantRunVerifierTest {

    @Test
    void officialOutcomeCannotClaimSuccessWhenAPlanStepFailed() {
        QaAssistantTestFixtures.InMemoryRepository repository =
            new QaAssistantTestFixtures.InMemoryRepository();
        QaAssistantTestFixtures.FakeLauncher launcher =
            new QaAssistantTestFixtures.FakeLauncher();
        QaAssistantService service = QaAssistantTestFixtures.service(repository, launcher);
        AssistantSessionSnapshot ready = QaAssistantTestFixtures.ready(
            service, QaIntent.J1_REQUIREMENTS_TO_TESTS
        );
        AssistantSessionSnapshot running = service.startRun(
            QaAssistantTestFixtures.startCommand(ready, true, false)
        ).block();
        launcher.finished = true;
        launcher.failed = true;
        OfficialRunProgressClaim failed = launcher.fetchOfficialProgress(
            running.activeRun().orElseThrow().handle()
        ).block();
        OfficialRunProgressClaim falseSuccess = new OfficialRunProgressClaim(
            failed.handle(), failed.binding(), failed.events(), failed.status(),
            Optional.of(RunOutcome.PASSED), failed.resultDigest(), failed.resultEvidence(),
            failed.fetchedAt()
        );

        IllegalStateException error = assertThrows(IllegalStateException.class, () ->
            new QaAssistantRunVerifier().verifyProgress(
                running.scope(), running.latestPlan().orElseThrow(),
                running.activeRun().orElseThrow(), falseSuccess
            ));

        assertEquals("QA_ASSISTANT_FALSE_RUN_OUTCOME", error.getMessage());
    }

    @Test
    void startRequestCannotReplaceThePlanScope() {
        AssistantScope expected = QaAssistantTestFixtures.scope();
        AssistantScope replacement = new AssistantScope(
            expected.tenantId(), expected.projectId(), expected.sessionId(), UUID.randomUUID()
        );
        List<String> steps = List.of("J1-1", "J1-2", "J1-3");
        RunBinding draft = new RunBinding(
            expected.scopeHash(), QaIntent.J1_REQUIREMENTS_TO_TESTS,
            QaAssistantTestFixtures.sha("plan"), NO_HASH,
            QaAssistantHashing.stepSetHash(steps), NO_HASH
        );
        RunBinding binding = new RunBinding(
            draft.scopeHash(), draft.intent(), draft.planHash(), draft.approvalHash(),
            draft.stepSetHash(), QaAssistantHashing.bindingHash(draft)
        );

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () ->
            new StartRunRequest(
                UUID.randomUUID(), "exact-start", replacement, binding, steps,
                QaAssistantTestFixtures.NOW
            )
        );

        assertTrue(error.getMessage().contains("Область запуска"));
    }
}
