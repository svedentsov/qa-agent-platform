package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.AllowedEnvironmentContext;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Command;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Scope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserActionKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.ExplorationPlan;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.PrepareCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryJourneyService;
import com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local.LoopbackTestAddressPolicy;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class J4CharterExecutorBoundaryTest {
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    void derivesExplicitHttpAndDefaultHttpHttpsPorts() {
        assertActionsRejected(fixture("http://localhost", "http://localhost:80"));
        assertActionsRejected(fixture("https://localhost", "https://localhost:443"));
        assertActionsRejected(fixture("http://localhost:8080", "http://localhost:8080"));
    }

    @Test
    void rejectsEveryCapturedEnvironmentBindingMismatchIndependently() {
        Fixture origin = fixture("http://localhost", "http://other:80");
        assertEnvironmentRejected(origin);

        Fixture project = fixture("http://localhost", "http://localhost:80");
        when(project.environment.projectId()).thenReturn(UUID.randomUUID());
        assertEnvironmentRejected(project);

        Fixture premature = fixture("http://localhost", "http://localhost:80");
        when(premature.environment.validFrom()).thenReturn(NOW.plusSeconds(1));
        assertEnvironmentRejected(premature);

        Fixture expired = fixture("http://localhost", "http://localhost:80");
        when(expired.environment.expiresAt()).thenReturn(NOW);
        assertEnvironmentRejected(expired);

        Fixture classification = fixture("http://localhost", "http://localhost:80");
        when(classification.environment.environmentClass()).thenReturn("PRODUCTION");
        assertEnvironmentRejected(classification);

        Fixture data = fixture("http://localhost", "http://localhost:80");
        when(data.environment.allowedDataClasses()).thenReturn(Set.of("PUBLIC"));
        assertEnvironmentRejected(data);
    }

    @Test
    void rejectsEmptyAndDisallowedActionsButAcceptsTheReadOnlyAllowlist() {
        assertActionsRejected(fixture("http://localhost", "http://localhost:80"));

        Fixture disallowed = fixture("http://localhost", "http://localhost:80");
        when(disallowed.charter.allowedActions()).thenReturn(List.of(BrowserActionKind.NAVIGATE.name()));
        assertActionsRejected(disallowed);

        Fixture allowed = fixture("http://localhost", "http://localhost:80");
        when(allowed.charter.allowedActions()).thenReturn(List.of(BrowserActionKind.READ_PAGE.name()));
        when(allowed.service.prepare(any(PrepareCommand.class))).thenReturn(Mono.empty());
        try {
            allowed.executor.execute(allowed.command).block();
        } catch (RuntimeException error) {
            assertThat(error.getMessage()).doesNotContain("J4_CAPTURED_ACTIONS_INVALID");
        }
    }

    private void assertEnvironmentRejected(Fixture fixture) {
        assertThatThrownBy(() -> fixture.executor.execute(fixture.command).block())
            .isInstanceOf(RuntimeException.class)
            .hasMessageContaining("J4_CAPTURED_ENVIRONMENT_BINDING_INVALID");
    }

    private void assertActionsRejected(Fixture fixture) {
        assertThatThrownBy(() -> fixture.executor.execute(fixture.command).block())
            .isInstanceOf(RuntimeException.class)
            .hasMessageContaining("J4_CAPTURED_ACTIONS_INVALID");
    }

    private Fixture fixture(String startUrl, String allowedOrigin) {
        J4WorkspaceArtifactSupport support = mock(J4WorkspaceArtifactSupport.class);
        J4WorkspaceStepScopeResolver scopes = mock(J4WorkspaceStepScopeResolver.class);
        ExploratoryJourneyService service = mock(ExploratoryJourneyService.class);
        LoopbackTestAddressPolicy addressPolicy = mock(LoopbackTestAddressPolicy.class);
        J4CharterExecutor executor = new J4CharterExecutor(support, scopes, service, addressPolicy);
        Command command = mock(Command.class);
        Scope commandScope = mock(Scope.class);
        J4DurableStepScope durable = mock(J4DurableStepScope.class);
        com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.Scope scope =
            mock(com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.Scope.class);
        J4CapturedContext captured = mock(J4CapturedContext.class);
        J4CapturedCharter charter = mock(J4CapturedCharter.class);
        AllowedEnvironmentContext environment = mock(AllowedEnvironmentContext.class);
        UUID projectId = UUID.randomUUID();

        when(scopes.resolve(command)).thenReturn(Mono.just(durable));
        when(support.j4Context(command)).thenReturn(Mono.just(captured));
        when(captured.charter()).thenReturn(charter);
        when(captured.environment()).thenReturn(environment);
        when(charter.startUrl()).thenReturn(startUrl);
        when(charter.allowedOrigin()).thenReturn(allowedOrigin);
        when(charter.allowedActions()).thenReturn(List.of());
        when(charter.objective()).thenReturn("objective");
        when(charter.expectedChecks()).thenReturn(List.of("check"));
        when(charter.stopConditions()).thenReturn(List.of("stop"));
        when(charter.timeboxMinutes()).thenReturn(5);
        when(command.scope()).thenReturn(commandScope);
        when(commandScope.projectId()).thenReturn(projectId);
        when(environment.projectId()).thenReturn(projectId);
        when(environment.validFrom()).thenReturn(NOW.minusSeconds(1));
        when(environment.expiresAt()).thenReturn(NOW.plusSeconds(1));
        when(environment.environmentClass()).thenReturn("LOCAL_READ_ONLY");
        when(environment.allowedDataClasses()).thenReturn(Set.of("NONE"));
        when(durable.frozenAt()).thenReturn(NOW);
        when(durable.scope()).thenReturn(scope);
        return new Fixture(executor, command, charter, environment, service);
    }

    private record Fixture(
        J4CharterExecutor executor,
        Command command,
        J4CapturedCharter charter,
        AllowedEnvironmentContext environment,
        ExploratoryJourneyService service
    ) {
    }
}
