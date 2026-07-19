package com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement;

import reactor.core.publisher.Mono;

/** Verifies that approval was issued by the trusted server and is bound to the exact change set. */
@FunctionalInterface
public interface RequirementPublicationApprovalVerifier {

    Mono<RequirementJourneyContracts.VerifiedServerApproval> verify(
            RequirementJourneyContracts.ServerApprovalClaim claim
    );
}
