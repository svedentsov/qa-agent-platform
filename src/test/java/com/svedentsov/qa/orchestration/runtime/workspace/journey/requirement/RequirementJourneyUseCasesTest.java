package com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RequirementJourneyUseCasesTest {

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void approvalFailsClosedWithoutTrustedServerVerifier() {
        RequirementJourneyRepository repository = mock(RequirementJourneyRepository.class);
        ServerApprovalClaim claim = approvalFixture().claim();
        ApproveRequirementChangeSetUseCase useCase = new ApproveRequirementChangeSetUseCase(
                repository, mapper, Optional.empty());

        StepVerifier.create(useCase.approve(claim))
                .expectErrorSatisfies(error -> assertThat(code(error))
                        .isEqualTo(RequirementJourneyFailureCode.APPROVAL_VERIFIER_UNAVAILABLE))
                .verify();

        verify(repository, never()).approve(any(), any());
    }

    @Test
    void approvalVerifierCannotChangeExactClaim() {
        RequirementJourneyRepository repository = mock(RequirementJourneyRepository.class);
        RequirementPublicationApprovalVerifier verifier = mock(
                RequirementPublicationApprovalVerifier.class);
        ApprovalFixture fixture = approvalFixture();
        ServerApprovalClaim changed = new ServerApprovalClaim(
                fixture.claim().approvalId(), fixture.claim().workspaceId(), fixture.claim().journeyId(),
                fixture.claim().changeSetId(), fixture.claim().changeSetHash(), fixture.claim().scope(),
                fixture.claim().authorityId(), "another-user", fixture.claim().approvalTokenHash(),
                fixture.claim().approvedAt(), fixture.claim().expiresAt());
        when(verifier.verify(fixture.claim())).thenReturn(Mono.just(new VerifiedServerApproval(
                changed, "approval-verifier", "d".repeat(64), Instant.now())));
        ApproveRequirementChangeSetUseCase useCase = new ApproveRequirementChangeSetUseCase(
                repository, mapper, Optional.of(verifier));

        StepVerifier.create(useCase.approve(fixture.claim()))
                .expectErrorSatisfies(error -> assertThat(code(error))
                        .isEqualTo(RequirementJourneyFailureCode.APPROVAL_REJECTED))
                .verify();

        verify(repository, never()).approve(any(), any());
    }

    @Test
    void publicationFailsClosedWithoutRealTmsPublisher() {
        RequirementJourneyRepository repository = mock(RequirementJourneyRepository.class);
        PublicationFixture fixture = publicationFixture();
        PublishRequirementChangeSetUseCase useCase = new PublishRequirementChangeSetUseCase(
                repository, mapper, Optional.empty());

        StepVerifier.create(useCase.publish(fixture.command()))
                .expectErrorSatisfies(error -> assertThat(code(error))
                        .isEqualTo(RequirementJourneyFailureCode.TMS_PUBLISHER_UNAVAILABLE))
                .verify();

        verify(repository, never()).claimPublication(any(), any());
    }

    @Test
    void mismatchedServerConfirmationIsReleasedAndNeverPersisted() {
        RequirementJourneyRepository repository = mock(RequirementJourneyRepository.class);
        RequirementTmsPublisher publisher = mock(RequirementTmsPublisher.class);
        PublicationFixture fixture = publicationFixture();
        UUID claimToken = UUID.randomUUID();
        when(repository.claimPublication(eq(fixture.command()), any())).thenReturn(Mono.just(
                new PublicationClaim(
                        fixture.command().publicationId(), PublicationClaimStatus.CLAIMED,
                        claimToken, null)));
        TmsServerConfirmation mismatched = confirmation(
                fixture.encoded().request(), "f".repeat(64));
        when(publisher.publish(any())).thenReturn(Mono.just(mismatched));
        when(repository.releasePublication(
                eq(fixture.command().publicationId()), eq(claimToken),
                eq(fixture.command().claimOwner()), any(), any())).thenReturn(Mono.just(true));
        PublishRequirementChangeSetUseCase useCase = new PublishRequirementChangeSetUseCase(
                repository, mapper, Optional.of(publisher));

        StepVerifier.create(useCase.publish(fixture.command()))
                .expectErrorSatisfies(error -> assertThat(code(error))
                        .isEqualTo(RequirementJourneyFailureCode.PUBLICATION_CONFIRMATION_REJECTED))
                .verify();

        verify(repository, never()).confirmPublication(any(), any(), any(), any());
        verify(repository).releasePublication(
                eq(fixture.command().publicationId()), eq(claimToken),
                eq(fixture.command().claimOwner()), any(), any());
    }

    @Test
    void onlyMatchingTmsConfirmationBecomesDurableReceipt() {
        RequirementJourneyRepository repository = mock(RequirementJourneyRepository.class);
        RequirementTmsPublisher publisher = mock(RequirementTmsPublisher.class);
        PublicationFixture fixture = publicationFixture();
        UUID claimToken = UUID.randomUUID();
        TmsServerConfirmation confirmation = confirmation(
                fixture.encoded().request(), fixture.encoded().request().requestHash());
        PublicationReceipt receipt = new RequirementJourneyCodec(mapper).toReceipt(confirmation);
        when(repository.claimPublication(eq(fixture.command()), any())).thenReturn(Mono.just(
                new PublicationClaim(
                        fixture.command().publicationId(), PublicationClaimStatus.CLAIMED,
                        claimToken, null)));
        when(publisher.publish(fixture.encoded().request())).thenReturn(Mono.just(confirmation));
        when(repository.confirmPublication(
                eq(fixture.command()), eq(claimToken), eq(confirmation), any()))
                .thenReturn(Mono.just(receipt));
        PublishRequirementChangeSetUseCase useCase = new PublishRequirementChangeSetUseCase(
                repository, mapper, Optional.of(publisher));

        StepVerifier.create(useCase.publish(fixture.command()))
                .expectNext(receipt)
                .verifyComplete();

        verify(repository).confirmPublication(
                eq(fixture.command()), eq(claimToken), eq(confirmation), any());
        verify(repository, never()).releasePublication(any(), any(), any(), any(), any());
    }

    private ApprovalFixture approvalFixture() {
        PrepareCommand prepare = RequirementJourneyTestFixtures.readyCommand(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        RequirementJourneyTestFixtures.Prepared prepared = RequirementJourneyTestFixtures.prepared(prepare);
        ChangeSet changeSet = prepared.decision().changeSet();
        String hash = prepared.encoded().changeSet().digest();
        return new ApprovalFixture(
                RequirementJourneyTestFixtures.approvalClaim(prepare, changeSet, hash));
    }

    private PublicationFixture publicationFixture() {
        PrepareCommand prepare = RequirementJourneyTestFixtures.readyCommand(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        RequirementJourneyTestFixtures.Prepared prepared = RequirementJourneyTestFixtures.prepared(prepare);
        PublicationCommand command = RequirementJourneyTestFixtures.publicationCommand(
                prepare, prepared.decision().changeSet(), prepared.encoded().changeSet().digest());
        RequirementJourneyCodec.EncodedPublication encoded = new RequirementJourneyCodec(mapper)
                .encodePublication(command);
        return new PublicationFixture(command, encoded);
    }

    private TmsServerConfirmation confirmation(PublicationRequest request, String requestHash) {
        List<PublishedCaseConfirmation> cases = request.operations().stream()
                .map(operation -> new PublishedCaseConfirmation(
                        operation.candidateCaseId(), operation.action(),
                        "TMS-" + operation.candidateCaseId().toString().substring(0, 8), "1"))
                .toList();
        return new TmsServerConfirmation(
                UUID.randomUUID(), request.publicationId(), request.workspaceId(), request.journeyId(),
                request.changeSetId(), request.idempotencyKey(), requestHash,
                "tms-test-server", "receipt-" + UUID.randomUUID(), cases, Instant.now());
    }

    private RequirementJourneyFailureCode code(Throwable error) {
        return ((RequirementJourneyException) error).code();
    }

    private record ApprovalFixture(ServerApprovalClaim claim) {
    }

    private record PublicationFixture(
            PublicationCommand command,
            RequirementJourneyCodec.EncodedPublication encoded
    ) {
    }
}
