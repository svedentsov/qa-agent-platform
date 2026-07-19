package com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement;

import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.Scope;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RequirementPublishApprovalControllerTest {

    @Test
    void resolvesOnlyThePauseBoundToTheExactAssistantRunAndScope() {
        UUID assistantRunId = UUID.fromString("41800000-0000-0000-0000-000000000101");
        UUID workspaceId = UUID.fromString("41800000-0000-0000-0000-000000000102");
        UUID projectId = UUID.fromString("41800000-0000-0000-0000-000000000103");
        UUID sessionId = UUID.fromString("41800000-0000-0000-0000-000000000104");
        Scope scope = new Scope("tenant-j1-ui", projectId, sessionId);
        RequirementPublishPauseCoordinator coordinator = mock(RequirementPublishPauseCoordinator.class);
        OrchestrationResourceScopeAuthorizer authorizer = mock(OrchestrationResourceScopeAuthorizer.class);
        RequirementPublishPauseCoordinator.PauseView expected = pause(workspaceId, scope);
        when(authorizer.verify(scope.tenantId(), scope.projectId(), scope.sessionId()))
                .thenReturn(Mono.empty());
        when(coordinator.findByAssistantRun(assistantRunId, workspaceId, scope))
                .thenReturn(Mono.just(expected));

        RequirementPublishApprovalController controller = new RequirementPublishApprovalController(
                coordinator, authorizer);

        assertThat(controller.findByAssistantRun(
                assistantRunId, workspaceId, scope.tenantId(), scope.projectId(), scope.sessionId()
        ).block()).isEqualTo(expected);
        verify(authorizer).verify(scope.tenantId(), scope.projectId(), scope.sessionId());
        verify(coordinator).findByAssistantRun(assistantRunId, workspaceId, scope);
    }

    private static RequirementPublishPauseCoordinator.PauseView pause(UUID workspaceId, Scope scope) {
        Instant now = Instant.parse("2026-07-12T10:15:30Z");
        return new RequirementPublishPauseCoordinator.PauseView(
                UUID.fromString("41800000-0000-0000-0000-000000000105"),
                workspaceId,
                UUID.fromString("41800000-0000-0000-0000-000000000106"),
                UUID.fromString("41800000-0000-0000-0000-000000000107"),
                UUID.fromString("41800000-0000-0000-0000-000000000108"),
                UUID.fromString("41800000-0000-0000-0000-000000000109"),
                UUID.fromString("41800000-0000-0000-0000-000000000110"),
                UUID.fromString("41800000-0000-0000-0000-000000000111"),
                "a".repeat(64),
                scope,
                UUID.fromString("41800000-0000-0000-0000-000000000112"),
                UUID.fromString("41800000-0000-0000-0000-000000000113"),
                "requester-j1-ui",
                now,
                now.plusSeconds(1_800),
                RequirementPublishPauseCoordinator.ApprovalState.PENDING,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                now
        );
    }
}
