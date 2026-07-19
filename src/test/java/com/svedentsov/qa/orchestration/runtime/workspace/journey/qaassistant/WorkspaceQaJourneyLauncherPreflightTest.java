package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceService;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceQaJourneyLauncherAdapter;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Availability;
import com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceJourney;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.RowsFetchSpec;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class WorkspaceQaJourneyLauncherPreflightTest {

    @Test
    void j8DoesNotCreateWorkspaceRunForUnboundJourneyCapabilities() {
        AgentTaskWorkspaceService workspaceService = mock(AgentTaskWorkspaceService.class);
        DatabaseClient databaseClient = mock(DatabaseClient.class);
        DatabaseClient.GenericExecuteSpec query = mock(DatabaseClient.GenericExecuteSpec.class);
        @SuppressWarnings("unchecked")
        RowsFetchSpec<Object> rows = mock(RowsFetchSpec.class);
        when(databaseClient.sql(anyString())).thenReturn(query);
        when(query.bind(eq("value"), any())).thenReturn(query);
        when(query.map(any(java.util.function.BiFunction.class))).thenReturn((RowsFetchSpec) rows);
        when(rows.one()).thenReturn(reactor.core.publisher.Mono.empty());
        Availability capabilityAvailability = mock(Availability.class);
        when(capabilityAvailability.requireExecutable(WorkspaceJourney.J1_REQUIREMENTS_TO_TESTS))
                .thenReturn(reactor.core.publisher.Mono.error(new IllegalStateException(
                        "J1_WORKSPACE_REQUIREMENT_CONTEXT_ADAPTER_MISSING")));
        WorkspaceQaJourneyLauncherAdapter launcher = new WorkspaceQaJourneyLauncherAdapter(
                workspaceService,
                databaseClient,
                new ObjectMapper().findAndRegisterModules(),
                capabilityAvailability,
                mock(SecurityContextAccessor.class));

        AssistantScope scope = new AssistantScope(
                "tenant-a", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        List<String> steps = List.of("J1-1", "J1-2", "J1-3");
        RunBinding draft = new RunBinding(
                scope.scopeHash(), QaIntent.J1_REQUIREMENTS_TO_TESTS,
                "a".repeat(64), NO_HASH, QaAssistantHashing.stepSetHash(steps), NO_HASH);
        RunBinding binding = new RunBinding(
                draft.scopeHash(), draft.intent(), draft.planHash(), draft.approvalHash(),
                draft.stepSetHash(), QaAssistantHashing.bindingHash(draft));
        StartRunRequest request = new StartRunRequest(
                UUID.randomUUID(), "j8-preflight", scope, binding, steps, Instant.now());

        StepVerifier.create(launcher.start(request))
                .expectErrorSatisfies(error -> {
                    assertThat(error).hasMessage("J1_WORKSPACE_REQUIREMENT_CONTEXT_ADAPTER_MISSING");
                })
                .verify();

        verifyNoInteractions(workspaceService);
        verify(capabilityAvailability)
                .requireExecutable(WorkspaceJourney.J1_REQUIREMENTS_TO_TESTS);
    }
}
