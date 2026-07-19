package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import reactor.core.publisher.Mono;

/** Re-reads and verifies a server-issued approval for the exact J2 CI target. */
@FunctionalInterface
public interface RegressionCiApprovalVerifierPort {

    Mono<RegressionContracts.VerifiedCiApproval> verify(
        RegressionContracts.ServerCiApprovalClaim claim
    );
}
