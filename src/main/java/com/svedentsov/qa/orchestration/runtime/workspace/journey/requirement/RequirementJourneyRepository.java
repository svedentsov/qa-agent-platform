package com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement;

import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.UUID;

interface RequirementJourneyRepository {

    Mono<RequirementJourneyContracts.PreparedChangeSetSnapshot> findPreparedChangeSet(
            UUID workspaceId,
            UUID journeyId,
            UUID changeSetId,
            RequirementJourneyContracts.Scope scope
    );

    Mono<RequirementJourneyContracts.PrepareResult> prepare(
            RequirementJourneyContracts.PrepareCommand command,
            RequirementJourneyContracts.PreparationDecision decision,
            RequirementJourneyCodec.EncodedPreparation encoded
    );

    Mono<RequirementJourneyContracts.ApprovalResult> approve(
            RequirementJourneyContracts.VerifiedServerApproval approval,
            RequirementJourneyCodec.EncodedPayload encoded
    );

    Mono<RequirementJourneyContracts.PublicationClaim> claimPublication(
            RequirementJourneyContracts.PublicationCommand command,
            RequirementJourneyCodec.EncodedPublication encoded
    );

    Mono<RequirementJourneyContracts.PublicationReceipt> confirmPublication(
            RequirementJourneyContracts.PublicationCommand command,
            UUID claimToken,
            RequirementJourneyContracts.TmsServerConfirmation confirmation,
            RequirementJourneyCodec.EncodedPayload encoded
    );

    Mono<Boolean> releasePublication(
            UUID publicationId,
            UUID claimToken,
            String claimOwner,
            String error,
            Duration retryDelay
    );
}
