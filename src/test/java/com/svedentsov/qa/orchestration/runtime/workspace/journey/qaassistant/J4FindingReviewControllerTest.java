package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local.SanitizedExploratoryArtifactStore;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.HumanVerdict;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.J4FindingReviewCoordinator;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import reactor.core.publisher.Mono;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class J4FindingReviewControllerTest {

    @Test
    void resolvesAndAuthorizesTheServerScopeBeforeLookingUpAnAssistantRun() {
        Fixture fixture = fixture();
        J4FindingReviewCoordinator.PauseView view =
                mock(J4FindingReviewCoordinator.PauseView.class);
        when(fixture.coordinator.findByAssistantRun(
                fixture.assistantRunId, fixture.scope.workspaceId(), fixture.scope.tenantId(),
                fixture.scope.projectId(), fixture.scope.sessionId())).thenReturn(Mono.just(view));

        assertThat(fixture.controller.findByAssistantRun(
                fixture.scope.workspaceId(), fixture.assistantRunId).block()).isSameAs(view);
        verify(fixture.guard).verify(fixture.scope);
    }

    @Test
    void refusesADecisionWhenThePauseDoesNotBelongToTheAuthorizedScope() {
        Fixture fixture = fixture();
        UUID pauseId = UUID.randomUUID();
        UUID findingId = UUID.randomUUID();
        UUID decisionId = UUID.randomUUID();
        when(fixture.coordinator.belongsToScope(
                pauseId, fixture.scope.workspaceId(), fixture.scope.tenantId(),
                fixture.scope.projectId(), fixture.scope.sessionId())).thenReturn(Mono.just(false));

        assertThatThrownBy(() -> fixture.controller.decide(
                fixture.scope.workspaceId(), pauseId, findingId, decisionId,
                new J4FindingReviewController.DecisionRequest(
                        HumanVerdict.REJECTED, false, "Не подтверждено вручную", "decision-key"))
                .block()).isInstanceOf(AccessDeniedException.class);
        verify(fixture.coordinator, never()).decide(any());
    }

    @Test
    void doesNotAcceptAConfirmedDecisionWithoutManualReproduction() {
        assertThatThrownBy(() -> new J4FindingReviewController.DecisionRequest(
                HumanVerdict.CONFIRMED, false, "Не воспроизведено", "decision-key"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("J4_CONFIRMED_FINDING_MUST_BE_REPRODUCED");
    }

    @SuppressWarnings("unchecked")
    private Fixture fixture() {
        QaAssistantContracts.AssistantScope scope = new QaAssistantContracts.AssistantScope(
                "tenant-j4", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        UUID assistantRunId = UUID.randomUUID();
        QaAssistantWorkspaceScopeDirectory scopes = mock(QaAssistantWorkspaceScopeDirectory.class);
        QaAssistantAccessGuard guard = mock(QaAssistantAccessGuard.class);
        J4FindingReviewCoordinator coordinator = mock(J4FindingReviewCoordinator.class);
        ObjectProvider<SanitizedExploratoryArtifactStore> stores = mock(ObjectProvider.class);
        when(scopes.resolve(scope.workspaceId())).thenReturn(Mono.just(scope));
        when(guard.verify(scope)).thenReturn(Mono.empty());
        return new Fixture(scope, assistantRunId, guard, coordinator,
                new J4FindingReviewController(scopes, guard, coordinator, stores));
    }

    private record Fixture(
            QaAssistantContracts.AssistantScope scope,
            UUID assistantRunId,
            QaAssistantAccessGuard guard,
            J4FindingReviewCoordinator coordinator,
            J4FindingReviewController controller
    ) { }
}
