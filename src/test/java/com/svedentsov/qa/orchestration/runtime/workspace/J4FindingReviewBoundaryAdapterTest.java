package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.FindingPackage;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.HumanReviewClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.J4FindingReviewCoordinator;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class J4FindingReviewBoundaryAdapterTest {

    @Test
    void registersTheExactPackageAndRaisesANonTerminalDurablePauseUntilDecisionsExist() {
        FindingPackage findings = findings();
        UUID workspaceRunId = UUID.randomUUID();
        UUID stepId = UUID.randomUUID();
        J4FindingReviewCoordinator coordinator = mock(J4FindingReviewCoordinator.class);
        when(coordinator.register(any())).thenAnswer(invocation -> {
            J4FindingReviewCoordinator.RegisterCommand command = invocation.getArgument(0);
            return Mono.just(new J4FindingReviewCoordinator.Registration(
                    command.pauseId(), command.reviewId(), UUID.randomUUID(), UUID.randomUUID(),
                    findings.packageHash(), findings.runHash(), "creator",
                    findings.createdAt(), "a".repeat(64), true));
        });
        when(coordinator.authoritativeClaim(findings)).thenReturn(Mono.empty());

        J4FindingReviewBoundaryAdapter source = new J4FindingReviewBoundaryAdapter(coordinator);
        J4HumanReviewClaimSource.ClaimCommand command =
                new J4HumanReviewClaimSource.ClaimCommand(workspaceRunId, stepId, findings);

        assertThatThrownBy(() -> source.claim(command).block())
                .isInstanceOf(WorkspaceJourneyApprovalPauseException.class)
                .satisfies(error -> {
                    WorkspaceJourneyApprovalPauseException pause =
                            (WorkspaceJourneyApprovalPauseException) error;
                    assertThat(pause.flowId()).isEqualTo(J4FindingReviewCoordinator.FLOW_ID);
                    assertThat(pause.failureCode()).isEqualTo("J4_FINDING_REVIEW_PENDING");
                });
        ArgumentCaptor<J4FindingReviewCoordinator.RegisterCommand> registration =
                ArgumentCaptor.forClass(J4FindingReviewCoordinator.RegisterCommand.class);
        verify(coordinator).register(registration.capture());
        assertThat(registration.getValue().packageId()).isEqualTo(findings.packageId());
        assertThat(registration.getValue().workspaceRunId()).isEqualTo(workspaceRunId);
        assertThat(registration.getValue().reviewStepId()).isEqualTo(stepId);
        assertThat(registration.getValue().idempotencyKey()).endsWith(
                findings.packageHash().substring(0, 16));
    }

    @Test
    void returnsOnlyTheClaimRereadFromTheAuthoritativeSource() {
        FindingPackage findings = findings();
        HumanReviewClaim claim = mock(HumanReviewClaim.class);
        J4FindingReviewCoordinator coordinator = mock(J4FindingReviewCoordinator.class);
        when(coordinator.register(any())).thenAnswer(invocation -> {
            J4FindingReviewCoordinator.RegisterCommand command = invocation.getArgument(0);
            return Mono.just(new J4FindingReviewCoordinator.Registration(
                    command.pauseId(), command.reviewId(), UUID.randomUUID(), UUID.randomUUID(),
                    findings.packageHash(), findings.runHash(), "creator",
                    findings.createdAt(), "b".repeat(64), false));
        });
        when(coordinator.authoritativeClaim(findings)).thenReturn(Mono.just(claim));

        HumanReviewClaim result = new J4FindingReviewBoundaryAdapter(coordinator)
                .claim(new J4HumanReviewClaimSource.ClaimCommand(
                        UUID.randomUUID(), UUID.randomUUID(), findings)).block();

        assertThat(result).isEqualTo(claim);
    }

    private FindingPackage findings() {
        FindingPackage findings = mock(FindingPackage.class);
        when(findings.packageId()).thenReturn(UUID.randomUUID());
        when(findings.packageHash()).thenReturn("a".repeat(64));
        when(findings.runHash()).thenReturn("b".repeat(64));
        when(findings.createdAt()).thenReturn(Instant.parse("2026-07-13T10:00:00Z"));
        return findings;
    }
}
