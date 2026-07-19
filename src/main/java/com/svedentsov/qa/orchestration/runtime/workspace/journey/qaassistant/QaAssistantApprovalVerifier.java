package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import reactor.core.publisher.Mono;

public interface QaAssistantApprovalVerifier {

    Mono<QaAssistantContracts.VerifiedRunApproval> verify(
        QaAssistantContracts.AssistantScope scope,
        QaAssistantContracts.AssistantPlan plan,
        QaAssistantContracts.DangerousRunApprovalClaim claim
    );
}
