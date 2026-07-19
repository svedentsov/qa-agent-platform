package com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class RequirementPublicationClaimBoundaryTest {
    private final UUID publicationId = UUID.randomUUID();
    private final UUID token = UUID.randomUUID();
    private final RequirementJourneyContracts.PublicationReceipt receipt =
        mock(RequirementJourneyContracts.PublicationReceipt.class);

    @Test
    void acceptsTheExactPayloadForEveryClaimStatus() {
        assertThat(new RequirementJourneyContracts.PublicationClaim(
            publicationId, RequirementJourneyContracts.PublicationClaimStatus.CLAIMED, token, null).claimToken())
            .isEqualTo(token);
        assertThat(new RequirementJourneyContracts.PublicationClaim(
            publicationId, RequirementJourneyContracts.PublicationClaimStatus.CONFIRMED, null, receipt).confirmedReceipt())
            .isSameAs(receipt);
        RequirementJourneyContracts.PublicationClaim busy = new RequirementJourneyContracts.PublicationClaim(
            publicationId, RequirementJourneyContracts.PublicationClaimStatus.BUSY, null, null);
        assertThat(busy.claimToken()).isNull();
        assertThat(busy.confirmedReceipt()).isNull();
    }

    @Test
    void rejectsMissingOrContradictoryClaimData() {
        assertThatThrownBy(() -> new RequirementJourneyContracts.PublicationClaim(
            publicationId, RequirementJourneyContracts.PublicationClaimStatus.CLAIMED, null, null))
            .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new RequirementJourneyContracts.PublicationClaim(
            publicationId, RequirementJourneyContracts.PublicationClaimStatus.CLAIMED, token, receipt))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RequirementJourneyContracts.PublicationClaim(
            publicationId, RequirementJourneyContracts.PublicationClaimStatus.CONFIRMED, null, null))
            .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new RequirementJourneyContracts.PublicationClaim(
            publicationId, RequirementJourneyContracts.PublicationClaimStatus.CONFIRMED, token, receipt))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RequirementJourneyContracts.PublicationClaim(
            publicationId, RequirementJourneyContracts.PublicationClaimStatus.BUSY, token, null))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RequirementJourneyContracts.PublicationClaim(
            publicationId, RequirementJourneyContracts.PublicationClaimStatus.BUSY, null, receipt))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RequirementJourneyContracts.PublicationClaim(
            null, RequirementJourneyContracts.PublicationClaimStatus.BUSY, null, null))
            .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new RequirementJourneyContracts.PublicationClaim(
            publicationId, null, null, null))
            .isInstanceOf(NullPointerException.class);
    }
}
