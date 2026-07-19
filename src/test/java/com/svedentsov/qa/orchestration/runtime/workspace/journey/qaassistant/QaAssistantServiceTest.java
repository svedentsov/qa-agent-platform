package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QaAssistantServiceTest {

    @Test
    void showingAPlanAndAnsweringAQuestionNeverStartADangerousJourney() {
        QaAssistantTestFixtures.InMemoryRepository repository =
            new QaAssistantTestFixtures.InMemoryRepository();
        QaAssistantTestFixtures.FakeLauncher launcher =
            new QaAssistantTestFixtures.FakeLauncher();
        QaAssistantService service = QaAssistantTestFixtures.service(repository, launcher);
        service.createSession(QaAssistantTestFixtures.createCommand(
            QaIntent.J5_API_ACCESS_SECURITY
        )).block();

        AssistantSessionSnapshot waiting = service.showPlan(
            QaAssistantTestFixtures.planCommand(
                QaIntent.J5_API_ACCESS_SECURITY, List.of()
            )
        ).block();
        AssistantSessionSnapshot stillWaiting = service.answerClarifications(
            new AnswerClarificationsCommand(
                waiting.scope(), UUID.randomUUID(),
                waiting.latestPlan().orElseThrow().planHash(),
                List.of(new ClarificationAnswer(
                    waiting.latestPlan().orElseThrow().questions().getFirst().questionId(),
                    "Использовать согласованную песочницу"
                )),
                List.of(), "j8-answer", QaAssistantTestFixtures.NOW.plusSeconds(2)
            )
        ).block();

        assertEquals(SessionState.AWAITING_CLARIFICATION, stillWaiting.state());
        assertEquals(0, launcher.starts.get());
        assertEquals(0, launcher.fetches.get());
    }

    @Test
    void continuationCannotChangeTenantProjectSessionOrWorkspace() {
        QaAssistantTestFixtures.InMemoryRepository repository =
            new QaAssistantTestFixtures.InMemoryRepository();
        QaAssistantTestFixtures.FakeLauncher launcher =
            new QaAssistantTestFixtures.FakeLauncher();
        QaAssistantService service = QaAssistantTestFixtures.service(repository, launcher);
        service.createSession(QaAssistantTestFixtures.createCommand(
            QaIntent.J1_REQUIREMENTS_TO_TESTS
        )).block();
        AssistantScope wrong = new AssistantScope(
            QaAssistantTestFixtures.scope().tenantId(),
            QaAssistantTestFixtures.scope().projectId(),
            QaAssistantTestFixtures.scope().sessionId(),
            UUID.randomUUID()
        );
        ShowPlanCommand command = new ShowPlanCommand(
            wrong, UUID.randomUUID(), QaIntent.J1_REQUIREMENTS_TO_TESTS,
            "Проверить требования", List.of(), "wrong-scope",
            QaAssistantTestFixtures.NOW.plusSeconds(1)
        );

        assertThrows(SecurityException.class, () -> service.showPlan(command).block());
        assertEquals(0, launcher.starts.get());
    }

    @Test
    void runRequiresASeparateExplicitCommandAndExactReplayDoesNotStartTwice() {
        QaAssistantTestFixtures.InMemoryRepository repository =
            new QaAssistantTestFixtures.InMemoryRepository();
        QaAssistantTestFixtures.FakeLauncher launcher =
            new QaAssistantTestFixtures.FakeLauncher();
        QaAssistantService service = QaAssistantTestFixtures.service(repository, launcher);
        AssistantSessionSnapshot ready = QaAssistantTestFixtures.ready(
            service, QaIntent.J1_REQUIREMENTS_TO_TESTS
        );

        assertThrows(SecurityException.class, () -> service.startRun(
            QaAssistantTestFixtures.startCommand(ready, false, false)
        ).block());
        assertEquals(0, launcher.starts.get());

        StartRunCommand start = QaAssistantTestFixtures.startCommand(ready, true, false);
        AssistantSessionSnapshot running = service.startRun(start).block();
        AssistantSessionSnapshot replay = service.startRun(start).block();

        assertEquals(SessionState.RUNNING, running.state());
        assertEquals(running, replay);
        assertEquals(1, launcher.starts.get());
    }

    @Test
    void dangerousJourneyNeedsServerVerifiedApprovalForTheExactPlan() {
        QaAssistantTestFixtures.InMemoryRepository repository =
            new QaAssistantTestFixtures.InMemoryRepository();
        QaAssistantTestFixtures.FakeLauncher launcher =
            new QaAssistantTestFixtures.FakeLauncher();
        QaAssistantService service = QaAssistantTestFixtures.service(repository, launcher);
        AssistantSessionSnapshot ready = QaAssistantTestFixtures.ready(
            service, QaIntent.J5_API_ACCESS_SECURITY
        );

        assertThrows(SecurityException.class, () -> service.startRun(
            QaAssistantTestFixtures.startCommand(ready, true, false)
        ).block());
        AssistantSessionSnapshot running = service.startRun(
            QaAssistantTestFixtures.startCommand(ready, true, true)
        ).block();

        assertEquals(SessionState.RUNNING, running.state());
        assertTrue(!running.activeRun().orElseThrow().binding().approvalHash().equals(NO_HASH));
        assertEquals(1, launcher.starts.get());
    }

    @Test
    void officialProgressIsDurableAndCanBeRestoredAfterReconnect() {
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

        AssistantSessionSnapshot finished = service.synchronizeRun(
            new SynchronizeRunCommand(
                running.scope(), running.activeRun().orElseThrow().runId(),
                "j8-sync", QaAssistantTestFixtures.NOW.plusSeconds(20)
            )
        ).block();
        AssistantSessionSnapshot restored = service.reconnect(finished.scope()).block();

        assertEquals(SessionState.FINISHED, finished.state());
        assertEquals(RunOutcome.PASSED,
            finished.activeRun().orElseThrow().outcome().orElseThrow());
        assertEquals(finished, restored);
        assertEquals(ready.latestPlan().orElseThrow().steps().size(),
            restored.activeRun().orElseThrow().events().size());
    }
}
