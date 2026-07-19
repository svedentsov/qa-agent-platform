package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class QaAssistantControllerTest {

    @Test
    void pathSessionMustMatchTheBodyBeforeAuthorizationOrUseCaseInvocation() {
        RecordingUseCases useCases = new RecordingUseCases();
        AtomicInteger authorizations = new AtomicInteger();
        QaAssistantController controller = new QaAssistantController(
            useCases,
            scope -> {
                authorizations.incrementAndGet();
                return Mono.empty();
            },
            new QaIntentCatalog(),
            mock(QaAssistantApprovalWorkflow.class),
            mock(QaAssistantWorkspaceScopeDirectory.class)
        );
        QaAssistantApiDtos.Scope scope = new QaAssistantApiDtos.Scope(
            QaAssistantTestFixtures.scope().tenantId(),
            QaAssistantTestFixtures.scope().projectId(),
            QaAssistantTestFixtures.scope().sessionId(),
            QaAssistantTestFixtures.scope().workspaceId()
        );
        QaAssistantApiDtos.ShowPlanRequest request = new QaAssistantApiDtos.ShowPlanRequest(
            scope, UUID.randomUUID(), QaIntent.J1_REQUIREMENTS_TO_TESTS,
            "Проверить требования", List.of(), "api-plan",
            QaAssistantTestFixtures.NOW
        );

        assertThrows(SecurityException.class, () -> controller.showPlan(
            UUID.randomUUID(), request
        ).block());
        assertEquals(0, authorizations.get());
        assertEquals(0, useCases.calls.get());
    }

    @Test
    void intentEndpointContainsOnlyTheSevenPublicQaChoices() {
        QaAssistantController controller = new QaAssistantController(
            new RecordingUseCases(), scope -> Mono.empty(), new QaIntentCatalog(),
            mock(QaAssistantApprovalWorkflow.class),
            mock(QaAssistantWorkspaceScopeDirectory.class)
        );

        assertEquals(7, controller.intents().size());
    }

    @Test
    void matchingScopeIsAuthorizedBeforeTheUseCase() {
        RecordingUseCases useCases = new RecordingUseCases();
        AtomicInteger authorizations = new AtomicInteger();
        QaAssistantController controller = new QaAssistantController(
            useCases,
            scope -> {
                authorizations.incrementAndGet();
                return Mono.empty();
            },
            new QaIntentCatalog(),
            mock(QaAssistantApprovalWorkflow.class),
            mock(QaAssistantWorkspaceScopeDirectory.class)
        );
        QaAssistantApiDtos.Scope scope = new QaAssistantApiDtos.Scope(
            QaAssistantTestFixtures.scope().tenantId(),
            QaAssistantTestFixtures.scope().projectId(),
            QaAssistantTestFixtures.scope().sessionId(),
            QaAssistantTestFixtures.scope().workspaceId()
        );

        controller.createSession(new QaAssistantApiDtos.CreateSessionRequest(
            scope, QaIntent.J1_REQUIREMENTS_TO_TESTS, "api-create",
            QaAssistantTestFixtures.NOW
        )).block();

        assertEquals(1, authorizations.get());
        assertEquals(1, useCases.calls.get());
    }

    @Test
    void workspaceScopeListContainsOnlyOptionsAuthorizedForTheCurrentUser() {
        AssistantScope allowedScope = QaAssistantTestFixtures.scope();
        AssistantScope deniedScope = new AssistantScope(
            "tenant-other", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        QaAssistantWorkspaceScopeDirectory.WorkspaceScopeOption allowed = option(
            allowedScope, "Доступная задача");
        QaAssistantWorkspaceScopeDirectory.WorkspaceScopeOption denied = option(
            deniedScope, "Чужая задача");
        QaAssistantWorkspaceScopeDirectory directory = mock(
            QaAssistantWorkspaceScopeDirectory.class);
        when(directory.list()).thenReturn(Flux.just(allowed, denied));
        QaAssistantAccessGuard guard = scope -> scope.equals(deniedScope)
            ? Mono.error(new AccessDeniedException("outside current scope"))
            : Mono.empty();
        QaAssistantController controller = new QaAssistantController(
            new RecordingUseCases(), guard, new QaIntentCatalog(),
            mock(QaAssistantApprovalWorkflow.class), directory
        );

        assertEquals(List.of(allowed), controller.workspaceScopes().collectList().block());
    }

    @Test
    void authorizedOptionAfterMoreThanTwoHundredDeniedRowsIsStillReturned() {
        AssistantScope allowedScope = QaAssistantTestFixtures.scope();
        QaAssistantWorkspaceScopeDirectory.WorkspaceScopeOption allowed = option(
            allowedScope, "Доступная задача после чужих строк");
        List<QaAssistantWorkspaceScopeDirectory.WorkspaceScopeOption> options =
            new java.util.ArrayList<>(IntStream.range(0, 201)
                .mapToObj(index -> option(new AssistantScope(
                    "tenant-denied-" + index,
                    UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()
                ), "Чужая задача " + index))
                .toList());
        options.add(allowed);
        QaAssistantWorkspaceScopeDirectory directory = mock(
            QaAssistantWorkspaceScopeDirectory.class);
        when(directory.list()).thenReturn(Flux.fromIterable(options));
        QaAssistantAccessGuard guard = scope -> scope.equals(allowedScope)
            ? Mono.empty()
            : Mono.error(new AccessDeniedException("outside current scope"));
        QaAssistantController controller = new QaAssistantController(
            new RecordingUseCases(), guard, new QaIntentCatalog(),
            mock(QaAssistantApprovalWorkflow.class), directory
        );

        assertEquals(List.of(allowed), controller.workspaceScopes().collectList().block());
    }

    @Test
    void directWorkspaceLookupDoesNotRevealWhetherAnotherUsersWorkspaceExists() {
        AssistantScope hiddenScope = QaAssistantTestFixtures.scope();
        QaAssistantWorkspaceScopeDirectory existing = mock(
            QaAssistantWorkspaceScopeDirectory.class);
        when(existing.resolve(hiddenScope.workspaceId())).thenReturn(Mono.just(hiddenScope));
        QaAssistantController deniedController = new QaAssistantController(
            new RecordingUseCases(),
            scope -> Mono.error(new AccessDeniedException("outside current scope")),
            new QaIntentCatalog(), mock(QaAssistantApprovalWorkflow.class), existing
        );

        ResourceNotFoundException denied = assertThrows(ResourceNotFoundException.class, () ->
            deniedController.workspaceScope(hiddenScope.workspaceId()).block());

        QaAssistantWorkspaceScopeDirectory missing = mock(
            QaAssistantWorkspaceScopeDirectory.class);
        when(missing.resolve(hiddenScope.workspaceId())).thenReturn(Mono.error(
            new ResourceNotFoundException("QA_ASSISTANT_WORKSPACE_SCOPE_NOT_FOUND")));
        QaAssistantController missingController = new QaAssistantController(
            new RecordingUseCases(), scope -> Mono.empty(), new QaIntentCatalog(),
            mock(QaAssistantApprovalWorkflow.class), missing
        );
        ResourceNotFoundException absent = assertThrows(ResourceNotFoundException.class, () ->
            missingController.workspaceScope(hiddenScope.workspaceId()).block());

        assertEquals("QA_ASSISTANT_WORKSPACE_UNAVAILABLE", denied.getMessage());
        assertEquals(denied.getMessage(), absent.getMessage());
    }

    private static QaAssistantWorkspaceScopeDirectory.WorkspaceScopeOption option(
        AssistantScope scope,
        String title
    ) {
        return new QaAssistantWorkspaceScopeDirectory.WorkspaceScopeOption(
            scope.tenantId(), scope.projectId(), scope.sessionId(), scope.workspaceId(),
            title, "READY", Instant.parse("2026-07-13T20:00:00Z")
        );
    }

    private static final class RecordingUseCases implements QaAssistantUseCases {
        private final AtomicInteger calls = new AtomicInteger();

        @Override
        public Mono<AssistantSessionSnapshot> createSession(CreateSessionCommand command) {
            calls.incrementAndGet();
            return Mono.empty();
        }

        @Override
        public Mono<AssistantSessionSnapshot> showPlan(ShowPlanCommand command) {
            calls.incrementAndGet();
            return Mono.empty();
        }

        @Override
        public Mono<AssistantSessionSnapshot> answerClarifications(
            AnswerClarificationsCommand command
        ) {
            calls.incrementAndGet();
            return Mono.empty();
        }

        @Override
        public Mono<AssistantSessionSnapshot> startRun(StartRunCommand command) {
            calls.incrementAndGet();
            return Mono.empty();
        }

        @Override
        public Mono<AssistantSessionSnapshot> synchronizeRun(SynchronizeRunCommand command) {
            calls.incrementAndGet();
            return Mono.empty();
        }

        @Override
        public Mono<AssistantSessionSnapshot> reconnect(AssistantScope scope) {
            calls.incrementAndGet();
            return Mono.empty();
        }
    }
}
