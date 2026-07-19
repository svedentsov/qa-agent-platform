package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import reactor.core.publisher.Mono;

import java.util.List;

public interface QaAssistantContextVerifier {

    Mono<List<QaAssistantContracts.VerifiedContext>> verify(
        QaAssistantContracts.AssistantScope scope,
        List<QaAssistantContracts.ContextClaim> claims
    );
}
